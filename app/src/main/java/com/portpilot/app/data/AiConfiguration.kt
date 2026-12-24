package com.portpilot.app.data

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
