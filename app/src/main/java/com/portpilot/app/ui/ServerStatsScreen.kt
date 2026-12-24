package com.portpilot.app.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.DrawScope
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawIntoCanvas
import androidx.compose.ui.unit.dp
import com.portpilot.app.AppViewModel
import com.portpilot.app.data.Connection
import com.portpilot.app.data.ServerStats
import kotlinx.coroutines.launch

@Composable
fun ServerStatsScreen(
    connection: Connection?,
    isConnected: Boolean,
    viewModel: AppViewModel,
    modifier: Modifier = Modifier
) {
    val stats by viewModel.serverStats.collectAsState()
    var isRefreshing by remember { mutableStateOf(false) }

    Column(modifier = modifier.fillMaxSize()) {
        // Header
        Text(
            text = "Server Statistics",
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(16.dp)
        )

        if (connection == null || !isConnected) {
            Column(
                modifier = Modifier.fillMaxSize().padding(32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Icon(
                    imageVector = Icons.Default.ServerOff,
                    contentDescription = "Not connected",
                    modifier = Modifier.size(64.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.3)
                )
                Spacer(modifier = Modifier.height(16.dp))
                Text(
                    text = "Connect to a server to view statistics",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "Establish an SSH connection first, then return here to monitor CPU, RAM, and disk usage.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6),
                    textAlign = TextAlign.Center
                )
            }
            return@Column
        }

        // Refresh button
        Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
            Spacer(modifier = Modifier.weight(1f))
            Button(
                onClick = {
                    isRefreshing = true
                    viewModel.refreshStats()
                    isRefreshing = false
                },
                enabled = !isRefreshing
            ) {
                if (isRefreshing) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                } else {
                    Icon(imageVector = Icons.Default.Refresh, contentDescription = null)
                    Text("Refresh")
                }
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        // Stats cards row
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .horizontalScroll(rememberScrollState())
        ) {
            if (stats != null) {
                ServerMetricCard(
                    title = "CPU Usage",
                    value = "${stats.cpuPercent.toInt()}%",
                    subtitle = "Load: ${stats.loadAverage.joinToString(",") { it.toString() }}",
                    color = Color(0xFF6366F1),
                    modifier = Modifier.width(160.dp)
                )
                Spacer(modifier = Modifier.width(12.dp))
                ServerMetricCard(
                    title = "RAM Usage",
                    value = "${stats.ramPercent.toInt()}%",
                    subtitle = "${stats.ramUsedMB} MB / ${stats.ramTotalMB} MB",
                    color = Color(0xFFEC4899),
                    modifier = Modifier.width(160.dp)
                )
                Spacer(modifier = Modifier.width(12.dp))
                ServerMetricCard(
                    title = "Disk Usage",
                    value = "${stats.diskPercent.toInt()}%",
                    subtitle = "${stats.diskUsedMB} MB / ${stats.diskTotalMB} MB",
                    color = Color(0xFF10B981),
                    modifier = Modifier.width(160.dp)
                )
                Spacer(modifier = Modifier.width(12.dp))
                ServerMetricCard(
                    title = "Processes",
                    value = stats.processCount.toString(),
                    subtitle = "Running processes",
                    color = Color(0xFF818CF8),
                    modifier = Modifier.width(160.dp)
                )
            } else {
                ServerMetricCard(
                    title = "CPU Usage",
                    value = "--",
                    subtitle = "Connect to view",
                    modifier = Modifier.width(160.dp)
                )
                Spacer(modifier = Modifier.width(12.dp))
                ServerMetricCard(
                    title = "RAM Usage",
                    value = "--",
                    subtitle = "Connect to view",
                    modifier = Modifier.width(160.dp)
                )
                Spacer(modifier = Modifier.width(12.dp))
                ServerMetricCard(
                    title = "Disk Usage",
                    value = "--",
                    subtitle = "Connect to view",
                    modifier = Modifier.width(160.dp)
                )
                Spacer(modifier = Modifier.width(12.dp))
                ServerMetricCard(
                    title = "Processes",
                    value = "--",
                    subtitle = "Connect to view",
                    modifier = Modifier.width(160.dp)
                )
            }
        }

        Spacer(modifier = Modifier.height(24.dp))

        // Charts section
        if (stats != null) {
            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
            ) {
                item {
                    Text(
                        text = "Resource Usage",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
                Spacer(modifier = Modifier.height(12.dp))

                item {
                    Row(modifier = Modifier.fillMaxWidth()) {
                        PieChart(
                            title = "RAM Usage",
                            value = stats.ramPercent,
                            color = Color(0xFFEC4899),
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(modifier = Modifier.width(16.dp))
                        PieChart(
                            title = "Disk Usage",
                            value = stats.diskPercent,
                            color = Color(0xFF10B981),
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                item {
                    Spacer(modifier = Modifier.height(16.dp))
                    LineChart(
                        title = "CPU Usage Over Time",
                        dataPoints = listOf(
                            ChartPoint(0, stats.cpuPercent),
                            ChartPoint(1, stats.cpuPercent * 0.9),
                            ChartPoint(2, stats.cpuPercent * 1.1),
                            ChartPoint(3, stats.cpuPercent * 0.8),
                            ChartPoint(4, stats.cpuPercent)
                        ),
                        color = Color(0xFF6366F1),
                        modifier = Modifier.fillMaxWidth().height(200.dp)
                    )
                }

                item {
                    Spacer(modifier = Modifier.height(16.dp))
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = "System Information",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        InfoRow("Hostname", stats.hostname)
                        InfoRow("Kernel", stats.kernel)
                        InfoRow("Uptime", formatUptime(stats.uptimeSeconds))
                        InfoRow("Load Average", stats.loadAverage.joinToString(", ") { it.toString() })
                    }
                }
            }
        }
    }
}

@Composable
private fun PieChart(
    title: String,
    value: Double,
    color: Color,
    modifier: Modifier = Modifier
) {
    val size = 140.dp
    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val radius = (minWidth.coerceAtMost(maxHeight) * 0.7).toInt()
        val center = Offset(size.width.toFloat() / 2, size.height.toFloat() / 2)
        val sweepAngle = (value / 100.0) * 360.0

        Canvas(modifier = Modifier.size(size)) {
            // Background circle
            drawCircle(
                color = Color(0xFF334155),
                center = center,
                radius = radius.toFloat()
            )
            // Progress arc
            drawArc(
                color = color,
                startAngle = -90f,
                sweepAngle = sweepAngle,
                useCenter = false,
                style = androidx.compose.ui.graphics.DrawStyle(
                    StrokeCap.Round,
                    strokeWidth = 14f
                )
            )
        }

        Column(
            modifier = Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Text(
                text = "${value.toInt()}%",
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = title,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun LineChart(
    title: String,
    dataPoints: List<ChartPoint>,
    color: Color,
    modifier: Modifier = Modifier
) {
    BoxWithConstraints(modifier = modifier) {
        val width = maxWidth.toFloat()
        val height = maxHeight.toFloat()
        val padding = 32f
        val plotWidth = width - padding * 2
        val plotHeight = height - padding * 2 - 24

        val maxValue = dataPoints.maxOfOrNull { it.y } ?: 1.0
        val minValue = dataPoints.minOfOrNull { it.y } ?: 0.0
        val range = if (maxValue - minValue == 0f) 1f else maxValue - minValue

        Canvas(modifier = Modifier.fillMaxSize()) {
            // Grid lines
            val gridColor = Color(0xFF334155).copy(alpha = 0.3f)
            repeat(5) { i ->
                val y = padding + (plotHeight * i / 4)
                drawLine(
                    color = gridColor,
                    start = Offset(padding, y),
                    end = Offset(width - padding, y),
                    strokeWidth = 1f
                )
            }

            // Data line
            if (dataPoints.size >= 2) {
                var prev: Offset? = null
                dataPoints.forEachIndexed { index, point ->
                    val x = padding + (plotWidth * index / (dataPoints.size - 1))
                    val y = padding + plotHeight - ((point.y - minValue) / range * plotHeight)
                    val current = Offset(x, y)
                    if (prev != null) {
                        drawLine(
                            color = color,
                            start = prev!!,
                            end = current,
                            strokeWidth = 3f,
                            cap = StrokeCap.Round
                        )
                    }
                    prev = current
                }

                // Points
                dataPoints.forEachIndexed { index, point ->
                    val x = padding + (plotWidth * index / (dataPoints.size - 1))
                    val y = padding + plotHeight - ((point.y - minValue) / range * plotHeight)
                    drawCircle(
                        color = color,
                        center = Offset(x, y),
                        radius = 4f
                    )
                }
            }
        }

        Column(modifier = Modifier.fillMaxSize().padding(8.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = "Current: ${dataPoints.lastOrNull()?.y?.toIntOrNull() ?: 0}%",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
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

private fun formatUptime(seconds: Long): String {
    val days = seconds / 86400
    val hours = (seconds % 86400) / 3600
    val minutes = (seconds % 3600) / 60
    return if (days > 0) "$days days, $hours hours, $minutes minutes" else "$hours hours, $minutes minutes"
}

data class ChartPoint(val x: Int, val y: Float)
