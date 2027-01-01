package com.portpilot.app.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

private val Context.commandHistoryDataStore: DataStore<Preferences> by preferencesDataStore(name = "command_history_datastore")

/** One remembered command for the terminal history palette. */
data class CommandHistoryEntry(
    val command: String,
    val host: String = "",
    val timestamp: Long = System.currentTimeMillis()
)

/**
 * Local, most-recent-first history of commands run through Port Pilot —
 * typed at the terminal, executed as snippets, or run across multiple
 * servers. Capped at [MAX_ENTRIES]; identical commands are deduplicated
 * (the newest occurrence moves to the front).
 */
object CommandHistoryRepository {

    private lateinit var appContext: Context
    private val mutex = Mutex()
    private val KEY = stringPreferencesKey("command_history_json")
    private const val MAX_ENTRIES = 200

    fun initialize(context: Context) {
        appContext = context.applicationContext
    }

    private fun requireContext(): Context {
        check(::appContext.isInitialized) { "CommandHistoryRepository not initialized." }
        return appContext
    }

    suspend fun listAll(): List<CommandHistoryEntry> = withContext(Dispatchers.IO) {
        mutex.withLock { readAll() }
    }

    suspend fun add(entry: CommandHistoryEntry) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val all = readAll().toMutableList()
            all.removeAll { it.command.equals(entry.command, ignoreCase = true) }
            all.add(0, entry)
            writeAll(all.take(MAX_ENTRIES))
        }
    }

    suspend fun clearAll() = withContext(Dispatchers.IO) {
        mutex.withLock {
            requireContext().commandHistoryDataStore.edit { prefs -> prefs.remove(KEY) }
        }
    }

    private suspend fun readAll(): List<CommandHistoryEntry> {
        val raw = requireContext().commandHistoryDataStore.data.first()[KEY] ?: return emptyList()
        val result = mutableListOf<CommandHistoryEntry>()
        try {
            val array = JSONArray(raw)
            for (i in 0 until array.length()) {
                val obj = array.optJSONObject(i) ?: continue
                val command = obj.optString("command")
                if (command.isBlank()) continue
                result.add(
                    CommandHistoryEntry(
                        command = command,
                        host = obj.optString("host"),
                        timestamp = obj.optLong("timestamp", 0L)
                    )
                )
            }
        } catch (_: Exception) {
            // Corrupt store behaves as empty.
        }
        return result
    }

    private suspend fun writeAll(entries: List<CommandHistoryEntry>) {
        val array = JSONArray()
        entries.forEach { entry ->
            array.put(
                JSONObject().apply {
                    put("command", entry.command)
                    put("host", entry.host)
                    put("timestamp", entry.timestamp)
                }
            )
        }
        requireContext().commandHistoryDataStore.edit { prefs ->
            prefs[KEY] = array.toString()
        }
    }
}
