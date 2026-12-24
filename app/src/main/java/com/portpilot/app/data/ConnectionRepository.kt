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
import java.util.UUID

private val Context.connectionsDataStore: DataStore<Preferences> by preferencesDataStore(name = "connections_datastore")

/**
 * Local, offline-first connection storage.
 *
 * Secrets are encrypted by [CredentialCipher] before being written to
 * DataStore. Legacy plaintext records from v1.0.0 are decrypted transparently
 * and re-written encrypted during the first load.
 */
object ConnectionRepository {

    private lateinit var appContext: Context
    private val mutex = Mutex()

    private val CONNECTIONS_KEY = stringPreferencesKey("connections_json")
    private val LAST_ACTIVE_KEY = stringPreferencesKey("last_active_connection_id")

    fun initialize(context: Context) {
        appContext = context.applicationContext
    }

    private fun requireContext(): Context {
        check(::appContext.isInitialized) { "ConnectionRepository not initialized. Call initialize(context) first." }
        return appContext
    }

    suspend fun saveConnections(connections: List<Connection>) = withContext(Dispatchers.IO) {
        mutex.withLock { writeConnections(connections) }
    }

    suspend fun loadConnections(): List<Connection> = withContext(Dispatchers.IO) {
        mutex.withLock {
            val (connections, legacyPlaintextSecrets) = readConnections()
            if (legacyPlaintextSecrets) {
                writeConnections(connections)
            }
            connections
        }
    }

    suspend fun saveConnection(connection: Connection) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val existing = readConnections().first.filter { it.id != connection.id }
            writeConnections(existing + connection)
        }
    }

    suspend fun deleteConnection(id: String) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val existing = readConnections().first.filter { it.id != id }
            writeConnections(existing)
        }
    }

    suspend fun getConnection(id: String): Connection? = withContext(Dispatchers.IO) {
        mutex.withLock { readConnections().first.find { it.id == id } }
    }

    suspend fun setConnectionStatus(id: String, isConnected: Boolean) {
        withContext(Dispatchers.IO) {
            mutex.withLock {
                val existing = readConnections().first
                val conn = existing.find { it.id == id } ?: return@withLock
                val updated = conn.copy(
                    isConnected = isConnected,
                    lastConnected = if (isConnected) System.currentTimeMillis() else conn.lastConnected
                )
                writeConnections(existing.filter { it.id != id } + updated)
                if (isConnected) setLastActiveLocked(id)
            }
        }
    }

    suspend fun setLastActive(id: String) {
        withContext(Dispatchers.IO) {
            mutex.withLock { setLastActiveLocked(id) }
        }
    }

    suspend fun getLastActive(): String? = withContext(Dispatchers.IO) {
        requireContext().connectionsDataStore.data.first()[LAST_ACTIVE_KEY]
    }

    private suspend fun setLastActiveLocked(id: String) {
        requireContext().connectionsDataStore.edit { settings ->
            settings[LAST_ACTIVE_KEY] = id
        }
    }

    private suspend fun writeConnections(connections: List<Connection>) {
        val array = JSONArray()
        connections.forEach { array.put(connectionToJson(it)) }
        requireContext().connectionsDataStore.edit { settings ->
            settings[CONNECTIONS_KEY] = array.toString()
        }
    }

    private suspend fun readConnections(): Pair<List<Connection>, Boolean> {
        val raw = requireContext().connectionsDataStore.data.first()[CONNECTIONS_KEY]
            ?: return emptyList<Connection>() to false
        val result = mutableListOf<Connection>()
        var legacyPlaintextSecrets = false
        try {
            val array = JSONArray(raw)
            for (i in 0 until array.length()) {
                val obj = array.getJSONObject(i)
                if (hasLegacyPlaintextSecret(obj)) legacyPlaintextSecrets = true
                result.add(connectionFromJson(obj))
            }
        } catch (_: Exception) {
            // Keep whatever parsed successfully. We never overwrite unparseable data here.
        }
        return result to legacyPlaintextSecrets
    }

    private fun hasLegacyPlaintextSecret(obj: JSONObject): Boolean {
        return listOf("password", "privateKey", "keyPassphrase").any { field ->
            val value = obj.optString(field)
            value.isNotEmpty() && !CredentialCipher.isEncrypted(value)
        }
    }

    private fun connectionToJson(c: Connection): JSONObject {
        return JSONObject().apply {
            put("id", c.id)
            put("name", c.name)
            put("host", c.host)
            put("port", c.port)
            put("username", c.username)
            put("authMethod", c.authMethod.name)
            put("password", CredentialCipher.encrypt(c.password) ?: "")
            put("privateKey", CredentialCipher.encrypt(c.privateKey) ?: "")
            put("keyFilePath", c.keyFilePath ?: "")
            put("keyPassphrase", CredentialCipher.encrypt(c.keyPassphrase) ?: "")
            put("isConnected", c.isConnected)
            put("lastConnected", c.lastConnected)
            put("createdAt", c.createdAt)
            put("connectTimeoutSeconds", c.connectTimeoutSeconds)
            put("keepAliveSeconds", c.keepAliveSeconds)
            put("group", c.group)
            put("tags", JSONArray(c.tags))
            put("isFavorite", c.isFavorite)
            put("iconRes", c.iconRes ?: "")
        }
    }

    private fun connectionFromJson(obj: JSONObject): Connection {
        return Connection(
            id = obj.optString("id"),
            name = obj.optString("name"),
            host = obj.optString("host"),
            port = obj.optInt("port", 22),
            username = obj.optString("username"),
            authMethod = runCatching { Connection.AuthMethod.valueOf(obj.optString("authMethod", "PASSWORD")) }
                .getOrDefault(Connection.AuthMethod.PASSWORD),
            password = CredentialCipher.decrypt(obj.optString("password").ifBlank { null }),
            privateKey = CredentialCipher.decrypt(obj.optString("privateKey").ifBlank { null }),
            keyFilePath = obj.optString("keyFilePath").ifBlank { null },
            keyPassphrase = CredentialCipher.decrypt(obj.optString("keyPassphrase").ifBlank { null }),
            isConnected = obj.optBoolean("isConnected", false),
            lastConnected = obj.optLong("lastConnected", 0),
            createdAt = obj.optLong("createdAt", System.currentTimeMillis()),
            connectTimeoutSeconds = obj.optInt("connectTimeoutSeconds", 15).coerceIn(5, 120),
            keepAliveSeconds = obj.optInt("keepAliveSeconds", 30).coerceIn(0, 600),
            group = obj.optString("group", "Default"),
            tags = runCatching {
                val arr = obj.optJSONArray("tags")
                if (arr == null) emptyList() else (0 until arr.length()).map { arr.optString(it) }.filter { it.isNotBlank() }
            }.getOrDefault(emptyList()),
            isFavorite = obj.optBoolean("isFavorite", false),
            iconRes = obj.optString("iconRes").ifBlank { null }
        )
    }

    // ------------------------------------------------------------------ import / export

    /**
     * Exports all connections as a JSON string. Secrets are encrypted at rest
     * (via [CredentialCipher]), so the exported blob is safe to share as long as
     * the recipient's device holds the same Android Keystore-bound key — which
     * it won't, so secrets will be opaque on another device. The user must
     * re-enter credentials on import.
     */
    suspend fun exportConnections(): String = withContext(Dispatchers.IO) {
        mutex.withLock {
            val (connections, _) = readConnections()
            val array = JSONArray()
            connections.forEach { array.put(connectionToJson(it)) }
            array.toString()
        }
    }

    /**
     * Imports connections from a JSON string. Encrypted secrets are preserved
     * as-is (they can only be decrypted by the original device's Keystore), so
     * imported connections will have opaque credentials until the user re-enters
     * them. New IDs are assigned to avoid collisions with existing connections.
     */
    suspend fun importConnections(json: String): Int = withContext(Dispatchers.IO) {
        mutex.withLock {
            val existing = readConnections().first
            val existingIds = existing.map { it.id }.toMutableSet()
            val array = JSONArray(json)
            var imported = 0
            for (i in 0 until array.length()) {
                try {
                    val obj = array.getJSONObject(i)
                    val conn = connectionFromJson(obj)
                    val newId = if (conn.id in existingIds) {
                        UUID.randomUUID().toString()
                    } else {
                        existingIds.add(conn.id)
                        conn.id
                    }
                    val sanitized = conn.copy(
                        id = newId,
                        // Secrets travel encrypted but are bound to the original
                        // device's Keystore, so clear them so the user re-enters.
                        password = null,
                        privateKey = null,
                        keyPassphrase = null,
                        isConnected = false,
                        lastConnected = 0
                    )
                    writeConnections(existing + sanitized)
                    imported++
                } catch (_: Exception) {
                    // Skip unparseable entries; keep what we can.
                }
            }
            imported
        }
    }
}
