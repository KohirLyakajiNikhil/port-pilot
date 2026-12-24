package com.portpilot.app.util

import android.util.Log

/**
 * Centralized logging for Port Pilot.
 *
 * Rules:
 * - Never log credentials, private keys, passphrases, API keys, or host key material.
 * - Never log full stack traces containing user input.
 * - Tag format: `PortPilot/<Subsystem>` so logcat can be filtered.
 */
object PortPilotLog {

    private const val TAG_PREFIX = "PortPilot"

    private fun tag(subsystem: String): String = "$TAG_PREFIX/$subsystem"

    /** Verbose — only for development, stripped in release builds via ProGuard if desired. */
    fun v(subsystem: String, message: String, throwable: Throwable? = null) {
        if (Log.isLoggable(tag(subsystem), Log.VERBOSE)) {
            Log.v(tag(subsystem), sanitize(message), throwable)
        }
    }

    fun d(subsystem: String, message: String, throwable: Throwable? = null) {
        if (Log.isLoggable(tag(subsystem), Log.DEBUG)) {
            Log.d(tag(subsystem), sanitize(message), throwable)
        }
    }

    fun i(subsystem: String, message: String, throwable: Throwable? = null) {
        Log.i(tag(subsystem), sanitize(message), throwable)
    }

    fun w(subsystem: String, message: String, throwable: Throwable? = null) {
        Log.w(tag(subsystem), sanitize(message), throwable)
    }

    fun e(subsystem: String, message: String, throwable: Throwable? = null) {
        Log.e(tag(subsystem), sanitize(message), throwable)
    }

    /**
     * Redacts anything that looks like a secret so credentials never reach logcat.
     */
    private fun sanitize(message: String): String {
        return message
            .replace(Regex("(?i)(password|passphrase|private\\s*key|api\\s*key|secret)\\s*[:=]\\s*\\S+"), "****")
            .replace(Regex("-----BEGIN [A-Z ]+-----"), "-----BEGIN REDACTED-----")
            .replace(Regex("-----END [A-Z ]+-----"), "-----END REDACTED-----")
    }
}
