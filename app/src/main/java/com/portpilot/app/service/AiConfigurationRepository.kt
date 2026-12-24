package com.portpilot.app.service

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.portpilot.app.data.AiConfiguration
import com.portpilot.app.data.AiProviderType
import com.portpilot.app.data.CredentialCipher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject

private val Context.aiConfigDataStore: DataStore<Preferences> by preferencesDataStore(name = "ai_config_datastore")

/**
 * Persists AI assistant configuration. The API key is encrypted with
 * [CredentialCipher] (Android Keystore AES-256-GCM) before being written to
 * DataStore, so the key never sits in plaintext on disk.
 */
object AiConfigurationRepository {

    private lateinit var appContext: Context
    private val mutex = Mutex()

    private val AI_CONFIG_KEY = stringPreferencesKey("ai_config_json")

    fun initialize(context: Context) {
        appContext = context.applicationContext
    }

    private fun requireContext(): Context {
        check(::appContext.isInitialized) { "AiConfigurationRepository not initialized. Call initialize(context) first." }
        return appContext
    }

    suspend fun loadConfiguration(): AiConfiguration = withContext(Dispatchers.IO) {
        mutex.withLock {
            val raw = requireContext().aiConfigDataStore.data.first()[AI_CONFIG_KEY] ?: return@withLock AiConfiguration()
            try {
                val json = JSONObject(raw)
                AiConfiguration(
                    enabled = json.optBoolean("enabled", false),
                    provider = runCastingProvider(json.optString("provider", "OPENAI")),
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

    suspend fun saveConfiguration(config: AiConfiguration) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val toStore = config.copy(
                apiKey = CredentialCipher.encrypt(config.apiKey) ?: "",
                updatedAt = System.currentTimeMillis()
            )
            val json = JSONObject().apply {
                put("enabled", toStore.enabled)
                put("provider", toStore.provider.name)
                put("model", toStore.model)
                put("baseUrl", toStore.baseUrl)
                put("apiKey", toStore.apiKey)
                put("readOnlyMode", toStore.readOnlyMode)
                put("temperature", toStore.temperature)
                put("maxTokens", toStore.maxTokens)
                put("systemPrompt", toStore.systemPrompt)
                put("createdAt", toStore.createdAt)
                put("updatedAt", toStore.updatedAt)
            }
            requireContext().aiConfigDataStore.edit { settings ->
                settings[AI_CONFIG_KEY] = json.toString()
            }
        }
    }

    private fun runCastingProvider(name: String): AiProviderType =
        runCatching { AiProviderType.valueOf(name) }.getOrDefault(AiProviderType.OPENAI)
}
