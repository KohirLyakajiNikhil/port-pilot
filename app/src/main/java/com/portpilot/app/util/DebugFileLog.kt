package com.portpilot.app.util

import com.portpilot.app.BuildConfig

import java.io.File
import java.io.FileWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Appends debug messages to /storage/emulated/0/Documents/portpilot-debug.log
 * so issues can be diagnosed without a PC. Never throws.
 *
 * The log can be toggled from Settings → Data & Storage (default on). The file
 * is capped: once it grows past [MAX_BYTES] the older half is dropped so years
 * of sessions cannot fill the user's storage.
 */
object DebugFileLog {
    private const val PATH = "/storage/emulated/0/Documents/portpilot-debug.log"
    private const val MAX_BYTES = 2L * 1024 * 1024 // 2 MB
    private val format = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US)

    /** Runtime toggle, backed by AppSettings.debugLogging. */
    @Volatile
    var enabled: Boolean = true

    @Volatile
    private var sessionStamped = false

    fun log(message: String) {
        if (!enabled) return
        runCatching {
            val file = File(PATH)
            runCatching {
                if (file.exists() && file.length() > MAX_BYTES) {
                    // Keep the newest half so recent diagnostics survive.
                    val bytes = file.readBytes()
                    val keep = bytes.copyOfRange(bytes.size / 2, bytes.size)
                    file.writeBytes(keep)
                }
            }
            file.parentFile?.mkdirs()
            // Stamp the app version once per process so every log clearly
            // identifies which build produced it.
            if (!sessionStamped) {
                sessionStamped = true
                FileWriter(file, true).use {
                    it.append("=== session start: v${BuildConfig.VERSION_NAME} (build ${BuildConfig.VERSION_CODE}) at ${format.format(Date())} ===\n")
                }
            }
            FileWriter(file, true).use { it.append("[${format.format(Date())}] $message\n") }
        }
    }
}
