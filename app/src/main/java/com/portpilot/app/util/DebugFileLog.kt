package com.portpilot.app.util

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.util.Log
import com.portpilot.app.BuildConfig

import java.io.File
import java.io.FileWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Appends debug messages to a troubleshooting log so issues can be diagnosed
 * without a PC. Never throws.
 *
 * Write strategy (first that works):
 *  1. Direct file at /storage/emulated/0/Documents/portpilot-debug.log — works
 *     where scoped storage permits app-owned file access.
 *  2. MediaStore: an app-owned file named portpilot-debug.log in the public
 *     Documents collection — always allowed on Android 10+, visible in the
 *     Files app under Documents.
 *  3. App-specific external dir (never shared, last resort).
 *
 * The log can be toggled from Settings → Data & Storage (default on) and is
 * capped: once it grows past [MAX_BYTES] the older half is dropped.
 */
object DebugFileLog {
    private const val TAG = "PortPilot"
    private const val FILE_NAME = "portpilot-debug.log"
    private const val LEGACY_PATH = "/storage/emulated/0/Documents/$FILE_NAME"
    private const val MAX_BYTES = 2L * 1024 * 1024 // 2 MB
    private val format = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US)

    /** Runtime toggle, backed by AppSettings.debugLogging. */
    @Volatile
    var enabled: Boolean = true

    @Volatile
    private var sessionStamped = false

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var mediaStoreUri: Uri? = null

    @Volatile
    private var usingMediaStore = false

    /** Called once from AppViewModel init so MediaStore fallback has a Context. */
    fun initialize(context: Context) {
        appContext = context.applicationContext
    }

    @Synchronized
    fun log(message: String) {
        if (!enabled) return
        Log.d(TAG, message)
        runCatching {
            if (!sessionStamped) {
                sessionStamped = true
                append("=== session start: v${BuildConfig.VERSION_NAME} (build ${BuildConfig.VERSION_CODE}) at ${format.format(Date())} ===\n")
            }
            append("[${format.format(Date())}] $message\n")
        }
    }

    private fun append(text: String) {
        // 1) Legacy direct path.
        val file = File(LEGACY_PATH)
        val legacyOk = runCatching {
            rotateIfNeeded(file)
            file.parentFile?.mkdirs()
            FileWriter(file, true).use { it.append(text) }
            true
        }.getOrDefault(false)
        if (legacyOk) {
            usingMediaStore = false
            return
        }

        // 2) MediaStore (Android 10+).
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val ctx = appContext
            if (ctx != null) {
                val uri = mediaStoreUri ?: findOrCreateMediaStoreFile()
                if (uri != null) {
                    val ok = runCatching {
                        ctx.contentResolver.openOutputStream(uri, "wa")?.use { out ->
                            out.write(text.toByteArray(Charsets.UTF_8))
                        } ?: return
                        true
                    }.getOrDefault(false)
                    if (ok) {
                        usingMediaStore = true
                        mediaStoreUri = uri
                        return
                    }
                }
            }
        }

        // 3) App-specific external dir (last resort).
        val ctx = appContext ?: return
        runCatching {
            val dir = ctx.getExternalFilesDir(null) ?: return
            val fallback = File(dir, FILE_NAME)
            rotateIfNeeded(fallback)
            FileWriter(fallback, true).use { it.append(text) }
        }
    }

    /** Where the log is currently written (best-effort description). */
    fun currentLocation(): String = when {
        usingMediaStore -> "Documents/portpilot-debug.log (MediaStore)"
        File(LEGACY_PATH).exists() -> LEGACY_PATH
        else -> LEGACY_PATH
    }

    private fun rotateIfNeeded(file: File) {
        if (file.exists() && file.length() > MAX_BYTES) {
            // Keep the newest half so recent diagnostics survive.
            val bytes = file.readBytes()
            val keep = bytes.copyOfRange(bytes.size / 2, bytes.size)
            file.writeBytes(keep)
        }
    }

    private fun findOrCreateMediaStoreFile(): Uri? {
        val ctx = appContext ?: return null
        return runCatching {
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, FILE_NAME)
                put(MediaStore.MediaColumns.MIME_TYPE, "text/plain")
                put(MediaStore.MediaColumns.RELATIVE_PATH, "Documents/")
            }
            ctx.contentResolver.insert(
                MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY),
                values
            )
        }.getOrNull()
    }
}
