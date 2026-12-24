package com.zeropc.portpilot.ui

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

fun formatBytes(bytes: Long, decimals: Int = 1): String {
    if (bytes < 0) return "0 B"
    if (bytes < 1024) return "$bytes B"
    val units = arrayOf("KB", "MB", "GB", "TB", "PB")
    var value = bytes.toDouble() / 1024.0
    var idx = 0
    while (value >= 1024.0 && idx < units.size - 1) {
        value /= 1024.0
        idx++
    }
    return String.format(Locale.US, "%.${decimals}f %s", value, units[idx])
}

fun formatRate(bytesPerSec: Long): String = formatBytes(bytesPerSec) + "/s"

fun formatKb(kb: Long): String = formatBytes(kb * 1024L)

fun formatUptime(seconds: Long): String {
    if (seconds <= 0) return "—"
    val days = seconds / 86400
    val hours = (seconds % 86400) / 3600
    val minutes = (seconds % 3600) / 60
    return buildString {
        if (days > 0) append("${days}d ")
        append("${hours}h ")
        append("${minutes}m")
    }.trim()
}

fun formatTimestamp(ms: Long): String {
    if (ms <= 0) return "—"
    return try {
        SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date(ms))
    } catch (e: Exception) {
        "—"
    }
}

fun shortenPath(path: String, max: Int = 34): String {
    if (path.length <= max) return path
    return "…" + path.takeLast(max - 1)
}
