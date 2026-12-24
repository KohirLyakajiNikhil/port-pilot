package com.portpilot.app.data

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.editTransform
import androidx.datastore.preferences.core.preferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import androidx.datastore.preferences.edit
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.*

object ConnectionRepository {
    private const val DATASTORE_NAME = "connections_datastore"
    private const val KEY_CONNECTIONS = "connections_json"
    private const val KEY_LAST_ACTIVE = "last_active_connection_id"

    private var datastore: androidx.datastore.preferences.core.PreferencesDataStore? = null

    fun initialize(context: Context) {
        if (datastore == null) {
            datastore = context.preferencesDataStore(DATASTORE_NAME)
        }
    }

    val ds: androidx.datastore.preferences.core.PreferencesDataStore
        get() = datastore ?: error("ConnectionRepository not initialized. Call initialize(context) first.")

    private val CONNECTIONS_KEY = stringPreferencesKey(KEY_CONNECTIONS)
    private val LAST_ACTIVE_KEY = stringPreferencesKey(KEY_LAST_ACTIVE)

    suspend fun saveConnections(connections: List<Connection>) {
        val json = connections.map { connectionToJson(it) }.joinToString(",")
        ds.edit { settings ->
            settings[CONNECTIONS_KEY] = json
        }
    }

    suspend fun loadConnections(): List<Connection> {
        val json = ds.data.first()[CONNECTIONS_KEY] ?: return emptyList()
        return json.split(",").filter { it.isNotBlank() }.mapNotNull { connectionFromJson(it) }
    }

    suspend fun saveConnection(connection: Connection) {
        val existing = loadConnections()
        val updated = existing.map { if (it.id == connection.id) connection else it } + connection
        saveConnections(updated.distinctBy { it.id })
    }

    suspend fun deleteConnection(id: String) {
        val existing = loadConnections()
        val updated = existing.filter { it.id != id }
        saveConnections(updated)
    }

    suspend fun getConnection(id: String): Connection? {
        return loadConnections().find { it.id == id }
    }

    suspend fun setConnectionStatus(id: String, isConnected: Boolean, status: String, error: String? = null) {
        val conn = getConnection(id) ?: return
        saveConnection(conn.copy(isConnected = isConnected, lastConnected = if (isConnected) System.currentTimeMillis() else conn.lastConnected))
        setLastActive(id)
    }

    suspend fun setLastActive(id: String) {
        ds.edit { settings ->
            settings[LAST_ACTIVE_KEY] = id
        }
    }

    suspend fun getLastActive(): String? {
        return ds.data.first()[LAST_ACTIVE_KEY]
    }

    private fun connectionToJson(c: Connection): String {
        return """
        |{
        |  "id": "${c.id}",
        |  "name": "${c.name.escapeJson()}",
        |  "host": "${c.host.escapeJson()}",
        |  "port": ${c.port},
        |  "username": "${c.username.escapeJson()}",
        |  "authMethod": "${c.authMethod.name}",
        |  "password": "${c.password?.escapeJson() ?: ""}",
        |  "privateKey": "${c.privateKey?.escapeJson() ?: ""}",
        |  "keyFilePath": "${c.keyFilePath?.escapeJson() ?: ""}",
        |  "keyPassphrase": "${c.keyPassphrase?.escapeJson() ?: ""}",
        |  "isConnected": ${c.isConnected},
        |  "lastConnected": ${c.lastConnected},
        |  "createdAt": ${c.createdAt}
        |}
        """.trimMargin()
    }

    private fun connectionFromJson(json: String): Connection? {
        try {
            return jacksonObjectMapper().readValue(json, Connection::class.java)
        } catch (e: Exception) {
            return null
        }
    }

    private fun String.escapeJson(): String {
        return replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n").replace("\r", "\\r").replace("\t", "\\t")
    }

    // Jackson import helper (minimal reflection-free approach)
    private fun jacksonObjectMapper(): com.fasterxml.jackson.databind.ObjectMapper {
        return com.fasterxml.jackson.databind.ObjectMapper()
    }
}
