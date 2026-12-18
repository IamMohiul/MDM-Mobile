package com.personal.mdm.data

import android.webkit.MimeTypeMap
import java.net.URLDecoder
import java.util.Locale

enum class Category(val label: String, val exts: Set<String>) {
    VIDEO("Video", setOf("mp4", "mkv", "webm", "avi", "mov", "m4v", "3gp", "flv", "wmv", "ts", "mpg", "mpeg")),
    MUSIC("Music", setOf("mp3", "m4a", "aac", "flac", "wav", "ogg", "opus", "wma", "amr")),
    DOCUMENTS("Documents", setOf("pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "txt", "epub", "csv", "rtf", "odt")),
    COMPRESSED("Compressed", setOf("zip", "rar", "7z", "tar", "gz", "bz2", "xz", "tgz", "iso")),
    PROGRAMS("Programs", setOf("apk", "xapk", "apks", "apkm", "exe", "msi", "dmg", "deb", "obb")),
    IMAGES("Images", setOf("jpg", "jpeg", "png", "gif", "webp", "bmp", "svg", "heic", "avif")),
    OTHER("Other", emptySet());

    companion object {
        fun of(fileName: String, mime: String?): Category {
            val ext = fileName.substringAfterLast('.', "").lowercase(Locale.ROOT)
            entries.firstOrNull { ext in it.exts }?.let { return it }
            val m = mime.orEmpty()
            return when {
                m.startsWith("video/") -> VIDEO
                m.startsWith("audio/") -> MUSIC
                m.startsWith("image/") -> IMAGES
                m == "application/vnd.android.package-archive" -> PROGRAMS
                m.contains("zip") || m.contains("rar") || m.contains("7z") -> COMPRESSED
                m == "application/pdf" -> DOCUMENTS
                else -> OTHER
            }
        }

        fun byLabel(label: String): Category = entries.firstOrNull { it.label == label } ?: OTHER
    }
}

object Names {
    private val illegal = Regex("[\\\\/:*?\"<>|\\x00-\\x1f]")

    fun sanitize(name: String): String {
        val s = name.replace(illegal, "_").trim().trim('.').take(180)
        return s.ifEmpty { "download" }
    }

    /** Filename from Content-Disposition, else from the URL path; adds an extension from the MIME type when missing. */
    fun guess(url: String, contentDisposition: String?, mime: String?): String {
        var raw = fromDisposition(contentDisposition)
        if (raw.isNullOrBlank()) {
            val path = url.substringBefore('?').substringBefore('#').trimEnd('/')
            raw = runCatching { URLDecoder.decode(path.substringAfterLast('/'), "UTF-8") }
                .getOrDefault(path.substringAfterLast('/'))
        }
        if (raw.isNullOrBlank() || raw.contains("://")) raw = "download"
        var name: String = sanitize(raw)
        val cleanMime = mime?.substringBefore(';')?.trim()?.lowercase(Locale.ROOT)
        if (!name.contains('.') && cleanMime != null && cleanMime != "application/octet-stream") {
            MimeTypeMap.getSingleton().getExtensionFromMimeType(cleanMime)?.let { name = "$name.$it" }
        }
        return name
    }

    fun fromDisposition(cd: String?): String? {
        if (cd.isNullOrBlank()) return null
        Regex("filename\\*\\s*=\\s*([^']*)'[^']*'([^;]+)", RegexOption.IGNORE_CASE).find(cd)?.let { m ->
            val charset = m.groupValues[1].ifBlank { "UTF-8" }
            return runCatching { URLDecoder.decode(m.groupValues[2].trim().trim('"'), charset) }.getOrNull()
        }
        Regex("filename\\s*=\\s*\"([^\"]*)\"", RegexOption.IGNORE_CASE).find(cd)?.let { return it.groupValues[1] }
        Regex("filename\\s*=\\s*([^;]+)", RegexOption.IGNORE_CASE).find(cd)?.let { return it.groupValues[1].trim() }
        return null
    }

    fun mimeFor(fileName: String): String {
        val ext = fileName.substringAfterLast('.', "").lowercase(Locale.ROOT)
        return MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "application/octet-stream"
    }
}

object Links {
    private val urlRegex = Regex("""https?://[^\s<>"'`]+""", RegexOption.IGNORE_CASE)

    /** First http(s) link in a piece of text (a shared message often has a title before the link). */
    fun extract(text: String?): String? =
        text?.let { urlRegex.find(it)?.value?.trimEnd('.', ',', ')', ']', '!', '?', ';') }

    /** What the user typed in the address bar: a URL, a bare domain, or a search. */
    fun fromInput(input: String): String {
        val t = input.trim()
        if (t.startsWith("http://", true) || t.startsWith("https://", true) ||
            t.startsWith("about:", true) || t.startsWith("file:", true)
        ) return t
        if (!t.contains(' ') && Regex("^[\\w-]+(\\.[\\w-]+)+(:\\d+)?(/.*)?$").matches(t)) return "https://$t"
        return "https://www.google.com/search?q=" + java.net.URLEncoder.encode(t, "UTF-8")
    }
}

object Fmt {
    fun bytes(b: Long): String {
        if (b < 0) return "?"
        if (b < 1024) return "$b B"
        val units = arrayOf("KB", "MB", "GB", "TB")
        var v = b / 1024.0
        var i = 0
        while (v >= 1024 && i < units.size - 1) { v /= 1024; i++ }
        return if (v >= 100) String.format(Locale.US, "%.0f %s", v, units[i])
        else String.format(Locale.US, "%.1f %s", v, units[i])
    }

    fun speed(bps: Long): String = bytes(bps) + "/s"

    fun eta(seconds: Long): String = when {
        seconds < 0 -> ""
        seconds < 60 -> "${seconds}s"
        seconds < 3600 -> "${seconds / 60}m ${seconds % 60}s"
        else -> "${seconds / 3600}h ${(seconds % 3600) / 60}m"
    }
}
