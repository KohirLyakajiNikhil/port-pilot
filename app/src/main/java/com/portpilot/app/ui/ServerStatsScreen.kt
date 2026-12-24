package com.portpilot.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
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
import androidx.compose.ui.unit.dp
import com.portpilot.app.AppViewModel
import com.portpilot.app.R
import com.portpilot.app.data.Connection
import java.util.Locale

@Composable
fun ServerStatsScreen(
    connection: Connection?,
    isConnected: Boolean,
    viewModel: AppViewModel,
    modifier: Modifier = Modifier
) {
    val stats by viewModel.serverStats.collectAsState()
    val cpuHistory by viewModel.cpuHistory.collectAsState()
    val currentStats = stats

    if (connection == null || !isConnected) {
        DisconnectedStats(modifier)
        return
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Server Statistics",
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "${connection.username}@${connection.host}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                OutlinedButton(onClick = { viewModel.refreshStats() }) {
                    Icon(
                        painter = painterResource(R.drawable.ic_refresh),
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Refresh")
                }
            }
        }

        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (currentStats != null) {
                    ServerMetricCard(
                        title = "CPU Usage",
                        value = "${currentStats.cpuPercent.toInt()}%",
                        subtitle = "Load: " + currentStats.loadAverage.joinToString(", ") {
                            String.format(Locale.US, "%.2f", it)
                        },
                        color = Color(0xFF6366F1),
                        modifier = Modifier.width(150.dp)
                    )
                    ServerMetricCard(
                        title = "RAM Usage",
                        value = "${currentStats.ramPercent.toInt()}%",
                        subtitle = "${currentStats.ramUsedMB} / ${currentStats.ramTotalMB} MB",
                        color = Color(0xFFEC4899),
                        modifier = Modifier.width(150.dp)
                    )
                    ServerMetricCard(
                        title = "Disk Usage",
                        value = "${currentStats.diskPercent.toInt()}%",
                        subtitle = "${currentStats.diskUsedMB} / ${currentStats.diskTotalMB} MB",
                        color = Color(0xFF10B981),
                        modifier = Modifier.width(150.dp)
                    )
                    ServerMetricCard(
                        title = "Processes",
                        value = currentStats.processCount.toString(),
                        subtitle = "Running processes",
                        color = Color(0xFF818CF8),
                        modifier = Modifier.width(150.dp)
                    )
                } else {
                    repeat(4) {
                        ServerMetricCard(
                            title = "Loading",
                            value = "--",
                            subtitle = "Collecting data...",
                            modifier = Modifier.width(150.dp)
                        )
                    }
                }
            }
        }

        if (currentStats == null) {
            item {
                Box(
                    modifier = Modifier.fillMaxWidth().height(160.dp),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator()
                }
            }
        } else {
            item {
                Text(
                    text = "Resource Usage",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }

            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    ChartCard(modifier = Modifier.weight(1f)) {
                        PieChart(title = "RAM Usage", value = currentStats.ramPercent, color = Color(0xFFEC4899))
                    }
                    ChartCard(modifier = Modifier.weight(1f)) {
                        PieChart(title = "Disk Usage", value = currentStats.diskPercent, color = Color(0xFF10B981))
                    }
                }
            }

            item {
                LineChart(
                    title = "CPU Usage Over Time",
                    dataPoints = cpuHistory.mapIndexed { index, value -> ChartPoint(index, value) },
                    color = Color(0xFF6366F1),
                    modifier = Modifier.fillMaxWidth().height(210.dp)
                )
            }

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
                        InfoRow("Hostname", currentStats.hostname)
                        InfoRow("Kernel", currentStats.kernel)
                        InfoRow("Uptime", formatUptime(currentStats.uptimeSeconds))
                        InfoRow(
                            "Load Average",
                            currentStats.loadAverage.joinToString(", ") {
                                String.format(Locale.US, "%.2f", it)
                            }
                        )
                        InfoRow("Processes", currentStats.processCount.toString())
                    }
                }
            }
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
            text = "Establish an SSH connection first, then return here to monitor CPU, RAM, and disk usage.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
            textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun ChartCard(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Card(
        modifier = modifier,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
    ) {
        Box(
            modifier = Modifier.fillMaxWidth().height(170.dp),
            contentAlignment = Alignment.Center
        ) {
            content()
        }
    }
}

@Composable
private fun PieChart(title: String, value: Double, color: Color) {
    Box(contentAlignment = Alignment.Center) {
        Canvas(modifier = Modifier.size(130.dp)) {
            val strokeWidth = 14.dp.toPx()
            val radius = (size.minDimension - strokeWidth) / 2f
            val center = Offset(size.width / 2f, size.height / 2f)

            drawCircle(
                color = Color(0xFF94A3B8).copy(alpha = 0.18f),
                radius = radius,
                center = center,
                style = Stroke(width = strokeWidth)
            )
            drawArc(
                color = color,
                startAngle = -90f,
                sweepAngle = (value.coerceIn(0.0, 100.0) / 100.0 * 360.0).toFloat(),
                useCenter = false,
                topLeft = Offset(center.x - radius, center.y - radius),
                size = Size(radius * 2f, radius * 2f),
                style = Stroke(width = strokeWidth, cap = StrokeCap.Round)
            )
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = "${value.toInt()}%",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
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
                        text = "Collecting samples...",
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
