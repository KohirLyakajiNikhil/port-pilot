package com.portpilot.app.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject

private val Context.connectionsDataStore: DataStore<Preferences> by preferencesDataStore(name = "connections_datastore")

object ConnectionRepository {

    private lateinit var appContext: Context

    private val CONNECTIONS_KEY = stringPreferencesKey("connections_json")
    private val LAST_ACTIVE_KEY = stringPreferencesKey("last_active_connection_id")

    fun initialize(context: Context) {
        appContext = context.applicationContext
    }

    private fun requireContext(): Context {
        check(::appContext.isInitialized) { "ConnectionRepository not initialized. Call initialize(context) first." }
        return appContext
    }

    suspend fun saveConnections(connections: List<Connection>) {
        val array = JSONArray()
        connections.forEach { array.put(connectionToJson(it)) }
        requireContext().connectionsDataStore.edit { settings ->
            settings[CONNECTIONS_KEY] = array.toString()
        }
    }

    suspend fun loadConnections(): List<Connection> {
        val raw = requireContext().connectionsDataStore.data.map { it[CONNECTIONS_KEY] }.first()
            ?: return emptyList()
        val result = mutableListOf<Connection>()
        try {
            val array = JSONArray(raw)
            for (i in 0 until array.length()) {
                result.add(connectionFromJson(array.getJSONObject(i)))
            }
        } catch (_: Exception) {
        }
        return result
    }

    suspend fun saveConnection(connection: Connection) {
        val existing = loadConnections().filter { it.id != connection.id } + connection
        saveConnections(existing)
    }

    suspend fun deleteConnection(id: String) {
        val existing = loadConnections().filter { it.id != id }
        saveConnections(existing)
    }

    suspend fun getConnection(id: String): Connection? =
        loadConnections().find { it.id == id }

    suspend fun setConnectionStatus(id: String, isConnected: Boolean, status: String, error: String? = null) {
        val conn = getConnection(id) ?: return
        saveConnection(
            conn.copy(
                isConnected = isConnected,
                lastConnected = if (isConnected) System.currentTimeMillis() else conn.lastConnected
            )
        )
        if (isConnected) setLastActive(id)
    }

    suspend fun setLastActive(id: String) {
        requireContext().connectionsDataStore.edit { settings ->
            settings[LAST_ACTIVE_KEY] = id
        }
    }

    suspend fun getLastActive(): String? =
        requireContext().connectionsDataStore.data.map { it[LAST_ACTIVE_KEY] }.first()

    private fun connectionToJson(c: Connection): JSONObject {
        return JSONObject().apply {
            put("id", c.id)
            put("name", c.name)
            put("host", c.host)
            put("port", c.port)
            put("username", c.username)
            put("authMethod", c.authMethod.name)
            put("password", c.password ?: "")
            put("privateKey", c.privateKey ?: "")
            put("keyFilePath", c.keyFilePath ?: "")
            put("keyPassphrase", c.keyPassphrase ?: "")
            put("isConnected", c.isConnected)
            put("lastConnected", c.lastConnected)
            put("createdAt", c.createdAt)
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
            password = obj.optString("password").ifBlank { null },
            privateKey = obj.optString("privateKey").ifBlank { null },
            keyFilePath = obj.optString("keyFilePath").ifBlank { null },
            keyPassphrase = obj.optString("keyPassphrase").ifBlank { null },
            isConnected = obj.optBoolean("isConnected", false),
            lastConnected = obj.optLong("lastConnected", 0),
            createdAt = obj.optLong("createdAt", System.currentTimeMillis())
        )
    }
}
