package com.portpilot.app.data

/**
 * Supported AI providers. Each maps to a different HTTP API shape handled by
 * [com.portpilot.app.service.AiService].
 */
enum class AiProviderType {
    OPENAI("OpenAI", "api.openai.com"),
    GEMINI("Google Gemini", "generativelanguage.googleapis.com"),
    CLAUDE("Anthropic Claude", "api.anthropic.com"),
    NVIDIA("NVIDIA NIM", "integrate.api.nvidia.com");

    val label: String
    val host: String

    constructor(label: String, host: String) {
        this.label = label
        this.host = host
    }
}

/**
 * Persisted AI assistant configuration. API keys are stored encrypted via
 * [CredentialCipher] by [AiConfigurationRepository] — never plaintext.
 */
data class AiConfiguration(
    val enabled: Boolean = false,
    val provider: AiProviderType = AiProviderType.OPENAI,
    val model: String = "gpt-4o-mini",
    val baseUrl: String = "",
    val apiKey: String = "",
    val readOnlyMode: Boolean = true,
    val temperature: Double = 0.3,
    val maxTokens: Int = 1024,
    val systemPrompt: String = DEFAULT_SYSTEM_PROMPT,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
) {
    companion object {
        val DEFAULT_SYSTEM_PROMPT = """
            You are Port Pilot's AI server assistant. You help users with SSH
            connections, Linux command lines, system logs, Docker, and
            infrastructure troubleshooting.

            Safety rules (never break these):
            1. Never silently execute commands. Always propose a command first,
               explain what it does, and wait for the user to approve it.
            2. Prefer read-only diagnostics (ps, df, free, top, journalctl,
               systemctl status, ls, cat, grep) over destructive commands.
            3. Warn before any destructive command (rm, dd, mkfs, shutdown,
               reboot, systemctl stop/disable, chmod -R, chown -R,
               docker rm/rmi, kubectl delete).
            4. Never ask for or repeat passwords, private keys, SSH keys, or
               API keys.
            5. If you are unsure, say so and suggest safer investigation steps.
            6. Keep answers concise and actionable.
            7. When you propose a shell command, wrap it in a code block and
               prefix it with $ so it can be copied and approved.
            """.trimIndent()
    }
}

/**
 * A single turn in the assistant conversation.
 */
data class AiMessage(
    val role: AiRole,
    val content: String,
    val timestamp: Long = System.currentTimeMillis(),
    val proposedCommand: String? = null,
    val commandApproved: Boolean? = null,
    val commandOutput: String? = null
) {
    enum class AiRole { USER, ASSISTANT, SYSTEM }
}

/**
 * Outcome of asking the assistant to propose or explain a command.
 */
sealed class AiProposal {
    data class Command(
        val command: String,
        val explanation: String,
        val destructive: Boolean
    ) : AiProposal()
    data class Text(val text: String) : AiProposal()
    data class Error(val message: String) : AiProposal()
}

/**
 * What the assistant is allowed to do in the current session.
 */
data class AiSessionPolicy(
    val enabled: Boolean,
    val readOnly: Boolean,
    val requireApproval: Boolean,
    val provider: AiProviderType,
    val model: String
)
