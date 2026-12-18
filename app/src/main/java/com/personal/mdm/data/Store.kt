package com.personal.mdm.data

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import java.io.File

/** The download list and settings, kept in memory and saved to state.json (like the PC app). */
object Store {
    private lateinit var file: File
    private val _items = MutableStateFlow<List<DownloadItem>>(emptyList())
    private val _settings = MutableStateFlow(Settings())
    val items: StateFlow<List<DownloadItem>> = _items
    val settings: StateFlow<Settings> = _settings

    private var nextId = 1L
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = false }
    private val saveSignal = Channel<Unit>(Channel.CONFLATED)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun init(ctx: Context) {
        file = File(ctx.filesDir, "state.json")
        runCatching {
            if (file.exists()) {
                val s = json.decodeFromString<SavedState>(file.readText())
                nextId = s.nextId
                _settings.value = s.settings
                // A download that was running when the app died is queued again; it resumes when the app opens.
                _items.value = s.items.map {
                    if (it.status == Status.RUNNING) it.copy(status = Status.QUEUED) else it
                }
            }
        }
        scope.launch {
            for (x in saveSignal) {
                delay(1500)
                writeNow()
            }
        }
    }

    @Synchronized
    fun newId(): Long = nextId++

    fun get(id: Long): DownloadItem? = _items.value.firstOrNull { it.id == id }

    fun add(item: DownloadItem) {
        _items.update { it + item }
        save()
    }

    fun update(id: Long, f: (DownloadItem) -> DownloadItem) {
        _items.update { list -> list.map { if (it.id == id) f(it) else it } }
        save()
    }

    fun remove(id: Long) {
        _items.update { list -> list.filterNot { it.id == id } }
        save()
    }

    fun updateSettings(f: (Settings) -> Settings) {
        _settings.update(f)
        save()
    }

    fun save() {
        saveSignal.trySend(Unit)
    }

    @Synchronized
    fun writeNow() {
        runCatching {
            val text = json.encodeToString(SavedState(_items.value, _settings.value, nextId))
            val tmp = File(file.parentFile, "state.json.tmp")
            tmp.writeText(text)
            if (!tmp.renameTo(file)) {
                file.delete()
                tmp.renameTo(file)
            }
        }
    }
}
