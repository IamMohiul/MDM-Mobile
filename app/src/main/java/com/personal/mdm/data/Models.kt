package com.personal.mdm.data

import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient

@Serializable
enum class Status { QUEUED, RUNNING, PAUSED, DONE, ERROR }

/** One byte range of a multi-connection download. [end] is inclusive; [pos] is the next byte to write. */
@Serializable
data class Seg(val start: Long, val end: Long, val pos: Long)

@Serializable
data class DownloadItem(
    val id: Long,
    /** The link the user gave (re-resolved on every start, so expiring redirects still work). */
    val url: String,
    /** The page the link came from, sent as Referer and used for "Refresh link". */
    val pageUrl: String? = null,
    val userAgent: String? = null,
    /** Cookies captured when the link came from the in-app browser (live WebView cookies are added too). */
    val cookie: String? = null,
    val fileName: String,
    val mime: String? = null,
    val category: String,
    val total: Long = -1,
    val done: Long = 0,
    val resumable: Boolean = false,
    val threads: Int = 8,
    val status: Status = Status.QUEUED,
    val error: String? = null,
    /** True when the error was a network problem: it is retried automatically when the network comes back. */
    val retryable: Boolean = false,
    val autoRetries: Int = 0,
    /** MediaStore content:// uri of the file being written. */
    val uri: String? = null,
    val segments: List<Seg> = emptyList(),
    val createdAt: Long = System.currentTimeMillis(),
    val finishedAt: Long = 0,
    /** Where the file was saved, for display (set when it is created). */
    val dir: String? = null,
    @Transient val speed: Long = 0,
) {
    val folder: String get() = dir ?: "Download/MDM/$category"
    val progress: Float get() = if (total > 0) (done.toFloat() / total).coerceIn(0f, 1f) else 0f
    val active: Boolean get() = status == Status.RUNNING || status == Status.QUEUED
}

@Serializable
data class Settings(
    /** Connections per download. */
    val threads: Int = 8,
    /** Downloads running at the same time. */
    val maxParallel: Int = 3,
    val wifiOnly: Boolean = false,
    val watchClipboard: Boolean = true,
    /** Last clipboard link already offered, so the same copied link is not offered twice. */
    val lastClip: String = "",
    val desktopMode: Boolean = false,
    val blockPopups: Boolean = true,
    val homepage: String = "https://www.google.com",
    /** Browser: block requests to known ad/tracker domains. */
    val adBlock: Boolean = true,
    val bookmarks: List<Bookmark> = emptyList(),
    /** Scheduler: start everything waiting at [startMinute], pause at [stopMinute] (minutes after midnight). */
    val scheduleOn: Boolean = false,
    val startMinute: Int = 2 * 60,
    val stopMinute: Int = 8 * 60,
    val onlyWhileCharging: Boolean = false,
    /** Pause when the battery drops to this percent (0 = never). */
    val minBattery: Int = 0,
    /** Bytes per second for all downloads together (0 = no limit). */
    val speedLimit: Long = 0,
    /** A folder the user picked (Storage Access Framework tree), instead of Download/MDM. */
    val folderUri: String? = null,
    val folderLabel: String? = null,
)

@Serializable
data class Bookmark(val url: String, val title: String)

@Serializable
data class Visit(val url: String, val title: String, val time: Long)

@Serializable
data class SavedState(
    val items: List<DownloadItem> = emptyList(),
    val settings: Settings = Settings(),
    val nextId: Long = 1,
)

/** What a new download needs; produced by the add dialog. */
data class NewDownload(
    val url: String,
    val fileName: String,
    val category: String,
    val mime: String?,
    val total: Long,
    val resumable: Boolean,
    val pageUrl: String?,
    val userAgent: String?,
    val cookie: String?,
)
