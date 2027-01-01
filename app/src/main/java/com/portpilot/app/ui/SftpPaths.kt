package com.portpilot.app.ui

/** Joins a remote SFTP directory and a file name without producing `//`. */
internal fun joinRemotePath(directory: String, name: String): String {
    val base = directory.trim().ifBlank { "/" }
    val cleanName = name.trim().trimStart('/')
    return if (base == "/") "/$cleanName" else "${base.trimEnd('/')}/$cleanName"
}

/** Makes a picked document's display name safe to use as a local cache file name. */
internal fun cacheFileNameFor(displayName: String): String {
    val cleaned = displayName.trim()
        .replace('/', '_')
        .replace('\\', '_')
        .replace("\u0000", "")
        .ifBlank { "upload.bin" }
    return "sftp_upload_" + cleaned.take(120)
}
