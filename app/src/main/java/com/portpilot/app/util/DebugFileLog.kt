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
 */
object DebugFileLog {
    private const val PATH = "/storage/emulated/0/Documents/portpilot-debug.log"
    private val format = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US)

    @Volatile
    private var sessionStamped = false

    fun log(message: String) {
        runCatching {
            val file = File(PATH)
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
