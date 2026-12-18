package com.personal.mdm.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.annotation.SuppressLint
import android.net.Uri
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.personal.mdm.browser.BrowserActivity
import com.personal.mdm.data.Links
import com.personal.mdm.data.Store
import com.personal.mdm.engine.Engine

class MainActivity : ComponentActivity() {
    /** A link waiting for the add dialog (from the clipboard or a share). */
    private var pending by mutableStateOf<Capture?>(null)
    private var showAdd by mutableStateOf(false)
    private var screen by mutableStateOf("list")
    private var batteryRestricted by mutableStateOf(false)
    private var batteryAsked = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }
        handleIntent(intent)
        // Resume what was running when the app was closed.
        Engine.schedule()

        setContent {
            MdmTheme {
                when (screen) {
                    "settings" -> {
                        BackHandler { screen = "list" }
                        SettingsScreen(onBack = { screen = "list" })
                    }
                    else -> DownloadListScreen(
                        onAdd = { pending = null; showAdd = true },
                        onBrowser = { openBrowser(null) },
                        onSettings = { screen = "settings" },
                        onRefreshLink = { item -> openBrowser(item.pageUrl, refreshId = item.id) },
                        onOpenPage = { url -> openBrowser(url) },
                        batteryRestricted = batteryRestricted,
                        onFixBattery = { fixBattery() },
                    )
                }
                if (showAdd) {
                    AddDownloadDialog(
                        capture = pending,
                        onDismiss = { showAdd = false; pending = null },
                        onOpenBrowser = { c -> showAdd = false; pending = null; openBrowser(c.url) },
                        onAdded = { showAdd = false; pending = null },
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        val url = intent?.getStringExtra(EXTRA_ADD_URL) ?: return
        intent.removeExtra(EXTRA_ADD_URL)
        pending = Capture(url)
        showAdd = true
    }

    override fun onResume() {
        super.onResume()
        batteryRestricted = !getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(packageName)
    }

    /**
     * First the standard Android prompt; if MDM is already allowed there (or on the second tap),
     * the app's own battery page, where Xiaomi/HyperOS has its separate "No restrictions" switch.
     */
    @SuppressLint("BatteryLife")
    private fun fixBattery() {
        val pm = getSystemService(PowerManager::class.java)
        if (!pm.isIgnoringBatteryOptimizations(packageName) && !batteryAsked) {
            batteryAsked = true
            val ok = runCatching {
                startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")))
            }.isSuccess
            if (ok) return
        }
        val miui = Intent("miui.intent.action.HIDDEN_APPS_CONFIG_ACTIVITY")
            .putExtra("package_name", packageName).putExtra("package_label", "MDM")
        val opened = runCatching { startActivity(miui) }.isSuccess ||
            runCatching { startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))) }.isSuccess
        if (!opened) Toast.makeText(this, "Open Settings → Apps → MDM → Battery → No restrictions", Toast.LENGTH_LONG).show()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        // Android only lets the app on screen read the clipboard, so it is checked each time MDM comes to the front.
        if (hasFocus) checkClipboard()
    }

    private fun checkClipboard() {
        val s = Store.settings.value
        if (!s.watchClipboard || showAdd) return
        val url = Links.extract(clipboardText(this)) ?: return
        if (url == s.lastClip) return
        Store.updateSettings { it.copy(lastClip = url) }
        if (Store.items.value.any { it.url == url }) return
        pending = Capture(url)
        showAdd = true
    }

    private fun openBrowser(url: String?, refreshId: Long = 0) {
        startActivity(
            Intent(this, BrowserActivity::class.java)
                .putExtra(BrowserActivity.EXTRA_URL, url)
                .putExtra(BrowserActivity.EXTRA_REFRESH_ID, refreshId)
        )
    }

    override fun onStop() {
        super.onStop()
        Store.writeNow()
    }

    companion object {
        const val EXTRA_ADD_URL = "add_url"
    }
}
