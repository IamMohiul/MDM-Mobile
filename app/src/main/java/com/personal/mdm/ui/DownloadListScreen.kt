package com.personal.mdm.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Android
import androidx.compose.material.icons.filled.BatteryAlert
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.FolderZip
import androidx.compose.material.icons.filled.HourglassTop
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Download
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.personal.mdm.data.Category
import com.personal.mdm.data.DownloadItem
import com.personal.mdm.data.Fmt
import com.personal.mdm.data.Status
import com.personal.mdm.data.Store
import com.personal.mdm.engine.Engine
import com.personal.mdm.engine.Storage

private enum class Filter(val label: String) { ALL("All"), ACTIVE("Downloading"), DONE("Completed"), FAILED("Failed") }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DownloadListScreen(
    onAdd: () -> Unit,
    onBrowser: () -> Unit,
    onSettings: () -> Unit,
    onRefreshLink: (DownloadItem) -> Unit,
    onOpenPage: (String) -> Unit,
    batteryRestricted: Boolean = false,
    onFixBattery: () -> Unit = {},
) {
    val items by Store.items.collectAsState()
    var filter by remember { mutableStateOf(Filter.ALL) }
    var category by remember { mutableStateOf<Category?>(null) }
    var menuFor by remember { mutableStateOf<DownloadItem?>(null) }
    var deleteFor by remember { mutableStateOf<DownloadItem?>(null) }
    val ctx = LocalContext.current

    val shown = items
        .filter {
            when (filter) {
                Filter.ALL -> true
                Filter.ACTIVE -> it.status != Status.DONE && it.status != Status.ERROR
                Filter.DONE -> it.status == Status.DONE
                Filter.FAILED -> it.status == Status.ERROR
            }
        }
        .filter { category == null || it.category == category!!.label }
        .sortedByDescending { it.createdAt }
    val totalSpeed = items.sumOf { if (it.status == Status.RUNNING) it.speed else 0 }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("MDM", fontWeight = FontWeight.Bold)
                        if (totalSpeed > 0) {
                            Text(Fmt.speed(totalSpeed), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                        }
                    }
                },
                actions = {
                    IconButton(onClick = onBrowser) { Icon(Icons.Default.Public, "Browser") }
                    IconButton(onClick = { Engine.resumeAll() }) { Icon(Icons.Default.PlayArrow, "Resume all") }
                    IconButton(onClick = { Engine.pauseAll() }) { Icon(Icons.Default.Pause, "Pause all") }
                    IconButton(onClick = onSettings) { Icon(Icons.Default.Settings, "Settings") }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = onAdd,
                icon = { Icon(Icons.Default.Add, null) },
                text = { Text("Add link") },
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
            )
        },
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            if (batteryRestricted) BatteryCard(onFixBattery)
            Row(
                Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Filter.entries.forEach { f ->
                    val n = when (f) {
                        Filter.ALL -> items.size
                        Filter.ACTIVE -> items.count { it.status != Status.DONE && it.status != Status.ERROR }
                        Filter.DONE -> items.count { it.status == Status.DONE }
                        Filter.FAILED -> items.count { it.status == Status.ERROR }
                    }
                    FilterChip(selected = filter == f, onClick = { filter = f }, label = { Text("${f.label} $n") })
                }
            }
            Row(
                Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Category.entries.filter { c -> items.any { it.category == c.label } }.forEach { c ->
                    FilterChip(
                        selected = category == c,
                        onClick = { category = if (category == c) null else c },
                        label = { Text(c.label) },
                        leadingIcon = { Icon(categoryIcon(c), null, Modifier.size(16.dp), tint = Palette.category(c)) },
                    )
                }
            }
            if (shown.isEmpty()) {
                EmptyState(Modifier.weight(1f))
            } else {
                LazyColumn(
                    Modifier.weight(1f),
                    contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 6.dp, bottom = 96.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(shown, key = { it.id }) { item ->
                        DownloadRow(item, onClick = {
                            if (item.status == Status.DONE) open(ctx, item) else menuFor = item
                        }, onLongClick = { menuFor = item })
                    }
                }
            }
        }
    }

    menuFor?.let { item ->
        val live = items.firstOrNull { it.id == item.id } ?: item
        ModalBottomSheet(onDismissRequest = { menuFor = null }) {
            ItemMenu(
                live,
                close = { menuFor = null },
                onDelete = { deleteFor = live },
                onRefreshLink = onRefreshLink,
                onOpenPage = onOpenPage,
            )
        }
    }

    deleteFor?.let { item ->
        var withFile by remember(item.id) { mutableStateOf(item.status != Status.DONE) }
        AlertDialog(
            onDismissRequest = { deleteFor = null },
            title = { Text("Delete download?") },
            text = {
                Column {
                    Text(item.fileName, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (item.status == Status.DONE) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable { withFile = !withFile }) {
                            Checkbox(checked = withFile, onCheckedChange = { withFile = it })
                            Text("Also delete the file from the phone")
                        }
                    } else {
                        Spacer(Modifier.height(6.dp))
                        Text("The unfinished file is removed too.", style = MaterialTheme.typography.bodySmall)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { Engine.delete(item.id, withFile); deleteFor = null; menuFor = null }) {
                    Text("Delete", color = Palette.bad)
                }
            },
            dismissButton = { TextButton(onClick = { deleteFor = null }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun EmptyState(modifier: Modifier) {
    Box(modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(Icons.Default.Download, null, Modifier.size(56.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(12.dp))
            Text("No downloads yet", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(6.dp))
            Text(
                "Copy a link and open MDM, share a link to MDM, or tap Add link. Pages open in the MDM browser.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

fun categoryIcon(c: Category): ImageVector = when (c) {
    Category.VIDEO -> Icons.Default.Movie
    Category.MUSIC -> Icons.Default.MusicNote
    Category.DOCUMENTS -> Icons.Default.Description
    Category.COMPRESSED -> Icons.Default.FolderZip
    Category.PROGRAMS -> Icons.Default.Android
    Category.IMAGES -> Icons.Default.Image
    Category.OTHER -> Icons.AutoMirrored.Filled.InsertDriveFile
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun DownloadRow(item: DownloadItem, onClick: () -> Unit, onLongClick: () -> Unit) {
    val cat = Category.byLabel(item.category)
    val ctx = LocalContext.current
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(start = 12.dp, top = 10.dp, bottom = 10.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(40.dp).clip(RoundedCornerShape(8.dp)).background(Palette.category(cat).copy(alpha = 0.15f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(categoryIcon(cat), null, tint = Palette.category(cat))
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(item.fileName, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge)
            Spacer(Modifier.height(4.dp))
            if (item.status != Status.DONE) {
                if (item.total > 0 || item.status != Status.RUNNING) {
                    LinearProgressIndicator(
                        progress = { item.progress },
                        modifier = Modifier.fillMaxWidth().height(4.dp),
                        color = when (item.status) {
                            Status.ERROR -> Palette.bad
                            Status.PAUSED -> Palette.warn
                            else -> MaterialTheme.colorScheme.primary
                        },
                        trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                        strokeCap = StrokeCap.Round,
                        drawStopIndicator = {},
                    )
                } else {
                    LinearProgressIndicator(
                        modifier = Modifier.fillMaxWidth().height(4.dp),
                        trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                        strokeCap = StrokeCap.Round,
                    )
                }
                Spacer(Modifier.height(4.dp))
            }
            Text(
                statusLine(item),
                style = MaterialTheme.typography.bodySmall,
                color = if (item.status == Status.ERROR) Palette.bad else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        val (icon, desc, action) = when (item.status) {
            Status.RUNNING -> Triple(Icons.Default.Pause, "Pause") { Engine.pause(item.id) }
            Status.QUEUED -> Triple(Icons.Default.HourglassTop, "Queued (tap to pause)") { Engine.pause(item.id) }
            Status.PAUSED -> Triple(Icons.Default.PlayArrow, "Resume") { Engine.resume(item.id) }
            Status.ERROR -> Triple(Icons.Default.Refresh, "Retry") { Engine.resume(item.id) }
            Status.DONE -> Triple(Icons.Default.OpenInNew, "Open") { open(ctx, item) }
        }
        IconButton(onClick = action) { Icon(icon, desc) }
    }
}

private fun statusLine(item: DownloadItem): String {
    val size = if (item.total > 0) "${Fmt.bytes(item.done)} / ${Fmt.bytes(item.total)}" else Fmt.bytes(item.done)
    val pct = if (item.total > 0) " · ${(item.progress * 100).toInt()}%" else ""
    return when (item.status) {
        Status.RUNNING -> {
            val eta = if (item.total > 0 && item.speed > 0) " · " + Fmt.eta((item.total - item.done) / item.speed) else ""
            "$size$pct · ${Fmt.speed(item.speed)}$eta"
        }
        Status.QUEUED -> (Engine.holdReason() ?: "Queued") + " · $size"
        Status.PAUSED -> "Paused · $size$pct"
        Status.ERROR -> (item.error ?: "Failed") + if (item.retryable) " · retries when online" else ""
        Status.DONE -> "${Fmt.bytes(item.total)} · ${item.folder}"
    }
}

private fun open(ctx: Context, item: DownloadItem) {
    val i = Storage.openIntent(item) ?: return
    try {
        ctx.startActivity(i)
    } catch (e: Exception) {
        Toast.makeText(ctx, "No app can open this file type", Toast.LENGTH_SHORT).show()
    }
}

@Composable
private fun ItemMenu(
    item: DownloadItem,
    close: () -> Unit,
    onDelete: () -> Unit,
    onRefreshLink: (DownloadItem) -> Unit,
    onOpenPage: (String) -> Unit,
) {
    val ctx = LocalContext.current
    Column(Modifier.padding(bottom = 24.dp)) {
        Column(Modifier.padding(horizontal = 20.dp, vertical = 4.dp)) {
            Text(item.fileName, style = MaterialTheme.typography.titleMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(4.dp))
            Text(statusLine(item), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(item.folder, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (item.status != Status.DONE && item.status != Status.ERROR) {
                Text(
                    if (item.resumable) "Resume supported" else "Resume not supported",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (item.resumable) Palette.ok else Palette.warn,
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        HorizontalDivider()
        val entries = buildList<Triple<ImageVector, String, () -> Unit>> {
            when (item.status) {
                Status.DONE -> {
                    add(Triple(Icons.Default.OpenInNew, "Open") { open(ctx, item) })
                    add(Triple(Icons.Default.Share, "Share file") { Storage.shareIntent(item)?.let(ctx::startActivity) })
                }
                Status.RUNNING, Status.QUEUED -> add(Triple(Icons.Default.Pause, "Pause") { Engine.pause(item.id) })
                Status.PAUSED -> add(Triple(Icons.Default.PlayArrow, "Resume") { Engine.resume(item.id) })
                Status.ERROR -> add(Triple(Icons.Default.Refresh, "Retry") { Engine.resume(item.id) })
            }
            if (item.status != Status.DONE) {
                add(Triple(Icons.Default.Link, "Refresh link (open download page)") { onRefreshLink(item) })
            }
            item.pageUrl?.let { page -> add(Triple(Icons.Default.Public, "Open download page") { onOpenPage(page) }) }
            add(Triple(Icons.Default.ContentCopy, "Copy link") {
                ctx.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("link", item.url))
                // So the copied link is not offered back as a new download.
                Store.updateSettings { it.copy(lastClip = item.url) }
                Toast.makeText(ctx, "Link copied", Toast.LENGTH_SHORT).show()
            })
            add(Triple(Icons.Default.RestartAlt, if (item.status == Status.DONE) "Download again" else "Restart from zero") { Engine.restart(item.id) })
        }
        entries.forEach { (icon, label, action) ->
            ListItem(
                headlineContent = { Text(label) },
                leadingContent = { Icon(icon, null) },
                modifier = Modifier.clickable { action(); close() },
                colors = ListItemDefaults.colors(containerColor = androidx.compose.ui.graphics.Color.Transparent),
            )
        }
        ListItem(
            headlineContent = { Text("Delete", color = Palette.bad) },
            leadingContent = { Icon(Icons.Default.Delete, null, tint = Palette.bad) },
            modifier = Modifier.clickable { onDelete() },
            colors = ListItemDefaults.colors(containerColor = androidx.compose.ui.graphics.Color.Transparent),
        )
    }
}

/** Phones like Xiaomi freeze apps when the screen goes off, which stops downloads. */
@Composable
private fun BatteryCard(onFix: () -> Unit) {
    Row(
        Modifier
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(Palette.warn.copy(alpha = 0.15f))
            .clickable(onClick = onFix)
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Default.BatteryAlert, null, tint = Palette.warn)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text("Downloads stop when the screen is off", style = MaterialTheme.typography.titleSmall)
            Text(
                "The phone's battery saver freezes MDM. Tap to allow MDM to run in the background (Battery: No restrictions).",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
