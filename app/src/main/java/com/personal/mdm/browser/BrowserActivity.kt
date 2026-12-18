package com.personal.mdm.browser

import android.annotation.SuppressLint
import android.text.format.DateUtils
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material3.Tab as M3Tab
import androidx.compose.material3.TabRow
import androidx.compose.runtime.collectAsState
import com.personal.mdm.data.Bookmark
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.personal.mdm.data.Links
import com.personal.mdm.data.Names
import com.personal.mdm.data.Store
import com.personal.mdm.engine.Engine
import com.personal.mdm.engine.Http
import com.personal.mdm.ui.AddDownloadDialog
import com.personal.mdm.ui.Capture
import com.personal.mdm.ui.MainActivity
import com.personal.mdm.ui.MdmTheme
import com.personal.mdm.ui.Palette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * MDM's own browser. Some sites refuse links that come from another browser, so the page is opened here:
 * when it starts a download, MDM takes it with this browser's cookies, user agent and page as referer.
 */
class BrowserActivity : ComponentActivity() {

    inner class Tab(val web: WebView, val opener: Tab?) {
        var title by mutableStateOf("")
        var url by mutableStateOf("")
        var progress by mutableIntStateOf(100)
        var canBack by mutableStateOf(false)
        var canForward by mutableStateOf(false)
        /** Video/audio files the page requested (for the "videos on this page" button). */
        val media = mutableStateListOf<String>()
        /** Ad/tracker requests blocked on the current page. */
        var blocked by mutableIntStateOf(0)
    }

    private data class LinkMenu(val link: String?, val image: String?, val pageUrl: String?)

    private val tabs = mutableStateListOf<Tab>()
    private var current by mutableIntStateOf(0)
    private val tab: Tab? get() = tabs.getOrNull(current)

    private var refreshId by mutableLongStateOf(0L)
    private var capture by mutableStateOf<Capture?>(null)
    private var refreshCapture by mutableStateOf<Capture?>(null)
    private var linkMenu by mutableStateOf<LinkMenu?>(null)
    private var showTabs by mutableStateOf(false)
    private var showMedia by mutableStateOf(false)
    private var showBookmarks by mutableStateOf(false)
    private var customView by mutableStateOf<View?>(null)
    private var customCallback: WebChromeClient.CustomViewCallback? = null

    private lateinit var container: FrameLayout
    private lateinit var blobs: BlobBridge
    private val main = Handler(Looper.getMainLooper())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        container = FrameLayout(this)
        blobs = BlobBridge(applicationContext) { name, ok, err ->
            main.post {
                Toast.makeText(this, if (ok) "Saved: $name" else "Could not save $name: $err", Toast.LENGTH_LONG).show()
            }
        }
        refreshId = intent.getLongExtra(EXTRA_REFRESH_ID, 0)
        newTab(intent.getStringExtra(EXTRA_URL) ?: Store.settings.value.homepage, opener = null)
        setContent { MdmTheme { Screen() } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        refreshId = intent.getLongExtra(EXTRA_REFRESH_ID, 0)
        intent.getStringExtra(EXTRA_URL)?.let { newTab(it, opener = null) }
    }

    override fun onPause() {
        super.onPause()
        tab?.web?.onPause()
        CookieManager.getInstance().flush()
    }

    override fun onResume() {
        super.onResume()
        tab?.web?.onResume()
    }

    override fun onDestroy() {
        tabs.forEach { it.web.destroy() }
        tabs.clear()
        super.onDestroy()
    }

    // ---------------------------------------------------------------- tabs

    private fun newTab(url: String?, opener: Tab?): Tab {
        val t = Tab(createWebView(), opener)
        tabs += t
        select(tabs.lastIndex)
        if (url != null) t.web.loadUrl(url)
        return t
    }

    private fun select(i: Int) {
        tab?.web?.onPause()
        current = i.coerceIn(0, (tabs.size - 1).coerceAtLeast(0))
        val t = tab ?: return
        container.removeAllViews()
        (t.web.parent as? ViewGroup)?.removeView(t.web)
        container.addView(t.web, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        t.web.onResume()
    }

    private fun closeTab(t: Tab) {
        val i = tabs.indexOf(t)
        if (i < 0) return
        if (tabs.size == 1) {
            finish()
            return
        }
        container.removeView(t.web)
        tabs.removeAt(i)
        t.web.destroy()
        val back = t.opener?.let { tabs.indexOf(it) }?.takeIf { it >= 0 }
        select(back ?: if (current >= tabs.size) tabs.lastIndex else if (i <= current) (current - 1).coerceAtLeast(0) else current)
    }

    private fun tabOf(w: WebView?): Tab? = tabs.firstOrNull { it.web === w }

    // ---------------------------------------------------------------- WebView

    private fun desktopUa(): String {
        val chrome = Regex("Chrome/([\\d.]+)").find(Http.defaultUserAgent)?.groupValues?.get(1) ?: "131.0.0.0"
        return "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/$chrome Safari/537.36"
    }

    private fun applySettings(w: WebView) {
        val s = Store.settings.value
        w.settings.userAgentString = if (s.desktopMode) desktopUa() else null
        w.settings.javaScriptCanOpenWindowsAutomatically = !s.blockPopups
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun createWebView(): WebView {
        val w = WebView(this)
        w.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            loadWithOverviewMode = true
            useWideViewPort = true
            builtInZoomControls = true
            displayZoomControls = false
            mediaPlaybackRequiresUserGesture = true
            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            setSupportMultipleWindows(true)
        }
        applySettings(w)
        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(w, true)
        w.addJavascriptInterface(blobs, "MDMBlob")
        w.setDownloadListener { url, ua, cd, mime, len -> onDownload(tabOf(w), url, ua, cd, mime, len) }
        w.setOnLongClickListener { onLongPress(w) }
        w.webViewClient = Client()
        w.webChromeClient = Chrome()
        return w
    }

    private fun syncNav(t: Tab?, w: WebView) {
        t ?: return
        t.url = w.url ?: t.url
        t.title = w.title ?: t.title
        t.canBack = w.canGoBack()
        t.canForward = w.canGoForward()
    }

    private inner class Client : WebViewClient() {
        override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
            val t = tabOf(view) ?: return
            if (url != null && url != t.url) {
                t.media.clear()
                t.blocked = 0
            }
            t.url = url ?: t.url
            syncNav(t, view)
        }

        override fun onPageFinished(view: WebView, url: String?) {
            syncNav(tabOf(view), view)
            url?.let { History.add(it, view.title ?: "") }
            CookieManager.getInstance().flush()
        }

        override fun doUpdateVisitedHistory(view: WebView, url: String?, isReload: Boolean) {
            syncNav(tabOf(view), view)
        }

        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            val uri = request.url
            return when (uri.scheme?.lowercase()) {
                "http", "https" -> {
                    if (!request.isForMainFrame || !Store.settings.value.adBlock || !AdBlock.isBlocked(uri.host)) return false
                    val t = tabOf(view)
                    when {
                        // A pop-up tab that goes straight to an ad network: close it.
                        t != null && t.opener != null && view.copyBackForwardList().size == 0 -> {
                            main.post { closeTab(t) }
                            Toast.makeText(this@BrowserActivity, "Ad pop-up blocked", Toast.LENGTH_SHORT).show()
                            true
                        }
                        // The page sends you to an ad without a tap: stay where you are.
                        !request.hasGesture() -> {
                            Toast.makeText(this@BrowserActivity, "Ad redirect blocked", Toast.LENGTH_SHORT).show()
                            true
                        }
                        else -> false
                    }
                }
                "about", "data", "blob", "javascript" -> false
                "intent" -> {
                    runCatching {
                        val i = Intent.parseUri(uri.toString(), Intent.URI_INTENT_SCHEME)
                        val fallback = i.getStringExtra("browser_fallback_url")
                        if (fallback != null) view.loadUrl(fallback)
                        else {
                            i.addCategory(Intent.CATEGORY_BROWSABLE)
                            i.component = null
                            i.selector = null
                            startActivity(i)
                        }
                    }
                    true
                }
                else -> {
                    // tel:, mailto:, market:, whatsapp: ... go to the app that handles them.
                    runCatching { startActivity(Intent(Intent.ACTION_VIEW, uri)) }
                    true
                }
            }
        }

        override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
            if (!request.isForMainFrame && Store.settings.value.adBlock && AdBlock.isBlocked(request.url.host)) {
                main.post { tabOf(view)?.let { it.blocked++ } }
                return WebResourceResponse("text/plain", "utf-8", java.io.ByteArrayInputStream(ByteArray(0)))
            }
            val path = request.url.path ?: return null
            if (MEDIA.containsMatchIn(path)) {
                val u = request.url.toString()
                main.post {
                    val t = tabOf(view) ?: return@post
                    if (u !in t.media) t.media += u
                }
            }
            return null
        }
    }

    private inner class Chrome : WebChromeClient() {
        override fun onProgressChanged(view: WebView, newProgress: Int) {
            tabOf(view)?.progress = newProgress
            syncNav(tabOf(view), view)
        }

        override fun onReceivedTitle(view: WebView, title: String?) {
            tabOf(view)?.title = title ?: ""
        }

        override fun onCreateWindow(view: WebView, isDialog: Boolean, isUserGesture: Boolean, resultMsg: Message): Boolean {
            if (Store.settings.value.blockPopups && !isUserGesture) {
                Toast.makeText(this@BrowserActivity, "Pop-up blocked", Toast.LENGTH_SHORT).show()
                return false
            }
            val t = newTab(null, opener = tabOf(view))
            (resultMsg.obj as WebView.WebViewTransport).webView = t.web
            resultMsg.sendToTarget()
            return true
        }

        override fun onCloseWindow(window: WebView) {
            tabOf(window)?.let { closeTab(it) }
        }

        override fun onShowCustomView(view: View, callback: CustomViewCallback) {
            customView = view
            customCallback = callback
            WindowInsetsControllerCompat(window, window.decorView).apply {
                hide(WindowInsetsCompat.Type.systemBars())
                systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            }
        }

        override fun onHideCustomView() = hideCustomView()
    }

    private fun hideCustomView() {
        customView = null
        customCallback?.onCustomViewHidden()
        customCallback = null
        WindowInsetsControllerCompat(window, window.decorView).show(WindowInsetsCompat.Type.systemBars())
    }

    // ---------------------------------------------------------------- downloads

    private fun onDownload(t: Tab?, url: String, ua: String?, cd: String?, mime: String?, len: Long) {
        // A tab opened only to start this download has no page of its own: use the page that opened it.
        val bareTab = t != null && t.web.copyBackForwardList().size == 0
        val page = (if (bareTab) t?.opener?.url else t?.url)?.takeIf { it.startsWith("http") }
        when {
            url.startsWith("blob:") -> {
                val name = Names.fromDisposition(cd)?.let(Names::sanitize) ?: "download_${System.currentTimeMillis()}"
                t?.let { blobs.request(it.web, url, name, page) }
                Toast.makeText(this, "Saving file from the page…", Toast.LENGTH_SHORT).show()
            }
            url.startsWith("data:") -> {
                val name = Names.fromDisposition(cd)?.let(Names::sanitize) ?: "download_${System.currentTimeMillis()}"
                blobs.saveDataUrl(url, name, page)
            }
            else -> {
                val c = Capture(
                    url = url, pageUrl = page, userAgent = ua ?: t?.web?.settings?.userAgentString,
                    cookie = CookieManager.getInstance().getCookie(url), contentDisposition = cd, mime = mime,
                    length = len, fromBrowser = true,
                )
                if (refreshId != 0L) refreshCapture = c else capture = c
            }
        }
        if (bareTab && t != null && !url.startsWith("blob:")) closeTab(t)
    }

    private fun captureLink(link: String, pageUrl: String?) {
        val c = Capture(
            url = link, pageUrl = pageUrl, userAgent = tab?.web?.settings?.userAgentString,
            cookie = CookieManager.getInstance().getCookie(link), fromBrowser = true,
        )
        if (refreshId != 0L) refreshCapture = c else capture = c
    }

    private fun onLongPress(w: WebView): Boolean {
        val r = w.hitTestResult
        val page = tabOf(w)?.url
        return when (r.type) {
            WebView.HitTestResult.SRC_ANCHOR_TYPE -> {
                linkMenu = LinkMenu(r.extra, null, page); true
            }
            WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE -> {
                val h = Handler(Looper.getMainLooper()) { m ->
                    linkMenu = LinkMenu(m.data.getString("url") ?: r.extra, m.data.getString("src") ?: r.extra, page)
                    true
                }
                w.requestFocusNodeHref(h.obtainMessage())
                true
            }
            WebView.HitTestResult.IMAGE_TYPE -> {
                linkMenu = LinkMenu(null, r.extra, page); true
            }
            else -> false
        }
    }

    private fun go(input: String) {
        val t = tab ?: return
        val url = Links.fromInput(input)
        t.url = url
        t.web.loadUrl(url)
    }

    private fun copy(text: String) {
        getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("link", text))
        Store.updateSettings { it.copy(lastClip = text) }
        Toast.makeText(this, "Link copied", Toast.LENGTH_SHORT).show()
    }

    // ---------------------------------------------------------------- UI

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    private fun Screen() {
        val t = tab
        BackHandler {
            val cur = tab
            when {
                customView != null -> hideCustomView()
                cur != null && cur.web.canGoBack() -> cur.web.goBack()
                cur != null && tabs.size > 1 -> closeTab(cur)
                else -> finish()
            }
        }
        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
            Column(Modifier.fillMaxSize().systemBarsPadding().imePadding()) {
                if (refreshId != 0L) RefreshBanner()
                AddressBar(t)
                if (t != null && t.progress < 100) {
                    LinearProgressIndicator(
                        progress = { t.progress / 100f },
                        modifier = Modifier.fillMaxWidth().height(2.dp),
                        drawStopIndicator = {},
                    )
                } else Spacer(Modifier.height(2.dp))
                AndroidView(factory = { container }, modifier = Modifier.weight(1f).fillMaxWidth())
                BottomBar(t)
            }
            customView?.let { v ->
                AndroidView(
                    factory = { FrameLayout(it).apply { setBackgroundColor(android.graphics.Color.BLACK) } },
                    update = { f ->
                        if (v.parent !== f) {
                            (v.parent as? ViewGroup)?.removeView(v)
                            f.removeAllViews()
                            f.addView(v, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
                        }
                    },
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }

        capture?.let { c ->
            AddDownloadDialog(
                capture = c,
                onDismiss = { capture = null },
                onOpenBrowser = { cc -> capture = null; tab?.web?.loadUrl(cc.url) },
                onAdded = { started ->
                    capture = null
                    Toast.makeText(this, if (started) "Downloading in MDM" else "Added to MDM", Toast.LENGTH_SHORT).show()
                },
            )
        }
        refreshCapture?.let { RefreshConfirm(it) }
        linkMenu?.let { LinkMenuDialog(it) }
        if (showTabs) TabsSheet()
        if (showMedia && t != null) MediaSheet(t)
        if (showBookmarks) BookmarksSheet()
    }

    @Composable
    private fun RefreshBanner() {
        val item = Store.get(refreshId)
        Row(
            Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.primaryContainer).padding(start = 12.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Default.Link, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer)
            Spacer(Modifier.width(8.dp))
            Text(
                "Getting a new link for \"${item?.fileName ?: "?"}\". Tap the file's download button on the page.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = { refreshId = 0 }) { Icon(Icons.Default.Close, "Stop waiting") }
        }
    }

    @Composable
    private fun AddressBar(t: Tab?) {
        val focus = LocalFocusManager.current
        var editing by remember { mutableStateOf(false) }
        var field by remember { mutableStateOf(TextFieldValue("")) }
        val shown = if (editing) field else TextFieldValue(t?.url?.let(::displayUrl) ?: "")
        Row(
            Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer).padding(start = 10.dp, end = 2.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BasicTextField(
                value = shown,
                onValueChange = { field = it },
                singleLine = true,
                textStyle = TextStyle(color = MaterialTheme.colorScheme.onSurface, fontSize = 15.sp),
                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = {
                    go(field.text)
                    focus.clearFocus()
                }),
                modifier = Modifier
                    .weight(1f)
                    .onFocusChanged { st ->
                        if (st.isFocused && !editing) {
                            val u = t?.url ?: ""
                            field = TextFieldValue(u, TextRange(0, u.length))
                        }
                        editing = st.isFocused
                    },
                decorationBox = { inner ->
                    Box(
                        Modifier.clip(RoundedCornerShape(20.dp)).background(MaterialTheme.colorScheme.surfaceContainerHighest)
                            .padding(horizontal = 14.dp, vertical = 9.dp),
                    ) {
                        if (shown.text.isEmpty()) {
                            Text("Search or type a link", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 15.sp)
                        }
                        inner()
                    }
                },
            )
            if (t != null && t.media.isNotEmpty()) {
                IconButton(onClick = { showMedia = true }) {
                    BadgedBox(badge = { Badge { Text("${t.media.size}") } }) {
                        Icon(Icons.Default.Movie, "Videos on this page", tint = Palette.bad)
                    }
                }
            }
            if (t != null && t.progress < 100) {
                IconButton(onClick = { t.web.stopLoading() }) { Icon(Icons.Default.Close, "Stop") }
            } else {
                IconButton(onClick = { t?.web?.reload() }) { Icon(Icons.Default.Refresh, "Reload") }
            }
        }
    }

    @Composable
    private fun BottomBar(t: Tab?) {
        var menu by remember { mutableStateOf(false) }
        Row(
            Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer).padding(vertical = 2.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(enabled = t?.canBack == true, onClick = { t?.web?.goBack() }) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back")
            }
            IconButton(enabled = t?.canForward == true, onClick = { t?.web?.goForward() }) {
                Icon(Icons.AutoMirrored.Filled.ArrowForward, "Forward")
            }
            IconButton(onClick = { tab?.web?.loadUrl(Store.settings.value.homepage) }) { Icon(Icons.Default.Home, "Home") }
            IconButton(onClick = { showTabs = true }) {
                Box(
                    Modifier.size(22.dp).border(2.dp, MaterialTheme.colorScheme.onSurface, RoundedCornerShape(5.dp)),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("${tabs.size}", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }
            }
            IconButton(onClick = {
                startActivity(Intent(this@BrowserActivity, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT))
            }) { Icon(Icons.Default.Download, "Downloads") }
            Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, "Menu") }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    val s = Store.settings.value
                    DropdownMenuItem(text = { Text("New tab") }, onClick = { menu = false; newTab(s.homepage, null) })
                    DropdownMenuItem(
                        text = { Text("Desktop site") },
                        trailingIcon = { if (s.desktopMode) Icon(Icons.Default.Check, null) },
                        onClick = {
                            menu = false
                            Store.updateSettings { it.copy(desktopMode = !it.desktopMode) }
                            tabs.forEach { applySettings(it.web) }
                            tab?.web?.reload()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text("Block pop-ups") },
                        trailingIcon = { if (s.blockPopups) Icon(Icons.Default.Check, null) },
                        onClick = {
                            menu = false
                            Store.updateSettings { it.copy(blockPopups = !it.blockPopups) }
                            tabs.forEach { applySettings(it.web) }
                        },
                    )
                    DropdownMenuItem(
                        text = { Text("Block ads" + (tab?.blocked?.takeIf { it > 0 }?.let { " ($it blocked)" } ?: "")) },
                        trailingIcon = { if (s.adBlock) Icon(Icons.Default.Check, null) },
                        onClick = {
                            menu = false
                            Store.updateSettings { it.copy(adBlock = !it.adBlock) }
                            tab?.web?.reload()
                        },
                    )
                    HorizontalDivider()
                    val cur = tab
                    val marked = cur != null && s.bookmarks.any { it.url == cur.url }
                    DropdownMenuItem(
                        text = { Text(if (marked) "Remove bookmark" else "Add bookmark") },
                        leadingIcon = { Icon(if (marked) Icons.Default.Star else Icons.Default.StarBorder, null) },
                        onClick = {
                            menu = false
                            if (cur != null && cur.url.startsWith("http")) {
                                Store.updateSettings { st ->
                                    st.copy(bookmarks = if (marked) st.bookmarks.filterNot { it.url == cur.url }
                                    else st.bookmarks + Bookmark(cur.url, cur.title.ifBlank { cur.url }))
                                }
                            }
                        },
                    )
                    DropdownMenuItem(text = { Text("Bookmarks & history") }, onClick = { menu = false; showBookmarks = true })
                    HorizontalDivider()
                    DropdownMenuItem(text = { Text("Copy page link") }, onClick = { menu = false; tab?.url?.let(::copy) })
                    DropdownMenuItem(text = { Text("Open in other browser") }, onClick = {
                        menu = false
                        tab?.url?.let { u ->
                            runCatching {
                                startActivity(Intent.createChooser(Intent(Intent.ACTION_VIEW, Uri.parse(u)), "Open with"))
                            }
                        }
                    })
                    DropdownMenuItem(text = { Text("Close browser") }, onClick = { menu = false; finish() })
                }
            }
        }
    }

    @Composable
    private fun RefreshConfirm(c: Capture) {
        val scope = rememberCoroutineScope()
        var busy by remember(c) { mutableStateOf(false) }
        val item = Store.get(refreshId)
        AlertDialog(
            onDismissRequest = { if (!busy) refreshCapture = null },
            title = { Text(if (busy) "Checking the new link…" else "Use this link?") },
            text = {
                Column {
                    Text("For: ${item?.fileName ?: "?"}", style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.height(6.dp))
                    Text(c.url, maxLines = 3, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            },
            confirmButton = {
                TextButton(enabled = !busy, onClick = {
                    busy = true
                    val id = refreshId
                    scope.launch {
                        val err = withContext(Dispatchers.IO) { Engine.refreshLink(id, c.url, c.pageUrl, c.userAgent, c.cookie) }
                        busy = false
                        refreshCapture = null
                        if (err == null) {
                            refreshId = 0
                            Toast.makeText(this@BrowserActivity, "Link updated, download continues", Toast.LENGTH_LONG).show()
                            startActivity(Intent(this@BrowserActivity, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT))
                        } else {
                            Toast.makeText(this@BrowserActivity, "Not used: $err", Toast.LENGTH_LONG).show()
                        }
                    }
                }) { Text("Use link") }
            },
            dismissButton = {
                TextButton(enabled = !busy, onClick = { refreshCapture = null; capture = c }) { Text("New download instead") }
            },
        )
    }

    @Composable
    private fun LinkMenuDialog(m: LinkMenu) {
        val close = { linkMenu = null }
        AlertDialog(
            onDismissRequest = close,
            title = {
                Text(m.link ?: m.image ?: "", maxLines = 3, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
            },
            text = {
                Column {
                    m.link?.takeIf { it.startsWith("http") }?.let { link ->
                        MenuLine("Download link with MDM") { close(); captureLink(link, m.pageUrl) }
                        MenuLine("Open in new tab") { close(); newTab(link, tab) }
                        MenuLine("Copy link") { close(); copy(link) }
                    }
                    m.image?.takeIf { it.startsWith("http") || it.startsWith("data:") }?.let { img ->
                        MenuLine("Download image") {
                            close()
                            if (img.startsWith("data:")) blobs.saveDataUrl(img, "image_${System.currentTimeMillis()}", m.pageUrl)
                            else captureLink(img, m.pageUrl)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = close) { Text("Close") } },
        )
    }

    @Composable
    private fun MenuLine(label: String, onClick: () -> Unit) {
        Text(
            label,
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp)).clickable(onClick = onClick).padding(vertical = 12.dp, horizontal = 4.dp),
        )
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    private fun TabsSheet() {
        ModalBottomSheet(onDismissRequest = { showTabs = false }) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("${tabs.size} tabs", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                TextButton(onClick = { showTabs = false; newTab(Store.settings.value.homepage, null) }) {
                    Icon(Icons.Default.Add, null)
                    Spacer(Modifier.width(4.dp))
                    Text("New tab")
                }
            }
            LazyColumn(Modifier.padding(bottom = 24.dp)) {
                items(tabs.toList(), key = { System.identityHashCode(it) }) { t ->
                    val i = tabs.indexOf(t)
                    ListItem(
                        headlineContent = { Text(t.title.ifBlank { t.url.ifBlank { "New tab" } }, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        supportingContent = { Text(displayUrl(t.url), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        trailingContent = { IconButton(onClick = { closeTab(t) }) { Icon(Icons.Default.Close, "Close tab") } },
                        colors = ListItemDefaults.colors(
                            containerColor = if (i == current) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
                        ),
                        modifier = Modifier.clickable { select(i); showTabs = false },
                    )
                }
            }
        }
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    private fun MediaSheet(t: Tab) {
        ModalBottomSheet(onDismissRequest = { showMedia = false }) {
            Text(
                "Media on this page",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )
            LazyColumn(Modifier.padding(bottom = 24.dp)) {
                items(t.media.toList().asReversed()) { u ->
                    ListItem(
                        headlineContent = { Text(Names.guess(u, null, null), maxLines = 2, overflow = TextOverflow.Ellipsis) },
                        supportingContent = { Text(Uri.parse(u).host ?: "", maxLines = 1) },
                        leadingContent = { Icon(Icons.Default.Movie, null, tint = Palette.bad) },
                        trailingContent = { Icon(Icons.Default.Download, "Download") },
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        modifier = Modifier.clickable { showMedia = false; captureLink(u, t.url) },
                    )
                }
            }
        }
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    private fun BookmarksSheet() {
        var page by remember { mutableIntStateOf(0) }
        val s by Store.settings.collectAsState()
        val visits by History.visits.collectAsState()
        val open = { url: String -> showBookmarks = false; tab?.web?.loadUrl(url); Unit }
        ModalBottomSheet(onDismissRequest = { showBookmarks = false }) {
            TabRow(selectedTabIndex = page) {
                M3Tab(selected = page == 0, onClick = { page = 0 }, text = { Text("Bookmarks") })
                M3Tab(selected = page == 1, onClick = { page = 1 }, text = { Text("History") })
            }
            LazyColumn(Modifier.padding(bottom = 24.dp).height(460.dp)) {
                if (page == 0) {
                    if (s.bookmarks.isEmpty()) item {
                        Text("No bookmarks yet. Use ⋮ → Add bookmark on a page.", Modifier.padding(16.dp),
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    items(s.bookmarks, key = { it.url }) { b ->
                        ListItem(
                            headlineContent = { Text(b.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            supportingContent = { Text(displayUrl(b.url), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            leadingContent = { Icon(Icons.Default.Star, null, tint = Palette.warn) },
                            trailingContent = {
                                IconButton(onClick = { Store.updateSettings { st -> st.copy(bookmarks = st.bookmarks.filterNot { it.url == b.url }) } }) {
                                    Icon(Icons.Default.Close, "Remove")
                                }
                            },
                            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                            modifier = Modifier.clickable { open(b.url) },
                        )
                    }
                } else {
                    if (visits.isNotEmpty()) item {
                        TextButton(onClick = { History.clear() }, modifier = Modifier.padding(horizontal = 8.dp)) { Text("Clear history") }
                    }
                    items(visits, key = { it.url + it.time }) { v ->
                        ListItem(
                            headlineContent = { Text(v.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            supportingContent = {
                                Text(
                                    DateUtils.getRelativeTimeSpanString(v.time).toString() + " · " + displayUrl(v.url),
                                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                                )
                            },
                            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                            modifier = Modifier.clickable { open(v.url) },
                        )
                    }
                }
            }
        }
    }

    private fun displayUrl(u: String): String = u.removePrefix("https://").removePrefix("http://").removePrefix("www.")

    companion object {
        const val EXTRA_URL = "url"
        const val EXTRA_REFRESH_ID = "refresh_id"
        private val MEDIA = Regex("\\.(mp4|webm|mkv|mov|m4v|3gp|flv|mp3|m4a|aac|ogg|opus|flac|wav)$", RegexOption.IGNORE_CASE)
    }
}
