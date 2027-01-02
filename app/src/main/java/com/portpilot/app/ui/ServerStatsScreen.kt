package com.portpilot.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.portpilot.app.AppViewModel
import com.portpilot.app.R
import com.portpilot.app.data.Connection
import com.portpilot.app.data.ServerStats
import com.portpilot.app.data.ServiceStatus
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val CpuColor = Color(0xFF6366F1)
private val RamColor = Color(0xFFEC4899)
private val DiskColor = Color(0xFF10B981)
private val SwapColor = Color(0xFFF59E0B)
private val NetworkColor = Color(0xFF0EA5E9)
private val ProcessColor = Color(0xFF818CF8)
private val WarningColor = Color(0xFFF59E0B)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ServerStatsScreen(
    viewModel: AppViewModel,
    modifier: Modifier = Modifier
) {
    val connections by viewModel.connections.collectAsState()
    val statsConnectionId by viewModel.statsConnectionId.collectAsState()
    val stats by viewModel.serverStats.collectAsState()
    val cpuHistory by viewModel.cpuHistory.collectAsState()
    val ramHistory by viewModel.ramHistory.collectAsState()
    val diskHistory by viewModel.diskHistory.collectAsState()
    val refreshing by viewModel.statsRefreshing.collectAsState()
    val autoRefresh by viewModel.statsAutoRefresh.collectAsState()

    val connectedServers = connections.filter { viewModel.isConnected(it.id) }
    val activeServer = connectedServers.firstOrNull { it.id == statsConnectionId }
        ?: connectedServers.firstOrNull()

    LaunchedEffect(connectedServers.map { it.id }, statsConnectionId) {
        if (activeServer != null) {
            viewModel.ensureStatsForActiveServer()
        }
    }

    if (activeServer == null) {
        DisconnectedStats(modifier)
        return
    }

    MonitorContent(
        viewModel = viewModel,
        activeServer = activeServer,
        connectedServers = connectedServers,
        stats = stats,
        cpuHistory = cpuHistory,
        ramHistory = ramHistory,
        diskHistory = diskHistory,
        refreshing = refreshing,
        autoRefresh = autoRefresh,
        modifier = modifier
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MonitorContent(
    viewModel: AppViewModel,
    activeServer: Connection,
    connectedServers: List<Connection>,
    stats: ServerStats?,
    cpuHistory: List<Float>,
    ramHistory: List<Float>,
    diskHistory: List<Float>,
    refreshing: Boolean,
    autoRefresh: Boolean,
    modifier: Modifier = Modifier
) {
    var serverMenuExpanded by remember { mutableStateOf(false) }
    var chartMetric by rememberSaveable { mutableStateOf("CPU") }

    val chartValues = when (chartMetric) {
        "RAM" -> ramHistory
        "Disk" -> diskHistory
        else -> cpuHistory
    }
    val chartColor = when (chartMetric) {
        "RAM" -> RamColor
        "Disk" -> DiskColor
        else -> CpuColor
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Header
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Monitor",
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "${activeServer.username}@${activeServer.host}:${activeServer.port}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Box(
                    modifier = Modifier
                        .background(
                            (if (autoRefresh) MaterialTheme.colorScheme.success else MaterialTheme.colorScheme.outline)
                                .copy(alpha = 0.14f),
                            RoundedCornerShape(50)
                        )
                        .padding(horizontal = 10.dp, vertical = 5.dp)
                ) {
                    Text(
                        text = if (autoRefresh) "● Live" else "Paused",
                        style = MaterialTheme.typography.labelMedium,
                        color = if (autoRefresh) MaterialTheme.colorScheme.success else MaterialTheme.colorScheme.onSurfaceVariant,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }

        // Server picker
        item {
            ExposedDropdownMenuBox(
                expanded = serverMenuExpanded,
                onExpandedChange = { serverMenuExpanded = it },
                modifier = Modifier.fillMaxWidth()
            ) {
                OutlinedTextField(
                    value = "${activeServer.name} · ${activeServer.username}@${activeServer.host}",
                    onValueChange = {},
                    readOnly = true,
                    singleLine = true,
                    label = { Text("Server") },
                    leadingIcon = {
                        Icon(
                            painter = painterResource(R.drawable.ic_dns),
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                    },
                    trailingIcon = {
                        ExposedDropdownMenuDefaults.TrailingIcon(expanded = serverMenuExpanded)
                    },
                    colors = ExposedDropdownMenuDefaults.outlinedTextFieldColors(),
                    modifier = Modifier
                        .menuAnchor()
                        .fillMaxWidth()
                )
                ExposedDropdownMenu(
                    expanded = serverMenuExpanded,
                    onDismissRequest = { serverMenuExpanded = false }
                ) {
                    connectedServers.forEach { conn ->
                        DropdownMenuItem(
                            text = {
                                Column {
                                    Text(conn.name)
                                    Text(
                                        text = "${conn.username}@${conn.host}:${conn.port}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            },
                            leadingIcon = {
                                if (conn.id == activeServer.id) {
                                    Icon(
                                        painter = painterResource(R.drawable.ic_check_circle),
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                }
                            },
                            onClick = {
                                serverMenuExpanded = false
                                if (conn.id != activeServer.id) {
                                    viewModel.selectStatsConnection(conn.id)
                                }
                            }
                        )
                    }
                }
            }
        }

        // Refresh controls
        item {
            Column {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = { viewModel.refreshStats() },
                        enabled = !refreshing,
                        modifier = Modifier.weight(1f)
                    ) {
                        if (refreshing) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp
                            )
                        } else {
                            Icon(
                                painter = painterResource(R.drawable.ic_refresh),
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(if (refreshing) "Refreshing…" else "Refresh")
                    }
                    OutlinedButton(
                        onClick = { viewModel.setStatsAutoRefresh(!autoRefresh) },
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_hourglass_empty),
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(if (autoRefresh) "Auto: On" else "Auto: Off")
                    }
                }
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = when {
                        stats != null -> "Last updated ${formatTime(stats.timestamp)} · " +
                            if (autoRefresh) "refreshes every 5 s" else "auto-refresh paused"
                        autoRefresh -> "Collecting first sample…"
                        else -> "Auto-refresh paused · tap Refresh to update"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        if (stats == null) {
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
                ) {
                    Box(
                        modifier = Modifier.fillMaxWidth().height(180.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            CircularProgressIndicator()
                            Spacer(modifier = Modifier.height(12.dp))
                            Text(
                                text = "Reading stats from ${activeServer.name}…",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
            return@LazyColumn
        }

        // Health summary
        item { HealthBanner(stats) }

        // Metric cards
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                MonitorMetricCard(
                    title = "CPU Usage",
                    value = "${stats.cpuPercent.toInt()}%",
                    subtitle = "Load: " + stats.loadAverage.joinToString(", ") {
                        String.format(Locale.US, "%.2f", it)
                    },
                    color = CpuColor,
                    modifier = Modifier.weight(1f).defaultMinSize(minHeight = 116.dp)
                )
                MonitorMetricCard(
                    title = "Memory",
                    value = "${stats.ramPercent.toInt()}%",
                    subtitle = "${stats.ramUsedMB} / ${stats.ramTotalMB} MB used",
                    color = RamColor,
                    modifier = Modifier.weight(1f).defaultMinSize(minHeight = 116.dp)
                )
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                MonitorMetricCard(
                    title = "Disk (/)",
                    value = "${stats.diskPercent.toInt()}%",
                    subtitle = "${formatMb(stats.diskUsedMB)} / ${formatMb(stats.diskTotalMB)} used",
                    color = DiskColor,
                    modifier = Modifier.weight(1f).defaultMinSize(minHeight = 116.dp)
                )
                MonitorMetricCard(
                    title = "Swap",
                    value = if (stats.swapTotalMB > 0) "${stats.swapPercent.toInt()}%" else "Off",
                    subtitle = if (stats.swapTotalMB > 0) {
                        "${stats.swapUsedMB} / ${stats.swapTotalMB} MB used"
                    } else {
                        "No swap configured"
                    },
                    color = SwapColor,
                    modifier = Modifier.weight(1f).defaultMinSize(minHeight = 116.dp)
                )
            }
        }

        item {
            MonitorMetricCard(
                title = "Network",
                value = "↓ ${formatRate(stats.networkRxRateBps)}   ↑ ${formatRate(stats.networkTxRateBps)}",
                subtitle = "Total received ${formatBytes(stats.networkRxBytes)} · sent ${formatBytes(stats.networkTxBytes)}",
                color = NetworkColor,
                modifier = Modifier.fillMaxWidth()
            )
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                MonitorMetricCard(
                    title = "Processes",
                    value = stats.processCount.toString(),
                    subtitle = "Running processes",
                    color = ProcessColor,
                    modifier = Modifier.weight(1f).defaultMinSize(minHeight = 116.dp)
                )
                MonitorMetricCard(
                    title = "Uptime",
                    value = formatUptimeShort(stats.uptimeSeconds),
                    subtitle = formatUptime(stats.uptimeSeconds),
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f).defaultMinSize(minHeight = 116.dp)
                )
            }
        }

        // History chart with metric selector
        item {
            Text(
                text = "Resource History",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf("CPU" to CpuColor, "RAM" to RamColor, "Disk" to DiskColor).forEach { (metric, color) ->
                    FilterChip(
                        selected = chartMetric == metric,
                        onClick = { chartMetric = metric },
                        label = { Text(metric) },
                        leadingIcon = {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .background(color, RoundedCornerShape(50))
                            )
                        }
                    )
                }
            }
        }

        item {
            LineChart(
                title = "$chartMetric Usage Over Time",
                dataPoints = chartValues.mapIndexed { index, value -> ChartPoint(index, value) },
                color = chartColor,
                modifier = Modifier.fillMaxWidth().height(220.dp)
            )
        }

        // Service status
        if (stats.services.isNotEmpty()) {
            item {
                Text(
                    text = "Services (${stats.services.count { it.isRunning }} of ${stats.services.size} running)",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.fillMaxWidth().padding(14.dp)) {
                        stats.services.chunked(2).forEachIndexed { rowIndex, row ->
                            if (rowIndex > 0) Spacer(modifier = Modifier.height(10.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                row.forEach { service ->
                                    ServiceStatusRow(
                                        service = service,
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                                if (row.size == 1) Spacer(modifier = Modifier.weight(1f))
                            }
                        }
                    }
                }
            }
        }

        // System information
        item {
            Text(
                text = "System Information",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
            ) {
                Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
                    InfoRow("Hostname", stats.hostname)
                    InfoRow("Kernel", stats.kernel)
                    InfoRow("Uptime", formatUptime(stats.uptimeSeconds))
                    InfoRow(
                        "Load Average",
                        stats.loadAverage.joinToString(", ") {
                            String.format(Locale.US, "%.2f", it)
                        }
                    )
                    InfoRow("Processes", stats.processCount.toString())
                    if (stats.swapTotalMB > 0) {
                        InfoRow("Swap", "${stats.swapUsedMB} / ${stats.swapTotalMB} MB")
                    }
                }
            }
        }
    }
}

@Composable
private fun HealthBanner(stats: ServerStats) {
    val warnings = buildList {
        if (stats.cpuPercent >= 85.0) add("CPU ${stats.cpuPercent.toInt()}%")
        if (stats.ramPercent >= 90.0) add("RAM ${stats.ramPercent.toInt()}%")
        if (stats.diskPercent >= 90.0) add("Disk ${stats.diskPercent.toInt()}%")
    }
    val warning = warnings.isNotEmpty()
    val accent = if (warning) WarningColor else MaterialTheme.colorScheme.success
    Card(
        colors = CardDefaults.cardColors(containerColor = accent.copy(alpha = 0.10f)),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(10.dp)
                    .background(accent, RoundedCornerShape(50))
            )
            Spacer(modifier = Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (warning) "Attention needed" else "System healthy",
                    style = MaterialTheme.typography.titleSmall,
                    color = accent,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = if (warning) {
                        warnings.joinToString(" · ") + " high"
                    } else {
                        "CPU, memory and disk are within normal ranges"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun MonitorMetricCard(
    title: String,
    value: String,
    subtitle: String,
    color: Color,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .background(color, RoundedCornerShape(50))
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = value,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun ServiceStatusRow(
    service: ServiceStatus,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .background(
                    if (service.isRunning) MaterialTheme.colorScheme.success
                    else MaterialTheme.colorScheme.outline.copy(alpha = 0.5f),
                    RoundedCornerShape(50)
                )
        )
        Spacer(modifier = Modifier.width(8.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = service.name,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = if (service.isRunning) "Running" else "Not running",
                style = MaterialTheme.typography.labelSmall,
                color = if (service.isRunning) MaterialTheme.colorScheme.success
                else MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun DisconnectedStats(modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.fillMaxSize().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            painter = painterResource(R.drawable.ic_dns),
            contentDescription = null,
            modifier = Modifier.size(64.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.3f)
        )
        Spacer(modifier = Modifier.height(16.dp))
        Text(
            text = "Connect to a server to view statistics",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = "Establish an SSH connection first, then return here to monitor CPU, RAM, disk, network and services.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
            textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun LineChart(
    title: String,
    dataPoints: List<ChartPoint>,
    color: Color,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
    ) {
        Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = "Current: ${dataPoints.lastOrNull()?.y?.toInt() ?: 0}%",
                    style = MaterialTheme.typography.labelMedium,
                    color = color,
                    fontWeight = FontWeight.SemiBold
                )
            }
            Spacer(modifier = Modifier.height(8.dp))

            if (dataPoints.size < 2) {
                Box(
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "Collecting samples…",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                Canvas(modifier = Modifier.fillMaxWidth().weight(1f)) {
                    val left = 4f
                    val top = 4f
                    val right = size.width - 4f
                    val bottom = size.height - 4f
                    val plotWidth = (right - left).coerceAtLeast(1f)
                    val plotHeight = (bottom - top).coerceAtLeast(1f)

                    // Fixed 0-100% scale with horizontal grid lines.
                    val gridColor = Color(0xFF94A3B8).copy(alpha = 0.2f)
                    repeat(5) { i ->
                        val y = top + plotHeight * i / 4f
                        drawLine(
                            color = gridColor,
                            start = Offset(left, y),
                            end = Offset(right, y),
                            strokeWidth = 1.dp.toPx()
                        )
                    }

                    fun xAt(index: Int): Float = left + plotWidth * index / (dataPoints.size - 1)
                    fun yAt(value: Float): Float =
                        top + plotHeight * (1f - (value.coerceIn(0f, 100f) / 100f))

                    // Shaded area under the curve.
                    val fillPath = Path().apply {
                        moveTo(xAt(0), bottom)
                        dataPoints.forEachIndexed { index, point -> lineTo(xAt(index), yAt(point.y)) }
                        lineTo(xAt(dataPoints.lastIndex), bottom)
                        close()
                    }
                    drawPath(path = fillPath, color = color.copy(alpha = 0.15f), style = Fill)

                    // Line segments.
                    dataPoints.zipWithNext().forEachIndexed { index, (a, b) ->
                        drawLine(
                            color = color,
                            start = Offset(xAt(index), yAt(a.y)),
                            end = Offset(xAt(index + 1), yAt(b.y)),
                            strokeWidth = 2.5.dp.toPx(),
                            cap = StrokeCap.Round
                        )
                    }

                    // Sample points.
                    dataPoints.forEachIndexed { index, point ->
                        drawCircle(
                            color = color,
                            radius = 3.dp.toPx(),
                            center = Offset(xAt(index), yAt(point.y))
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(0.4f)
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(0.6f)
        )
    }
}

private fun formatTime(timestamp: Long): String =
    SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(timestamp))

private fun formatMb(mb: Long): String = when {
    mb >= 1024 * 1024 -> String.format(Locale.US, "%.1f TB", mb / (1024.0 * 1024.0))
    mb >= 1024 -> String.format(Locale.US, "%.1f GB", mb / 1024.0)
    else -> "$mb MB"
}

private fun formatBytes(bytes: Long): String = when {
    bytes >= 1L shl 40 -> String.format(Locale.US, "%.1f TB", bytes / (1024.0 * 1024.0 * 1024.0 * 1024.0))
    bytes >= 1L shl 30 -> String.format(Locale.US, "%.1f GB", bytes / (1024.0 * 1024.0 * 1024.0))
    bytes >= 1L shl 20 -> String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
    bytes >= 1L shl 10 -> String.format(Locale.US, "%.1f KB", bytes / 1024.0)
    else -> "$bytes B"
}

private fun formatRate(bytesPerSecond: Double): String =
    formatBytes(bytesPerSecond.coerceAtLeast(0.0).toLong()) + "/s"

private fun formatUptimeShort(seconds: Long): String {
    val days = seconds / 86400
    val hours = (seconds % 86400) / 3600
    val minutes = (seconds % 3600) / 60
    return when {
        days > 0 -> "${days}d ${hours}h"
        hours > 0 -> "${hours}h ${minutes}m"
        else -> "${minutes}m"
    }
}

private fun formatUptime(seconds: Long): String {
    val days = seconds / 86400
    val hours = (seconds % 86400) / 3600
    val minutes = (seconds % 3600) / 60
    return if (days > 0) {
        "$days days, $hours hours, $minutes minutes"
    } else {
        "$hours hours, $minutes minutes"
    }
}

data class ChartPoint(val x: Int, val y: Float)
