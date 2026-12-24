package com.portpilot.app.service

import com.portpilot.app.data.AiConfiguration
import com.portpilot.app.data.AiMessage
import com.portpilot.app.data.AiProposal
import com.portpilot.app.data.AiProviderType
import okhttp3.MediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.Response
import okio.BufferedSink
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * A request body that sends UTF-8 JSON without needing to construct a
 * [MediaType] (the Java static `MediaType.parse`/`get` methods have a Kotlin
 * interop issue on this toolchain). The Content-Type header is set manually.
 */
private class JsonRequestBody(private val json: String) : RequestBody() {
    override fun contentType(): MediaType? = null
    override fun writeTo(sink: BufferedSink) {
        sink.writeUtf8(json)
    }
}

/**
 * Abstraction over AI providers. Port Pilot depends on this interface, not on
 * any single provider's SDK or API shape. Adding a provider means implementing
 * this interface — nothing else changes.
 */
interface AiProvider {

    val name: String

    /**
     * Returns a chat completion. The implementation must map the provider's
     * request/response shape into [AiMessage]s and [AiProposal]s.
     *
     * Throws [AiProviderException] on network or API errors. Never throws
     * raw OkHttp/JSON exceptions across the boundary.
     */
    suspend fun chat(
        config: AiConfiguration,
        messages: List<AiMessage>,
        client: OkHttpClient
    ): AiProposal

    /**
     * Validates that the config has enough information to make a call
     * (API key present, model set, base URL if required).
     */
    fun isConfigurable(config: AiConfiguration): Boolean

    /**
     * Fetches the list of available models from the provider API.
     * Returns model IDs, or an empty list if the provider doesn't support listing.
     */
    suspend fun fetchModels(config: AiConfiguration, client: OkHttpClient): List<String>

    /**
     * A non-secret description of what will be sent to the provider, for the
     * UI's "information sent externally" notice.
     */
    fun dataSentNotice(config: AiConfiguration): String
}

class AiProviderException(message: String, cause: Throwable? = null) : Exception(message, cause)

/**
 * Shared JSON helpers so each provider implementation stays small.
 */
internal object AiJson {
    fun messagesArray(messages: List<AiMessage>): JSONArray =
        JSONArray(messages.map { msg ->
            JSONObject().apply {
                put("role", when (msg.role) {
                    AiMessage.AiRole.SYSTEM -> "system"
                    AiMessage.AiRole.ASSISTANT -> "assistant"
                    AiMessage.AiRole.USER -> "user"
                })
                put("content", msg.content)
            }
        })

    fun extractText(response: JSONObject): String? {
        val choices = response.optJSONArray("choices") ?: return null
        val first = choices.optJSONObject(0) ?: return null
        val message = first.optJSONObject("message") ?: return null
        return message.optString("content").takeIf { it.isNotEmpty() }
    }

    fun parseBody(response: Response): JSONObject =
        JSONObject(response.body?.string() ?: "{}")
}

/**
 * OpenAI-compatible chat completions (OpenAI and NVIDIA share this shape).
 */
open class OpenAiCompatibleProvider(
    override val name: String,
    private val chatPath: String = "/v1/chat/completions",
    private val authHeader: String = "Authorization",
    private val authScheme: String = "Bearer",
    private val extractor: (JSONObject) -> String? = AiJson::extractText
) : AiProvider {

    override fun isConfigurable(config: AiConfiguration): Boolean =
        config.apiKey.isNotBlank() && config.model.isNotBlank() && config.baseUrl.isNotBlank()

    override fun dataSentNotice(config: AiConfiguration): String =
        "Messages will be sent to ${config.provider.label} (${config.baseUrl}) using model ${config.model}. " +
            "Do not include passwords, private keys, or API keys in your messages."

    override suspend fun chat(
        config: AiConfiguration,
        messages: List<AiMessage>,
        client: OkHttpClient
    ): AiProposal {
        val url = config.baseUrl.removeSuffix("/") + chatPath
        val body = JSONObject().apply {
            put("model", config.model)
            put("messages", AiJson.messagesArray(messages))
            put("temperature", config.temperature)
            put("max_tokens", config.maxTokens)
        }
        val json = body.toString()
        val request = Request.Builder()
            .url(url)
            .header(authHeader, "$authScheme ${config.apiKey}")
            .header("Content-Type", "application/json; charset=utf-8")
            .post(JsonRequestBody(json))
            .build()

        return try {
            val response = client.newCall(request).execute()
            if (!response.isSuccessful) {
                AiProposal.Error("Provider returned HTTP ${response.code}: ${response.body?.string() ?: ""}")
            } else {
                val responseJson = AiJson.parseBody(response)
                val text = extractor(responseJson) ?: run {
                    val choice = responseJson.optJSONArray("choices")?.optJSONObject(0)
                    choice?.optJSONObject("message")?.optString("content") ?: "No response from assistant."
                }
                AiProposal.Text(text)
            }
        } catch (e: Exception) {
            AiProposal.Error("Assistant request failed: ${e.message ?: e.javaClass.simpleName}")
        }
    }

    override suspend fun fetchModels(config: AiConfiguration, client: OkHttpClient): List<String> {
        val url = config.baseUrl.removeSuffix("/") + chatPath.replace("/chat/completions", "/models")
        val request = Request.Builder()
            .url(url)
            .header(authHeader, "$authScheme ${config.apiKey}")
            .header("Content-Type", "application/json; charset=utf-8")
            .get()
            .build()

        return try {
            val response = client.newCall(request).execute()
            if (!response.isSuccessful) emptyList()
            else {
                val json = AiJson.parseBody(response)
                val data = json.optJSONArray("data") ?: return emptyList()
                val models = mutableListOf<String>()
                for (i in 0 until data.length()) {
                    val id = data.optJSONObject(i)?.optString("id") ?: continue
                    if (id.isNotEmpty()) models.add(id)
                }
                models
            }
        } catch (e: Exception) {
            emptyList()
        }
    }
}

/**
 * OpenAI chat completions.
 */
class OpenAiProvider : OpenAiCompatibleProvider(
    name = "OpenAI",
    authHeader = "Authorization",
    authScheme = "Bearer"
)

/**
 * NVIDIA NIM — OpenAI-compatible chat completions.
 */
class NvidiaProvider : OpenAiCompatibleProvider(
    name = "NVIDIA NIM",
    authHeader = "Authorization",
    authScheme = "Bearer"
)

/**
 * Google Gemini — generateContent shape (different request/response format).
 */
class GeminiProvider : AiProvider {

    override val name = "Google Gemini"

    override fun isConfigurable(config: AiConfiguration): Boolean =
        config.apiKey.isNotBlank() && config.model.isNotBlank() && config.baseUrl.isNotBlank()

    override fun dataSentNotice(config: AiConfiguration): String =
        "Messages will be sent to Google Gemini (${config.baseUrl}) using model ${config.model}. " +
            "Do not include passwords, private keys, or API keys in your messages."

    override suspend fun chat(
        config: AiConfiguration,
        messages: List<AiMessage>,
        client: OkHttpClient
    ): AiProposal {
        val url = config.baseUrl.removeSuffix("/") + "/v1beta/models/${config.model}:generateContent?key=${config.apiKey}"
        val contents = JSONArray(messages.map { msg ->
            JSONObject().apply {
                put("role", if (msg.role == AiMessage.AiRole.ASSISTANT) "model" else "user")
                put("parts", JSONArray(listOf(JSONObject().put("text", msg.content))))
            }
        })
        val body = JSONObject().apply {
            put("contents", contents)
            put("generationConfig", JSONObject().apply {
                put("temperature", config.temperature)
                put("maxOutputTokens", config.maxTokens)
            })
        }
        val json = body.toString()
        val request = Request.Builder()
            .url(url)
            .header("Content-Type", "application/json; charset=utf-8")
            .post(JsonRequestBody(json))
            .build()

        return try {
            val response = client.newCall(request).execute()
            if (!response.isSuccessful) {
                AiProposal.Error("Provider returned HTTP ${response.code}: ${response.body?.string() ?: ""}")
            } else {
                val responseJson = AiJson.parseBody(response)
                val candidates = responseJson.optJSONArray("candidates") ?: run {
                    return AiProposal.Text("No response from assistant.")
                }
                val first = candidates.optJSONObject(0) ?: return AiProposal.Text("No response from assistant.")
                val content = first.optJSONObject("content") ?: return AiProposal.Text("No response from assistant.")
                val parts = content.optJSONArray("parts") ?: return AiProposal.Text("No response from assistant.")
                val text = parts.optJSONObject(0)?.optString("text") ?: "No response from assistant."
                AiProposal.Text(text)
            }
        } catch (e: Exception) {
            AiProposal.Error("Assistant request failed: ${e.message ?: e.javaClass.simpleName}")
        }
    }

    override suspend fun fetchModels(config: AiConfiguration, client: OkHttpClient): List<String> {
        val url = config.baseUrl.removeSuffix("/") + "/v1beta/models?key=${config.apiKey}"
        val request = Request.Builder()
            .url(url)
            .header("Content-Type", "application/json; charset=utf-8")
            .get()
            .build()

        return try {
            val response = client.newCall(request).execute()
            if (!response.isSuccessful) emptyList()
            else {
                val json = AiJson.parseBody(response)
                val models = json.optJSONArray("models") ?: return emptyList()
                val result = mutableListOf<String>()
                for (i in 0 until models.length()) {
                    val name = models.optJSONObject(i)?.optString("name") ?: continue
                    // Strip "models/" prefix
                    val modelId = name.removePrefix("models/")
                    if (modelId.isNotEmpty()) result.add(modelId)
                }
                result
            }
        } catch (e: Exception) {
            emptyList()
        }
    }
}

/**
 * Anthropic Claude — messages API shape (different headers and body).
 */
class ClaudeProvider : AiProvider {

    override val name = "Anthropic Claude"

    override fun isConfigurable(config: AiConfiguration): Boolean =
        config.apiKey.isNotBlank() && config.model.isNotBlank() && config.baseUrl.isNotBlank()

    override fun dataSentNotice(config: AiConfiguration): String =
        "Messages will be sent to Anthropic Claude (${config.baseUrl}) using model ${config.model}. " +
            "Do not include passwords, private keys, or API keys in your messages."

    override suspend fun chat(
        config: AiConfiguration,
        messages: List<AiMessage>,
        client: OkHttpClient
    ): AiProposal {
        val url = config.baseUrl.removeSuffix("/") + "/v1/messages"
        val system = messages.filter { it.role == AiMessage.AiRole.SYSTEM }.joinToString("\n") { it.content }
        val turns = messages.filter { it.role != AiMessage.AiRole.SYSTEM }
        val msgs = JSONArray(turns.map { msg ->
            JSONObject().apply {
                put("role", if (msg.role == AiMessage.AiRole.ASSISTANT) "assistant" else "user")
                put("content", msg.content)
            }
        })
        val body = JSONObject().apply {
            put("model", config.model)
            put("system", system)
            put("messages", msgs)
            put("temperature", config.temperature)
            put("max_tokens", config.maxTokens)
        }
        val json = body.toString()
        val request = Request.Builder()
            .url(url)
            .header("x-api-key", config.apiKey)
            .header("anthropic-version", "2023-06-01")
            .header("Content-Type", "application/json; charset=utf-8")
            .post(JsonRequestBody(json))
            .build()

        return try {
            val response = client.newCall(request).execute()
            if (!response.isSuccessful) {
                AiProposal.Error("Provider returned HTTP ${response.code}: ${response.body?.string() ?: ""}")
            } else {
                val responseJson = AiJson.parseBody(response)
                val content = responseJson.optJSONArray("content") ?: run {
                    return AiProposal.Text("No response from assistant.")
                }
                val first = content.optJSONObject(0) ?: return AiProposal.Text("No response from assistant.")
                val text = first.optString("text") ?: "No response from assistant."
                AiProposal.Text(text)
            }
        } catch (e: Exception) {
            AiProposal.Error("Assistant request failed: ${e.message ?: e.javaClass.simpleName}")
        }
    }

    override suspend fun fetchModels(config: AiConfiguration, client: OkHttpClient): List<String> {
        // Anthropic does not publish a public model list API; return known models.
        return listOf(
            "claude-3-5-sonnet-20241022",
            "claude-3-5-haiku-20241022",
            "claude-3-opus-20240229",
            "claude-3-sonnet-20240229",
            "claude-3-haiku-20240307"
        )
    }
}

/**
 * Factory that returns the right provider implementation for a configured type.
 */
object AiProviderFactory {
    fun forType(type: AiProviderType): AiProvider = when (type) {
        AiProviderType.OPENAI -> OpenAiProvider()
        AiProviderType.GEMINI -> GeminiProvider()
        AiProviderType.CLAUDE -> ClaudeProvider()
        AiProviderType.NVIDIA -> NvidiaProvider()
    }

    fun allProviders(): List<AiProvider> =
        listOf(OpenAiProvider(), GeminiProvider(), ClaudeProvider(), NvidiaProvider())
}

/**
 * Result of testing an AI provider configuration.
 */
sealed class AiTestResult {
    object Testing : AiTestResult()
    data class Success(val models: List<String>) : AiTestResult()
    data class Error(val message: String) : AiTestResult()
}
