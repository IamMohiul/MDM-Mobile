package com.personal.mdm.ui

import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.personal.mdm.browser.BrowserActivity
import com.personal.mdm.data.Links
import com.personal.mdm.data.Store

/**
 * Opens as a small dialog on top of whatever app shared or opened the link,
 * so the user stays in that app (Chrome, Telegram, ...) after starting the download.
 *
 * Reached three ways:
 *  - "Download with MDM" in Share / Open with,
 *  - "Open in MDM browser" (the [BROWSE_ALIAS] entry), which skips the dialog,
 *  - the Quick Settings tile ([ACTION_FROM_CLIPBOARD]), which takes the copied link.
 */
class AddLinkActivity : ComponentActivity() {
    private var url by mutableStateOf<String?>(null)
    private var waitingForClipboard = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (intent?.action == ACTION_FROM_CLIPBOARD) {
            // The clipboard can only be read once this window has focus (Android 10+).
            waitingForClipboard = true
        } else {
            val link = when (intent?.action) {
                Intent.ACTION_SEND -> Links.extract(intent.getStringExtra(Intent.EXTRA_TEXT))
                Intent.ACTION_VIEW -> intent.dataString
                else -> null
            }
            if (link == null) {
                Toast.makeText(this, "No link found", Toast.LENGTH_SHORT).show()
                finish()
                return
            }
            if (intent?.component?.className?.endsWith(BROWSE_ALIAS) == true) {
                openBrowser(link)
                return
            }
            accept(link)
        }
        setContent {
            MdmTheme {
                url?.let { u ->
                    AddDownloadDialog(
                        capture = Capture(u),
                        onDismiss = { finish() },
                        onOpenBrowser = { c -> openBrowser(c.url) },
                        onAdded = { started ->
                            Toast.makeText(this, if (started) "Downloading in MDM" else "Added to MDM", Toast.LENGTH_SHORT).show()
                            finish()
                        },
                    )
                }
            }
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus || !waitingForClipboard) return
        waitingForClipboard = false
        val link = Links.extract(clipboardText(this))
        if (link == null) {
            Toast.makeText(this, "No link copied", Toast.LENGTH_SHORT).show()
            finish()
        } else accept(link)
    }

    private fun accept(link: String) {
        // A link that arrived this way should not be offered again from the clipboard.
        Store.updateSettings { it.copy(lastClip = link) }
        url = link
    }

    private fun openBrowser(link: String) {
        startActivity(
            Intent(this, BrowserActivity::class.java)
                .putExtra(BrowserActivity.EXTRA_URL, link)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
        finish()
    }

    companion object {
        const val ACTION_FROM_CLIPBOARD = "com.personal.mdm.FROM_CLIPBOARD"
        const val BROWSE_ALIAS = "OpenInBrowser"
    }
}
