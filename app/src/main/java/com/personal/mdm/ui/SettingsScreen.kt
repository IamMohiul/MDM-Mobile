package com.personal.mdm.ui

import android.app.TimePickerDialog
import android.content.Intent
import android.webkit.CookieManager
import android.webkit.WebStorage
import android.webkit.WebView
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.personal.mdm.browser.AdBlock
import com.personal.mdm.browser.History
import com.personal.mdm.data.Fmt
import com.personal.mdm.data.Store
import com.personal.mdm.engine.Engine
import com.personal.mdm.engine.Scheduler
import com.personal.mdm.engine.Storage
import kotlin.math.roundToInt

private val SPEED_LIMITS = listOf(0L, 128L shl 10, 256L shl 10, 512L shl 10, 1L shl 20, 2L shl 20, 5L shl 20)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(onBack: () -> Unit) {
    val s by Store.settings.collectAsState()
    val ctx = LocalContext.current
    var confirmClear by remember { mutableStateOf(false) }

    val pickFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            runCatching {
                ctx.contentResolver.takePersistableUriPermission(
                    uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                )
            }
            Store.updateSettings { it.copy(folderUri = uri.toString(), folderLabel = Storage.treeLabel(uri)) }
        }
    }

    fun changed() {
        Engine.schedule()
        Scheduler.reschedule(ctx)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Settings") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
            )
        },
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize().verticalScroll(rememberScrollState())) {
            Section("Downloads")
            SliderRow(
                "Connections per download", s.threads, 1..16,
                "More connections = faster on most servers. MDM opens them one by one and uses fewer if a server refuses.",
            ) { v -> Store.updateSettings { it.copy(threads = v) } }
            SliderRow("Downloads at the same time", s.maxParallel, 1..5, null) { v ->
                Store.updateSettings { it.copy(maxParallel = v) }
                Engine.schedule()
            }
            Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
                Text("Speed limit", style = MaterialTheme.typography.bodyLarge)
                Row(
                    Modifier.horizontalScroll(rememberScrollState()).padding(top = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    SPEED_LIMITS.forEach { l ->
                        FilterChip(
                            selected = s.speedLimit == l,
                            onClick = { Store.updateSettings { it.copy(speedLimit = l) } },
                            label = { Text(if (l == 0L) "No limit" else Fmt.speed(l)) },
                        )
                    }
                }
            }
            Row(
                Modifier.fillMaxWidth().clickable { pickFolder.launch(null) }.padding(horizontal = 20.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Save to", style = MaterialTheme.typography.bodyLarge)
                    Text(
                        (s.folderLabel ?: "Download/MDM") + "/<Category>",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (s.folderUri != null) {
                    TextButton(onClick = { Store.updateSettings { it.copy(folderUri = null, folderLabel = null) } }) { Text("Reset") }
                } else {
                    TextButton(onClick = { pickFolder.launch(null) }) { Text("Change") }
                }
            }
            SwitchRow(
                "Catch copied links",
                "When you open MDM after copying a link, it offers to download it. The Quick Settings tile \"MDM: copied link\" does it without opening MDM.",
                s.watchClipboard,
            ) { v -> Store.updateSettings { it.copy(watchClipboard = v) } }

            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            Section("When to download")
            SwitchRow("Wi-Fi only", "Pause on mobile data, continue on Wi-Fi.", s.wifiOnly) { v ->
                Store.updateSettings { it.copy(wifiOnly = v) }
                changed()
            }
            SwitchRow("Only while charging", "Pause when the charger is unplugged.", s.onlyWhileCharging) { v ->
                Store.updateSettings { it.copy(onlyWhileCharging = v) }
                changed()
            }
            SliderRow(
                "Pause when battery is below", s.minBattery, 0..50,
                if (s.minBattery == 0) "Off" else "${s.minBattery}% (unless charging)", step = 5,
            ) { v ->
                Store.updateSettings { it.copy(minBattery = v) }
                changed()
            }
            SwitchRow(
                "Scheduler",
                "Download only between ${Scheduler.fmt(s.startMinute)} and ${Scheduler.fmt(s.stopMinute)} (e.g. night internet packages).",
                s.scheduleOn,
            ) { v ->
                Store.updateSettings { it.copy(scheduleOn = v) }
                changed()
            }
            if (s.scheduleOn) {
                Row(Modifier.padding(horizontal = 12.dp)) {
                    TextButton(onClick = {
                        TimePickerDialog(ctx, { _, h, m ->
                            Store.updateSettings { it.copy(startMinute = h * 60 + m) }
                            changed()
                        }, s.startMinute / 60, s.startMinute % 60, true).show()
                    }) { Text("Start " + Scheduler.fmt(s.startMinute)) }
                    TextButton(onClick = {
                        TimePickerDialog(ctx, { _, h, m ->
                            Store.updateSettings { it.copy(stopMinute = h * 60 + m) }
                            changed()
                        }, s.stopMinute / 60, s.stopMinute % 60, true).show()
                    }) { Text("Stop " + Scheduler.fmt(s.stopMinute)) }
                }
            }

            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            Section("Browser")
            SwitchRow("Block ads", "Blocks ${AdBlock.domainCount} ad and tracker domains, ad pop-ups and ad redirects.", s.adBlock) { v ->
                Store.updateSettings { it.copy(adBlock = v) }
            }
            SwitchRow(
                "Block pop-ups",
                "Pages can't open new tabs by themselves. A tab you open by tapping a link still opens.",
                s.blockPopups,
            ) { v -> Store.updateSettings { it.copy(blockPopups = v) } }
            SwitchRow("Desktop site", "Open pages as a computer browser would.", s.desktopMode) { v ->
                Store.updateSettings { it.copy(desktopMode = v) }
            }
            var home by remember { mutableStateOf(s.homepage) }
            OutlinedTextField(
                value = home,
                onValueChange = {
                    home = it
                    if (it.isNotBlank()) Store.updateSettings { st -> st.copy(homepage = it.trim()) }
                },
                label = { Text("Home page") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
            )
            TextButton(onClick = { confirmClear = true }, modifier = Modifier.padding(horizontal = 8.dp)) {
                Text("Clear browsing data…")
            }
            Spacer(Modifier.padding(16.dp))
        }
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("Clear browsing data?") },
            text = { Text("Removes history, cookies (you will be signed out of sites), site storage and cache. Downloads and bookmarks stay.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmClear = false
                    History.clear()
                    CookieManager.getInstance().removeAllCookies(null)
                    WebStorage.getInstance().deleteAllData()
                    runCatching { WebView(ctx).apply { clearCache(true); destroy() } }
                    Toast.makeText(ctx, "Browsing data cleared", Toast.LENGTH_SHORT).show()
                }) { Text("Clear") }
            },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun Section(title: String) {
    Text(
        title,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 20.dp, top = 16.dp, bottom = 4.dp),
    )
}

@Composable
private fun SwitchRow(title: String, sub: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable { onChange(!checked) }.padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            sub?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        Spacer(Modifier.width(12.dp))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun SliderRow(title: String, value: Int, range: IntRange, sub: String?, step: Int = 1, onChange: (Int) -> Unit) {
    Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
            Text("$value", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
        }
        Slider(
            value = value.toFloat(),
            onValueChange = { onChange((it / step).roundToInt() * step) },
            valueRange = range.first.toFloat()..range.last.toFloat(),
            steps = (range.last - range.first) / step - 1,
        )
        sub?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}
