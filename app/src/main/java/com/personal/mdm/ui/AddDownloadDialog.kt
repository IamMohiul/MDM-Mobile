package com.personal.mdm.ui

import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Public
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.personal.mdm.data.Category
import com.personal.mdm.data.Fmt
import com.personal.mdm.data.Links
import com.personal.mdm.data.Names
import com.personal.mdm.data.NewDownload
import com.personal.mdm.data.Store
import com.personal.mdm.engine.Engine
import com.personal.mdm.engine.Http
import com.personal.mdm.engine.ReqHeaders
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** A link to download and where it came from (from the browser it carries the page, cookies and user agent). */
data class Capture(
    val url: String,
    val pageUrl: String? = null,
    val userAgent: String? = null,
    val cookie: String? = null,
    val contentDisposition: String? = null,
    val mime: String? = null,
    val length: Long = -1,
    val fromBrowser: Boolean = false,
)

private sealed interface Phase {
    data object Input : Phase
    data class Probing(val c: Capture) : Phase
    data class Ready(val c: Capture, val name: String, val total: Long, val resumable: Boolean, val mime: String?, val note: String?) : Phase
    data class Page(val c: Capture) : Phase
    data class Failed(val c: Capture, val msg: String) : Phase
}

/**
 * The "Download File Info" dialog (like the PC app). Checks the link first:
 * a real file → shows name/size/category; a web page → opens it in the MDM browser.
 */
@Composable
fun AddDownloadDialog(
    capture: Capture?,
    onDismiss: () -> Unit,
    onOpenBrowser: (Capture) -> Unit,
    onAdded: (started: Boolean) -> Unit,
) {
    val ctx = LocalContext.current
    var phase by remember { mutableStateOf<Phase>(if (capture == null) Phase.Input else Phase.Probing(capture)) }
    var input by remember { mutableStateOf("") }
    var name by remember { mutableStateOf("") }
    var category by remember { mutableStateOf(Category.OTHER) }

    val p = phase
    if (p is Phase.Probing) {
        LaunchedEffect(p) {
            val c = p.c
            phase = withContext(Dispatchers.IO) {
                try {
                    var cc = c
                    val r = try {
                        Http.probe(c.url, ReqHeaders(c.userAgent, c.pageUrl, c.cookie))
                    } catch (e: Exception) {
                        // Some file servers refuse browser user agents: try again as a download manager.
                        if (c.fromBrowser || c.userAgent != null) throw e
                        cc = c.copy(userAgent = Http.MANAGER_UA)
                        Http.probe(cc.url, ReqHeaders(cc.userAgent, cc.pageUrl, cc.cookie))
                    }
                    when {
                        r.isPage && cc.fromBrowser && cc.contentDisposition != null -> fromHint(cc, "The server did not confirm the file; it will be fetched once with one connection.")
                        r.isPage -> Phase.Page(cc)
                        else -> Phase.Ready(cc, r.fileName, r.total, r.resumable, r.mime, null)
                    }
                } catch (e: Exception) {
                    if (c.fromBrowser) fromHint(c, "Could not check the link (${Engine.message(e)}). It will be fetched with one connection.")
                    else Phase.Failed(c, Engine.message(e))
                }
            }
            (phase as? Phase.Ready)?.let {
                name = it.name
                category = Category.of(it.name, it.mime)
            }
        }
    }
    if (p is Phase.Page) {
        LaunchedEffect(p) { onOpenBrowser(p.c) }
    }

    fun add(start: Boolean) {
        val r = phase as? Phase.Ready ?: return
        val finalName = Names.sanitize(name)
        Engine.add(
            NewDownload(
                url = r.c.url, fileName = finalName, category = category.label, mime = r.mime, total = r.total,
                resumable = r.resumable, pageUrl = r.c.pageUrl, userAgent = r.c.userAgent, cookie = r.c.cookie,
            ),
            start,
        )
        onAdded(start)
    }

    when (p) {
        Phase.Input -> AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text("Add download") },
            text = {
                Column {
                    OutlinedTextField(
                        value = input,
                        onValueChange = { input = it },
                        label = { Text("Link") },
                        placeholder = { Text("https://…") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
                        keyboardActions = KeyboardActions(onGo = {
                            Links.extract(input)?.let { phase = Phase.Probing(Capture(it)) }
                        }),
                        trailingIcon = {
                            IconButton(onClick = { clipboardText(ctx)?.let { input = Links.extract(it) ?: it } }) {
                                Icon(Icons.Default.ContentPaste, "Paste")
                            }
                        },
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "If the link opens a web page instead of a file, it opens in the MDM browser and you can download from there.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            confirmButton = {
                TextButton(
                    enabled = Links.extract(input) != null,
                    onClick = { Links.extract(input)?.let { phase = Phase.Probing(Capture(it)) } },
                ) { Text("Next") }
            },
            dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
        )

        is Phase.Probing -> AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text("Checking link…") },
            text = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 3.dp)
                    Spacer(Modifier.width(16.dp))
                    Text(p.c.url, maxLines = 3, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
        )

        is Phase.Page -> AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text("Opening in browser…") },
            text = { Text("This link is a web page, not a file. Tap the download button on the page and MDM will take it.") },
            confirmButton = {},
        )

        is Phase.Failed -> AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text("Could not get the file") },
            text = {
                Column {
                    Text(p.msg)
                    Spacer(Modifier.height(8.dp))
                    Text(p.c.url, maxLines = 3, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            },
            confirmButton = {
                TextButton(onClick = { onOpenBrowser(p.c) }) {
                    Icon(Icons.Default.Public, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Open in browser")
                }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = { phase = Phase.Probing(p.c) }) { Text("Retry") }
                    TextButton(onClick = onDismiss) { Text("Close") }
                }
            },
        )

        is Phase.Ready -> {
            val duplicate = remember(p) { Store.items.value.any { it.url == p.c.url } }
            AlertDialog(
                onDismissRequest = onDismiss,
                title = { Text("Download file info") },
                text = {
                    Column {
                        OutlinedTextField(
                            value = name,
                            onValueChange = {
                                name = it
                                category = Category.of(it, p.mime)
                            },
                            label = { Text("File name") },
                            modifier = Modifier.fillMaxWidth(),
                            maxLines = 3,
                        )
                        Spacer(Modifier.height(10.dp))
                        val size = if (p.total > 0) Fmt.bytes(p.total) else "Unknown size"
                        Text(size, style = MaterialTheme.typography.titleSmall)
                        Text(
                            if (p.resumable) "Resume supported · ${Store.settings.value.threads} connections"
                            else "Resume not supported · 1 connection",
                            style = MaterialTheme.typography.bodySmall,
                            color = if (p.resumable) Palette.ok else Palette.warn,
                        )
                        Spacer(Modifier.height(10.dp))
                        // Selected category first, so it is always visible without scrolling.
                        Row(
                            Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            (listOf(category) + Category.entries.filter { it != category }).forEach { c ->
                                FilterChip(selected = c == category, onClick = { category = c }, label = { Text(c.label) })
                            }
                        }
                        Text(
                            "Saves to Download/MDM/${category.label}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        p.note?.let {
                            Spacer(Modifier.height(6.dp))
                            Text(it, style = MaterialTheme.typography.bodySmall, color = Palette.warn)
                        }
                        if (duplicate) {
                            Spacer(Modifier.height(6.dp))
                            Text("This link is already in your list.", style = MaterialTheme.typography.bodySmall, color = Palette.warn)
                        }
                    }
                },
                confirmButton = {
                    TextButton(enabled = name.isNotBlank(), onClick = { add(true) }) { Text("Download") }
                },
                dismissButton = {
                    Row {
                        TextButton(onClick = onDismiss) { Text("Cancel") }
                        TextButton(enabled = name.isNotBlank(), onClick = { add(false) }) { Text("Later") }
                    }
                },
            )
        }
    }
}

private fun fromHint(c: Capture, note: String): Phase.Ready {
    val name = Names.guess(c.url, c.contentDisposition, c.mime)
    return Phase.Ready(c, name, c.length, false, c.mime, note)
}

fun clipboardText(ctx: Context): String? = runCatching {
    val cm = ctx.getSystemService(ClipboardManager::class.java)
    cm.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(ctx)?.toString()
}.getOrNull()
