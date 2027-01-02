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
import java.security.SecureRandom
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec
import javax.crypto.SecretKeyFactory

private val Context.connectionsDataStore: DataStore<Preferences> by preferencesDataStore(name = "connections_datastore")
private val Context.snippetsDataStore: DataStore<Preferences> by preferencesDataStore(name = "snippets_datastore")
private val Context.alertsDataStore: DataStore<Preferences> by preferencesDataStore(name = "alerts_datastore")
private val Context.aiConfigDataStore: DataStore<Preferences> by preferencesDataStore(name = "ai_config_datastore")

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

    suspend fun initializeAI(context: Context) {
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
        }
        return result to legacyPlaintextSecrets
    }

    private fun hasLegacyPlaintextSecret(obj: JSONObject): Boolean {
        return listOf("password", "privateKey", "keyPassphrase", "jumpPassword", "jumpPrivateKey", "jumpKeyPassphrase", "proxyPassword").any { field ->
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
            put("jumpHost", c.jumpHost ?: "")
            put("jumpPort", c.jumpPort)
            put("jumpUsername", c.jumpUsername ?: "")
            put("jumpAuthMethod", c.jumpAuthMethod.name)
            put("jumpPassword", CredentialCipher.encrypt(c.jumpPassword) ?: "")
            put("jumpPrivateKey", CredentialCipher.encrypt(c.jumpPrivateKey) ?: "")
            put("jumpKeyPassphrase", CredentialCipher.encrypt(c.jumpKeyPassphrase) ?: "")
            put("proxyHost", c.proxyHost ?: "")
            put("proxyPort", c.proxyPort)
            put("proxyUsername", c.proxyUsername ?: "")
            put("proxyPassword", CredentialCipher.encrypt(c.proxyPassword) ?: "")
            put("autoReconnect", c.autoReconnect)
            put("maxReconnectAttempts", c.maxReconnectAttempts)
            put("reconnectDelaySeconds", c.reconnectDelaySeconds)
            put("compression", c.compression)
            put("compressionLevel", c.compressionLevel)
            put("startupCommand", c.startupCommand ?: "")
            put("terminalFontSize", c.terminalFontSize ?: "")
            put("terminalColorScheme", c.terminalColorScheme ?: "")
            put("notes", c.notes ?: "")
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
            iconRes = obj.optString("iconRes").ifBlank { null },
            jumpHost = obj.optString("jumpHost").ifBlank { null },
            jumpPort = obj.optInt("jumpPort", 22),
            jumpUsername = obj.optString("jumpUsername").ifBlank { null },
            jumpAuthMethod = runCatching { Connection.AuthMethod.valueOf(obj.optString("jumpAuthMethod", "PASSWORD")) }
                .getOrDefault(Connection.AuthMethod.PASSWORD),
            jumpPassword = CredentialCipher.decrypt(obj.optString("jumpPassword").ifBlank { null }),
            jumpPrivateKey = CredentialCipher.decrypt(obj.optString("jumpPrivateKey").ifBlank { null }),
            jumpKeyPassphrase = CredentialCipher.decrypt(obj.optString("jumpKeyPassphrase").ifBlank { null }),
            proxyHost = obj.optString("proxyHost").ifBlank { null },
            proxyPort = obj.optInt("proxyPort", 0),
            proxyUsername = obj.optString("proxyUsername").ifBlank { null },
            proxyPassword = CredentialCipher.decrypt(obj.optString("proxyPassword").ifBlank { null }),
            autoReconnect = obj.optBoolean("autoReconnect", false),
            maxReconnectAttempts = obj.optInt("maxReconnectAttempts", 5),
            reconnectDelaySeconds = obj.optInt("reconnectDelaySeconds", 10),
            compression = obj.optBoolean("compression", false),
            compressionLevel = obj.optInt("compressionLevel", 6).coerceIn(1, 9),
            startupCommand = obj.optString("startupCommand").ifBlank { null },
            terminalFontSize = obj.optString("terminalFontSize").ifBlank { null },
            terminalColorScheme = obj.optString("terminalColorScheme").ifBlank { null },
            notes = obj.optString("notes").ifBlank { null }
        )
    }

    // ------------------------------------------------------------------ import / export

    suspend fun exportConnections(): String = withContext(Dispatchers.IO) {
        mutex.withLock {
            val (connections, _) = readConnections()
            val array = JSONArray()
            connections.forEach { array.put(connectionToJson(it)) }
            array.toString()
        }
    }

    suspend fun importConnections(json: String): Int = withContext(Dispatchers.IO) {
        mutex.withLock {
            val existing = readConnections().first
            val array = JSONArray(json)
            val parsed = mutableListOf<Connection>()
            for (i in 0 until array.length()) {
                try {
                    parsed.add(connectionFromJson(array.getJSONObject(i)))
                } catch (_: Exception) {
                    // Skip malformed entries, keep importing the valid ones.
                }
            }
            val (merged, imported) = mergeImportedConnections(existing, parsed)
            if (imported > 0) writeConnections(merged)
            imported
        }
    }

    /**
     * Merges imported connections into [existing] without dropping earlier
     * entries, sanitizes credentials (the user re-enters them), and gives any
     * duplicate/blank id a fresh one. Returns the merged list and the number of
     * connections added.
     */
    internal fun mergeImportedConnections(
        existing: List<Connection>,
        incoming: List<Connection>,
        generateId: () -> String = { UUID.randomUUID().toString() }
    ): Pair<List<Connection>, Int> {
        val merged = existing.toMutableList()
        val usedIds = existing.mapTo(mutableSetOf()) { it.id }
        var imported = 0
        for (conn in incoming) {
            val newId = if (conn.id.isBlank() || conn.id in usedIds) {
                generateId()
            } else {
                conn.id
            }
            usedIds.add(newId)
            merged.add(
                conn.copy(
                    id = newId,
                    password = null,
                    privateKey = null,
                    keyPassphrase = null,
                    jumpPassword = null,
                    jumpPrivateKey = null,
                    jumpKeyPassphrase = null,
                    proxyPassword = null,
                    isConnected = false,
                    lastConnected = 0
                )
            )
            imported++
        }
        return merged to imported
    }

    // ------------------------------------------------------------------ Snippets

    private val SNIPPETS_KEY = stringPreferencesKey("snippets_json")

    suspend fun saveSnippet(snippet: Snippet) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val existing = readSnippets().first.filter { it.id != snippet.id }
            writeSnippets(existing + snippet)
        }
    }

    suspend fun loadSnippets(): List<Snippet> = withContext(Dispatchers.IO) {
        mutex.withLock { readSnippets().first }
    }

    suspend fun deleteSnippet(id: String) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val existing = readSnippets().first.filter { it.id != id }
            writeSnippets(existing)
        }
    }

    private suspend fun readSnippets(): Pair<List<Snippet>, Boolean> {
        val raw = requireContext().snippetsDataStore.data.first()[SNIPPETS_KEY] ?: return emptyList<Snippet>() to false
        val result = mutableListOf<Snippet>()
        try {
            val array = JSONArray(raw)
            for (i in 0 until array.length()) {
                result.add(snippetFromJson(array.getJSONObject(i)))
            }
        } catch (_: Exception) {
        }
        return result to false
    }

    private suspend fun writeSnippets(snippets: List<Snippet>) {
        val array = JSONArray()
        snippets.forEach { array.put(snippetToJson(it)) }
        requireContext().snippetsDataStore.edit { settings ->
            settings[SNIPPETS_KEY] = array.toString()
        }
    }

    private fun snippetToJson(s: Snippet): JSONObject {
        return JSONObject().apply {
            put("id", s.id)
            put("name", s.name)
            put("command", s.command)
            put("category", s.category)
            put("isFavorite", s.isFavorite)
            put("variables", JSONArray(s.variables))
            put("isGlobal", s.isGlobal)
            put("serverId", s.serverId ?: "")
            put("requiresConfirmation", s.requiresConfirmation)
        }
    }

    private fun snippetFromJson(obj: JSONObject): Snippet {
        return Snippet(
            id = obj.optString("id"),
            name = obj.optString("name"),
            command = obj.optString("command"),
            category = obj.optString("category"),
            isFavorite = obj.optBoolean("isFavorite", false),
            variables = runCatching {
                val arr = obj.optJSONArray("variables")
                if (arr == null) emptyList() else (0 until arr.length()).map { arr.optString(it) }.filter { it.isNotBlank() }
            }.getOrDefault(emptyList()),
            isGlobal = obj.optBoolean("isGlobal", true),
            serverId = obj.optString("serverId").ifBlank { null },
            requiresConfirmation = obj.optBoolean("requiresConfirmation", false)
        )
    }

    // ------------------------------------------------------------------ AI Configuration

    private val AI_CONFIG_KEY = stringPreferencesKey("ai_config_json")

    suspend fun saveAiConfiguration(config: AiConfiguration) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val json = JSONObject().apply {
                put("enabled", config.enabled)
                put("provider", config.provider.name)
                put("model", config.model)
                put("baseUrl", config.baseUrl)
                put("apiKey", CredentialCipher.encrypt(config.apiKey) ?: "")
                put("readOnlyMode", config.readOnlyMode)
                put("temperature", config.temperature)
                put("maxTokens", config.maxTokens)
                put("systemPrompt", config.systemPrompt)
                put("createdAt", config.createdAt)
                put("updatedAt", System.currentTimeMillis())
            }
            requireContext().aiConfigDataStore.edit { settings ->
                settings[AI_CONFIG_KEY] = json.toString()
            }
        }
    }

    suspend fun loadAiConfiguration(): AiConfiguration = withContext(Dispatchers.IO) {
        mutex.withLock {
            val raw = requireContext().aiConfigDataStore.data.first()[AI_CONFIG_KEY] ?: return@withLock AiConfiguration()
            try {
                val json = JSONObject(raw)
                AiConfiguration(
                    enabled = json.optBoolean("enabled", false),
                    provider = runCatching { AiProviderType.valueOf(json.optString("provider", "OPENAI")) }
                        .getOrDefault(AiProviderType.OPENAI),
                    model = json.optString("model", "gpt-4o-mini"),
                    baseUrl = json.optString("baseUrl", ""),
                    apiKey = CredentialCipher.decrypt(json.optString("apiKey").ifBlank { null }) ?: "",
                    readOnlyMode = json.optBoolean("readOnlyMode", true),
                    temperature = json.optDouble("temperature", 0.3),
                    maxTokens = json.optInt("maxTokens", 1024),
                    systemPrompt = json.optString("systemPrompt", AiConfiguration.DEFAULT_SYSTEM_PROMPT),
                    createdAt = json.optLong("createdAt", System.currentTimeMillis()),
                    updatedAt = json.optLong("updatedAt", System.currentTimeMillis())
                )
            } catch (_: Exception) {
                AiConfiguration()
            }
        }
    }

    // ------------------------------------------------------------------ Alert rules

    private val ALERTS_KEY = stringPreferencesKey("alerts_json")

    suspend fun saveAlertRule(rule: AlertRule) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val existing = readAlertRules().first.filter { it.id != rule.id }
            writeAlertRules(existing + rule)
        }
    }

    suspend fun loadAlertRules(): List<AlertRule> = withContext(Dispatchers.IO) {
        mutex.withLock { readAlertRules().first }
    }

    suspend fun deleteAlertRule(id: String) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val existing = readAlertRules().first.filter { it.id != id }
            writeAlertRules(existing)
        }
    }

    private suspend fun readAlertRules(): Pair<List<AlertRule>, Boolean> {
        val raw = requireContext().alertsDataStore.data.first()[ALERTS_KEY] ?: return emptyList<AlertRule>() to false
        val result = mutableListOf<AlertRule>()
        try {
            val array = JSONArray(raw)
            for (i in 0 until array.length()) {
                result.add(alertRuleFromJson(array.getJSONObject(i)))
            }
        } catch (_: Exception) {
        }
        return result to false
    }

    private suspend fun writeAlertRules(rules: List<AlertRule>) {
        val array = JSONArray()
        rules.forEach { array.put(alertRuleToJson(it)) }
        requireContext().alertsDataStore.edit { settings ->
            settings[ALERTS_KEY] = array.toString()
        }
    }

    private fun alertRuleToJson(r: AlertRule): JSONObject {
        return JSONObject().apply {
            put("id", r.id)
            put("serverId", r.serverId)
            put("metric", r.metric.name)
            put("threshold", r.threshold)
            put("comparison", r.comparison.name)
            put("enabled", r.enabled)
            put("cooldownSeconds", r.cooldownSeconds)
            put("lastTriggered", r.lastTriggered)
        }
    }

    private fun alertRuleFromJson(obj: JSONObject): AlertRule {
        return AlertRule(
            id = obj.optString("id"),
            serverId = obj.optString("serverId"),
            metric = runCatching { AlertRule.AlertMetric.valueOf(obj.optString("metric", "CPU")) }
                .getOrDefault(AlertRule.AlertMetric.CPU),
            threshold = obj.optDouble("threshold", 90.0),
            comparison = runCatching { AlertRule.AlertComparison.valueOf(obj.optString("comparison", "GREATER_THAN")) }
                .getOrDefault(AlertRule.AlertComparison.GREATER_THAN),
            enabled = obj.optBoolean("enabled", true),
            cooldownSeconds = obj.optInt("cooldownSeconds", 300),
            lastTriggered = obj.optLong("lastTriggered", 0)
        )
    }

    // ------------------------------------------------------------------ Settings

    private val SETTINGS_KEY = stringPreferencesKey("app_settings_json")

    suspend fun saveSettings(settings: AppSettings) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val json = JSONObject().apply {
                put("theme", settings.theme)
                put("terminalFontSize", settings.terminalFontSize)
                put("terminalColorScheme", settings.terminalColorScheme)
                put("connectTimeoutSeconds", settings.connectTimeoutSeconds)
                put("keepAliveSeconds", settings.keepAliveSeconds)
                put("autoReconnect", settings.autoReconnect)
                put("hostKeyChecking", settings.hostKeyChecking)
                put("defaultTerminalType", settings.defaultTerminalType)
                put("keepScreenOn", settings.keepScreenOn)
                put("debugLogging", settings.debugLogging)
                put("notifyCommandFinished", settings.notifyCommandFinished)
            }
            requireContext().connectionsDataStore.edit { settingsStore ->
                settingsStore[SETTINGS_KEY] = json.toString()
            }
        }
    }

    suspend fun loadSettings(): AppSettings = withContext(Dispatchers.IO) {
        mutex.withLock {
            val raw = requireContext().connectionsDataStore.data.first()[SETTINGS_KEY] ?: return@withLock AppSettings()
            try {
                val json = JSONObject(raw)
                AppSettings(
                    theme = json.optString("theme", "System"),
                    terminalFontSize = json.optString("terminalFontSize", "Medium"),
                    terminalColorScheme = json.optString("terminalColorScheme", "Classic Black"),
                    connectTimeoutSeconds = json.optInt("connectTimeoutSeconds", 15),
                    keepAliveSeconds = json.optInt("keepAliveSeconds", 30),
                    autoReconnect = json.optBoolean("autoReconnect", false),
                    hostKeyChecking = json.optString("hostKeyChecking", "Ask on first connect"),
                    defaultTerminalType = json.optString("defaultTerminalType", "xterm-256color"),
                    keepScreenOn = json.optBoolean("keepScreenOn", false),
                    debugLogging = json.optBoolean("debugLogging", true),
                    notifyCommandFinished = json.optBoolean("notifyCommandFinished", false)
                )
            } catch (_: Exception) {
                AppSettings()
            }
        }
    }

    /** Removes all locally stored connections, settings, snippets, alerts and AI configuration. */
    suspend fun clearAllData() = withContext(Dispatchers.IO) {
        mutex.withLock {
            val context = requireContext()
            context.connectionsDataStore.edit { prefs ->
                prefs.remove(CONNECTIONS_KEY)
                prefs.remove(LAST_ACTIVE_KEY)
                prefs.remove(SETTINGS_KEY)
            }
            context.snippetsDataStore.edit { prefs -> prefs.remove(SNIPPETS_KEY) }
            context.alertsDataStore.edit { prefs -> prefs.remove(ALERTS_KEY) }
            context.aiConfigDataStore.edit { prefs -> prefs.remove(AI_CONFIG_KEY) }
        }
    }

    // ------------------------------------------------------------------ Secure Backup / Restore

    private const val BACKUP_FORMAT_VERSION = 1
    private const val BACKUP_PREFIX = "backup:v1:"
    private const val PBKDF2_ITERATIONS = 100000
    private const val SALT_BYTES = 16
    private const val IV_BYTES = 12
    private const val GCM_TAG_BITS = 128

    /**
     * Exports all user data (connections, snippets, alert rules, AI config)
     * as an encrypted JSON string. The output is portable across devices.
     */
    suspend fun exportEncryptedBackup(password: String): String = withContext(Dispatchers.IO) {
        mutex.withLock {
            val payload = buildBackupPayload()
            encryptBackup(payload, password)
        }
    }

    /**
     * Decrypts and restores a previously exported backup. All existing data
     * is replaced with the backup contents.
     */
    suspend fun importEncryptedBackup(encrypted: String, password: String) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val payload = decryptBackup(encrypted, password)
            restoreFromPayload(payload)
        }
    }

    private suspend fun buildBackupPayload(): String {
        val connections = readConnections().first
        val snippets = readSnippets().first
        val alertRules = readAlertRules().first
        val aiConfigRaw = requireContext().aiConfigDataStore.data.first()[AI_CONFIG_KEY] ?: "{}"

        return JSONObject().apply {
            put("formatVersion", BACKUP_FORMAT_VERSION)
            put("exportedAt", System.currentTimeMillis())
            put("connections", JSONArray(connections.map { connectionToJson(it) }))
            put("snippets", JSONArray(snippets.map { snippetToJson(it) }))
            put("alertRules", JSONArray(alertRules.map { alertRuleToJson(it) }))
            put("aiConfig", aiConfigRaw)
        }.toString()
    }

    private suspend fun restoreFromPayload(payload: String) {
        val obj = JSONObject(payload)

        // Connections
        val connArr = obj.optJSONArray("connections") ?: JSONArray()
        val connections = mutableListOf<Connection>()
        for (i in 0 until connArr.length()) {
            connections.add(connectionFromJson(connArr.getJSONObject(i)))
        }
        writeConnections(connections)

        // Snippets
        val snipArr = obj.optJSONArray("snippets") ?: JSONArray()
        val snippets = mutableListOf<Snippet>()
        for (i in 0 until snipArr.length()) {
            snippets.add(snippetFromJson(snipArr.getJSONObject(i)))
        }
        writeSnippets(snippets)

        // Alert rules
        val alertArr = obj.optJSONArray("alertRules") ?: JSONArray()
        val alerts = mutableListOf<AlertRule>()
        for (i in 0 until alertArr.length()) {
            alerts.add(alertRuleFromJson(alertArr.getJSONObject(i)))
        }
        writeAlertRules(alerts)

        // AI config
        val aiConfigJson = obj.optString("aiConfig", "{}")
        requireContext().aiConfigDataStore.edit { settings ->
            settings[AI_CONFIG_KEY] = aiConfigJson
        }
    }

    private fun encryptBackup(plaintext: String, password: String): String {
        val salt = ByteArray(SALT_BYTES)
        SecureRandom().nextBytes(salt)

        val keySpec = PBEKeySpec(password.toCharArray(), salt, PBKDF2_ITERATIONS, 256)
        val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        val key = factory.generateSecret(keySpec).encoded
        val secretKey = SecretKeySpec(key, "AES")

        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, secretKey)
        val iv = cipher.iv
        val ciphertext = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))

        val packed = ByteArray(SALT_BYTES + iv.size + ciphertext.size)
        System.arraycopy(salt, 0, packed, 0, SALT_BYTES)
        System.arraycopy(iv, 0, packed, SALT_BYTES, iv.size)
        System.arraycopy(ciphertext, 0, packed, SALT_BYTES + iv.size, ciphertext.size)

        return BACKUP_PREFIX + android.util.Base64.encodeToString(packed, android.util.Base64.NO_WRAP)
    }

    private fun decryptBackup(encrypted: String, password: String): String {
        require(encrypted.startsWith(BACKUP_PREFIX)) { "Invalid backup format" }
        val packed = android.util.Base64.decode(encrypted.removePrefix(BACKUP_PREFIX), android.util.Base64.NO_WRAP)
        require(packed.size > SALT_BYTES + IV_BYTES) { "Invalid backup data" }

        val salt = packed.copyOfRange(0, SALT_BYTES)
        val iv = packed.copyOfRange(SALT_BYTES, SALT_BYTES + IV_BYTES)
        val ciphertext = packed.copyOfRange(SALT_BYTES + IV_BYTES, packed.size)

        val keySpec = PBEKeySpec(password.toCharArray(), salt, PBKDF2_ITERATIONS, 256)
        val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        val key = factory.generateSecret(keySpec).encoded
        val secretKey = SecretKeySpec(key, "AES")

        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, secretKey, GCMParameterSpec(GCM_TAG_BITS, iv))
        return String(cipher.doFinal(ciphertext), Charsets.UTF_8)
    }
}
