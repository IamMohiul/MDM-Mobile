package com.personal.mdm.browser

import android.content.Context
import com.personal.mdm.data.Visit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import java.io.File

/** Pages visited in the MDM browser (newest first, last 500). */
object History {
    private lateinit var file: File
    private val json = Json { ignoreUnknownKeys = true }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _visits = MutableStateFlow<List<Visit>>(emptyList())
    val visits: StateFlow<List<Visit>> = _visits

    fun init(ctx: Context) {
        file = File(ctx.filesDir, "history.json")
        scope.launch {
            runCatching { if (file.exists()) _visits.value = json.decodeFromString(file.readText()) }
        }
    }

    fun add(url: String, title: String) {
        if (!url.startsWith("http")) return
        _visits.update { list ->
            val rest = list.filterNot { it.url == url }
            (listOf(Visit(url, title.ifBlank { url }, System.currentTimeMillis())) + rest).take(500)
        }
        save()
    }

    fun clear() {
        _visits.value = emptyList()
        save()
    }

    private fun save() {
        val snapshot = _visits.value
        scope.launch { runCatching { file.writeText(json.encodeToString(snapshot)) } }
    }
}
