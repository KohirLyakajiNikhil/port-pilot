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
import org.json.JSONObject

private val Context.hostKeysDataStore: DataStore<Preferences> by preferencesDataStore(name = "known_hosts_datastore")

data class HostKeyRecord(
    val host: String,
    val port: Int,
    val keyType: String,
    val fingerprint: String,
    val updatedAt: Long = System.currentTimeMillis()
)

/**
 * Trust-on-first-use store for SSH server host keys, keyed by host:port.
 * It is intentionally local-only and never silently replaced: replacing a
 * record requires an explicit user confirmation in the UI.
 */
object HostKeyRepository {

    private lateinit var appContext: Context
    private val mutex = Mutex()
    private val KNOWN_HOSTS_KEY = stringPreferencesKey("known_hosts_json")

    fun initialize(context: Context) {
        appContext = context.applicationContext
    }

    private fun requireContext(): Context {
        check(::appContext.isInitialized) { "HostKeyRepository not initialized." }
        return appContext
    }

    suspend fun find(host: String, port: Int): HostKeyRecord? = withContext(Dispatchers.IO) {
        mutex.withLock { readAll()[storageKey(host, port)] }
    }

    suspend fun listAll(): List<HostKeyRecord> = withContext(Dispatchers.IO) {
        mutex.withLock {
            readAll().values.sortedWith(compareBy<HostKeyRecord> { it.host.lowercase() }.thenBy { it.port })
        }
    }

    suspend fun save(record: HostKeyRecord) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val all = readAll().toMutableMap()
            all[storageKey(record.host, record.port)] = record
            writeAll(all)
        }
    }

    suspend fun delete(host: String, port: Int) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val all = readAll().toMutableMap()
            all.remove(storageKey(host, port))
            writeAll(all)
        }
    }

    suspend fun clearAll() = withContext(Dispatchers.IO) {
        mutex.withLock {
            requireContext().hostKeysDataStore.edit { prefs -> prefs.remove(KNOWN_HOSTS_KEY) }
        }
    }

    private suspend fun readAll(): Map<String, HostKeyRecord> {
        val raw = requireContext().hostKeysDataStore.data.first()[KNOWN_HOSTS_KEY] ?: return emptyMap()
        val result = mutableMapOf<String, HostKeyRecord>()
        try {
            val json = JSONObject(raw)
            val keys = json.keys()
            while (keys.hasNext()) {
                val storageKey = keys.next()
                val obj = json.optJSONObject(storageKey) ?: continue
                val host = obj.optString("host")
                val port = obj.optInt("port")
                val keyType = obj.optString("keyType")
                val fingerprint = obj.optString("fingerprint")
                if (host.isNotBlank() && port > 0 && keyType.isNotBlank() && fingerprint.isNotBlank()) {
                    result[storageKey] = HostKeyRecord(
                        host = host,
                        port = port,
                        keyType = keyType,
                        fingerprint = fingerprint,
                        updatedAt = obj.optLong("updatedAt", 0L)
                    )
                }
            }
        } catch (_: Exception) {
            // Corrupt store behaves as empty and will be re-trusted explicitly.
        }
        return result
    }

    private suspend fun writeAll(records: Map<String, HostKeyRecord>) {
        val json = JSONObject()
        records.forEach { (key, record) ->
            json.put(
                key,
                JSONObject().apply {
                    put("host", record.host)
                    put("port", record.port)
                    put("keyType", record.keyType)
                    put("fingerprint", record.fingerprint)
                    put("updatedAt", record.updatedAt)
                }
            )
        }
        requireContext().hostKeysDataStore.edit { settings ->
            settings[KNOWN_HOSTS_KEY] = json.toString()
        }
    }

    private fun storageKey(host: String, port: Int): String = "${host.trim().lowercase()}|$port"
}
