package com.personal.mdm.browser

import android.content.Context
import android.net.Uri
import android.util.Base64
import android.webkit.JavascriptInterface
import android.webkit.MimeTypeMap
import android.webkit.WebView
import com.personal.mdm.data.Category
import com.personal.mdm.data.DownloadItem
import com.personal.mdm.data.Names
import com.personal.mdm.data.Status
import com.personal.mdm.data.Store
import com.personal.mdm.engine.Notifier
import com.personal.mdm.engine.Storage
import org.json.JSONObject
import java.io.OutputStream
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * Saves files that a page builds in memory (blob: and data: links), which no server can send again.
 * The page reads the blob in 1 MB pieces and hands them over; only requests MDM itself started are accepted.
 */
class BlobBridge(
    private val ctx: Context,
    private val onResult: (name: String, ok: Boolean, error: String?) -> Unit,
) {
    private class Pending(var name: String, val pageUrl: String?) {
        var uri: Uri? = null
        var out: OutputStream? = null
        var written = 0L
        var dir: String? = null
    }

    private val pending = ConcurrentHashMap<String, Pending>()

    fun request(web: WebView, blobUrl: String, name: String, pageUrl: String?) {
        val token = UUID.randomUUID().toString()
        pending[token] = Pending(name, pageUrl)
        val js = """
            (function(){
              var u=${JSONObject.quote(blobUrl)}, t=${JSONObject.quote(token)};
              fetch(u).then(function(r){return r.blob();}).then(async function(b){
                MDMBlob.start(t, String(b.size), b.type||'');
                var CH=1048576;
                for (var o=0;o<b.size;o+=CH){
                  var d = await new Promise(function(res,rej){
                    var fr=new FileReader(); fr.onload=function(){res(fr.result)}; fr.onerror=function(){rej(fr.error)};
                    fr.readAsDataURL(b.slice(o,o+CH));
                  });
                  MDMBlob.chunk(t, d.substring(d.indexOf(',')+1));
                }
                MDMBlob.end(t);
              }).catch(function(e){ MDMBlob.fail(t, String(e)); });
            })();
        """.trimIndent()
        web.evaluateJavascript(js, null)
    }

    @JavascriptInterface
    fun start(token: String, size: String, mime: String) {
        val p = pending[token] ?: return
        try {
            if (!p.name.contains('.') && mime.isNotBlank()) {
                MimeTypeMap.getSingleton().getExtensionFromMimeType(mime.substringBefore(';'))?.let { p.name += ".$it" }
            }
            val cat = Category.of(p.name, mime).label
            val (uri, actual, dir) = Storage.create(ctx, p.name, cat)
            p.dir = dir
            p.uri = uri
            p.name = actual
            p.out = ctx.contentResolver.openOutputStream(uri)
        } catch (e: Exception) {
            fail(token, e.message ?: "Could not create the file")
        }
    }

    @JavascriptInterface
    fun chunk(token: String, b64: String) {
        val p = pending[token] ?: return
        val out = p.out ?: return
        try {
            val bytes = Base64.decode(b64, Base64.DEFAULT)
            out.write(bytes)
            p.written += bytes.size
        } catch (e: Exception) {
            fail(token, e.message ?: "Write failed")
        }
    }

    @JavascriptInterface
    fun end(token: String) {
        val p = pending.remove(token) ?: return
        val uri = p.uri ?: return
        runCatching { p.out?.close() }
        Storage.finish(ctx, uri)
        addFinished(p.name, uri, p.written, p.pageUrl, "blob", p.dir)
        onResult(p.name, true, null)
    }

    @JavascriptInterface
    fun fail(token: String, msg: String) {
        val p = pending.remove(token) ?: return
        runCatching { p.out?.close() }
        Storage.delete(ctx, p.uri?.toString())
        onResult(p.name, false, msg)
    }

    /** data:[mime][;base64],payload */
    fun saveDataUrl(url: String, name: String, pageUrl: String?) {
        try {
            val meta = url.substringAfter("data:").substringBefore(',')
            val payload = url.substringAfter(',')
            val mime = meta.substringBefore(';').ifBlank { "application/octet-stream" }
            val bytes = if (meta.contains(";base64")) Base64.decode(payload, Base64.DEFAULT)
            else Uri.decode(payload).toByteArray()
            var n = name
            if (!n.contains('.')) MimeTypeMap.getSingleton().getExtensionFromMimeType(mime)?.let { n += ".$it" }
            val (uri, actual, dir) = Storage.create(ctx, n, Category.of(n, mime).label)
            ctx.contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
            Storage.finish(ctx, uri)
            addFinished(actual, uri, bytes.size.toLong(), pageUrl, "data", dir)
            onResult(actual, true, null)
        } catch (e: Exception) {
            onResult(name, false, e.message)
        }
    }

    private fun addFinished(name: String, uri: Uri, size: Long, pageUrl: String?, kind: String, dir: String?) {
        val item = DownloadItem(
            id = Store.newId(), url = "$kind:" + (pageUrl ?: ""), pageUrl = pageUrl, fileName = name,
            mime = Names.mimeFor(name), category = Category.of(name, null).label, total = size, done = size,
            status = Status.DONE, uri = uri.toString(), finishedAt = System.currentTimeMillis(), dir = dir,
        )
        Store.add(item)
        Notifier.done(ctx, item)
    }
}
