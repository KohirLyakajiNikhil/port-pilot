package com.zeropc.portpilot.ssh

data class ProcInfo(
    val pid: String,
    val name: String,
    val cpu: Float,
    val mem: Float,
)

data class ServerMetrics(
    val hostname: String = "",
    val kernel: String = "",
    val cores: Int = 0,
    val cpuPercent: Float = 0f,
    val perCorePercent: List<Float> = emptyList(),
    val memTotalKb: Long = 0,
    val memUsedKb: Long = 0,
    val memAvailableKb: Long = 0,
    val swapTotalKb: Long = 0,
    val swapUsedKb: Long = 0,
    val diskTotalKb: Long = 0,
    val diskUsedKb: Long = 0,
    val diskMount: String = "/",
    val netRxBytes: Long = 0,
    val netTxBytes: Long = 0,
    val netRxRate: Long = 0,
    val netTxRate: Long = 0,
    val load1: Float = 0f,
    val load5: Float = 0f,
    val load15: Float = 0f,
    val uptimeSec: Long = 0,
    val processes: List<ProcInfo> = emptyList(),
    val sampledAt: Long = 0L,
    val error: String = "",
) {
    val memPercent: Float
        get() = if (memTotalKb > 0) (memUsedKb.toDouble() * 100.0 / memTotalKb).toFloat().coerceIn(0f, 100f) else 0f
    val diskPercent: Float
        get() = if (diskTotalKb > 0) (diskUsedKb.toDouble() * 100.0 / diskTotalKb).toFloat().coerceIn(0f, 100f) else 0f
    val swapPercent: Float
        get() = if (swapTotalKb > 0) (swapUsedKb.toDouble() * 100.0 / swapTotalKb).toFloat().coerceIn(0f, 100f) else 0f
}

private const val METRICS_SCRIPT = """
echo '@@HOST'
hostname 2>/dev/null || cat /proc/sys/kernel/hostname 2>/dev/null
uname -sr 2>/dev/null
nproc 2>/dev/null || grep -c '^processor' /proc/cpuinfo 2>/dev/null
echo '@@STAT'
cat /proc/stat 2>/dev/null
echo '@@MEM'
cat /proc/meminfo 2>/dev/null
echo '@@DISK'
df -Pk / 2>/dev/null | tail -n 1
echo '@@NET'
cat /proc/net/dev 2>/dev/null
echo '@@IFACE'
ip -o route show default 2>/dev/null | sed -n 's/.* dev \([^ ]*\).*/\1/p' | head -n 1
echo '@@LOAD'
cat /proc/loadavg 2>/dev/null
echo '@@UP'
cut -d' ' -f1 /proc/uptime 2>/dev/null
echo '@@PROC'
ps -eo pid,comm,%cpu,%mem --sort=-%cpu 2>/dev/null | head -n 10
"""

/**
 * Reads Linux server metrics over an SSH exec channel. CPU and network rates
 * are computed from deltas between consecutive samples; the first sample
 * shows average CPU since boot and zero network rate.
 */
class MetricsSampler {
    private var prevCpu: List<Long>? = null
    private var prevCores: List<List<Long>>? = null
    private var prevNetRx = 0L
    private var prevNetTx = 0L
    private var prevSampleMs = 0L

    suspend fun collect(handle: SessionHandle): ServerMetrics {
        val now = System.currentTimeMillis()
        val raw = try {
            handle.execCapture(METRICS_SCRIPT, 9000)
        } catch (e: Exception) {
            return ServerMetrics(error = e.message ?: "Could not read server metrics", sampledAt = now)
        }
        if (raw.isBlank() || !raw.contains("@@HOST")) {
            return ServerMetrics(error = "Server did not return metrics (unsupported shell or restricted account)", sampledAt = now)
        }
        return parse(raw, now)
    }

    private fun parse(raw: String, now: Long): ServerMetrics {
        val sections = HashMap<String, MutableList<String>>()
        var current = ""
        for (line in raw.lines()) {
            if (line.startsWith("@@")) {
                current = line.removePrefix("@@").trim()
                sections.getOrPut(current) { mutableListOf() }
            } else if (current.isNotEmpty()) {
                sections[current]?.add(line)
            }
        }

        val hostLines = sections["HOST"].orEmpty().map { it.trim() }.filter { it.isNotEmpty() }
        val hostname = hostLines.getOrNull(0) ?: ""
        val kernel = hostLines.getOrNull(1) ?: ""
        val coresFallback = hostLines.getOrNull(2)?.toIntOrNull() ?: 0

        val statLines = sections["STAT"].orEmpty()
        val aggParts = statLines.firstOrNull { it.startsWith("cpu ") }?.trim()?.split(Regex("\\s+"))?.drop(1)
        val aggNums = aggParts?.mapNotNull { it.toLongOrNull() }
        val aggNow = aggNums?.takeIf { it.size >= 4 }
        val cpuPercent = cpuUsage(aggNow, prevCpu)
        val coreNow = statLines
            .filter { it.startsWith("cpu") && !it.startsWith("cpu ") }
            .mapNotNull { line ->
                line.trim().split(Regex("\\s+")).drop(1).mapNotNull { it.toLongOrNull() }.takeIf { it.size >= 4 }
            }
        val prevCoreList = prevCores
        val perCore = coreNow.mapIndexed { i, cur -> cpuUsage(cur, prevCoreList?.getOrNull(i)) }
        if (aggNow != null) prevCpu = aggNow
        if (coreNow.isNotEmpty()) prevCores = coreNow

        val mem = HashMap<String, Long>()
        for (line in sections["MEM"].orEmpty()) {
            val idx = line.indexOf(':')
            if (idx <= 0) continue
            val key = line.substring(0, idx).trim()
            val kb = line.substring(idx + 1).trim().split(Regex("\\s+")).firstOrNull()?.toLongOrNull() ?: continue
            mem[key] = kb
        }
        val memTotal = mem["MemTotal"] ?: 0L
        val memAvail = mem["MemAvailable"] ?: (
            (mem["MemFree"] ?: 0L) + (mem["Buffers"] ?: 0L) + (mem["Cached"] ?: 0L) +
                (mem["SReclaimable"] ?: 0L) - (mem["Shmem"] ?: 0L)
            ).coerceAtLeast(0L)
        val memUsed = (memTotal - memAvail).coerceAtLeast(0L)
        val swapTotal = mem["SwapTotal"] ?: 0L
        val swapFree = mem["SwapFree"] ?: 0L
        val swapUsed = (swapTotal - swapFree).coerceAtLeast(0L)

        val diskParts = sections["DISK"].orEmpty()
            .firstOrNull { it.isNotBlank() }?.trim()?.split(Regex("\\s+")) ?: emptyList()
        val diskTotal = diskParts.getOrNull(diskParts.size - 5)?.toLongOrNull() ?: 0L
        val diskUsed = diskParts.getOrNull(diskParts.size - 4)?.toLongOrNull() ?: 0L
        val diskMount = diskParts.lastOrNull() ?: "/"

        val iface = sections["IFACE"].orEmpty()
            .firstOrNull { it.isNotBlank() }?.trim()?.substringBefore(" ")?.trim().orEmpty()
        val parsedNet = sections["NET"].orEmpty().filter { it.contains(':') }.mapNotNull { line ->
            val idx = line.indexOf(':')
            if (idx < 0) return@mapNotNull null
            val name = line.substring(0, idx).trim()
            val f = line.substring(idx + 1).trim().split(Regex("\\s+"))
            val rx = f.getOrNull(0)?.toLongOrNull() ?: return@mapNotNull null
            val tx = f.getOrNull(8)?.toLongOrNull() ?: return@mapNotNull null
            Triple(name, rx, tx)
        }
        var rx = 0L
        var tx = 0L
        if (iface.isNotBlank()) {
            parsedNet.firstOrNull { it.first == iface }?.let {
                rx = it.second
                tx = it.third
            }
        }
        if (rx == 0L && tx == 0L) {
            val rows = parsedNet.filter { it.first != "lo" }
            rx = rows.sumOf { it.second }
            tx = rows.sumOf { it.third }
        }
        var rxRate = 0L
        var txRate = 0L
        if (prevSampleMs > 0 && now > prevSampleMs) {
            val dt = (now - prevSampleMs) / 1000.0
            if (rx >= prevNetRx) rxRate = ((rx - prevNetRx) / dt).toLong()
            if (tx >= prevNetTx) txRate = ((tx - prevNetTx) / dt).toLong()
        }
        prevNetRx = rx
        prevNetTx = tx
        prevSampleMs = now

        val loadParts = sections["LOAD"].orEmpty().firstOrNull()?.trim()?.split(Regex("\\s+")) ?: emptyList()
        val load1 = loadParts.getOrNull(0)?.toFloatOrNull() ?: 0f
        val load5 = loadParts.getOrNull(1)?.toFloatOrNull() ?: 0f
        val load15 = loadParts.getOrNull(2)?.toFloatOrNull() ?: 0f
        val uptimeSec = sections["UP"].orEmpty().firstOrNull()?.trim()?.substringBefore(" ")
            ?.toDoubleOrNull()?.toLong() ?: 0L

        val processes = sections["PROC"].orEmpty().drop(1).mapNotNull { line ->
            val parts = line.trim().split(Regex("\\s+"), limit = 4)
            if (parts.size < 4) return@mapNotNull null
            val pid = parts[0].toIntOrNull() ?: return@mapNotNull null
            val name = parts[1]
            val cpu = parts[2].toFloatOrNull() ?: 0f
            val memPct = parts[3].toFloatOrNull() ?: 0f
            ProcInfo(pid = pid.toString(), name = name, cpu = cpu, mem = memPct)
        }.take(8)

        return ServerMetrics(
            hostname = hostname,
            kernel = kernel,
            cores = if (coreNow.isNotEmpty()) coreNow.size else coresFallback,
            cpuPercent = cpuPercent,
            perCorePercent = perCore,
            memTotalKb = memTotal,
            memUsedKb = memUsed,
            memAvailableKb = memAvail,
            swapTotalKb = swapTotal,
            swapUsedKb = swapUsed,
            diskTotalKb = diskTotal,
            diskUsedKb = diskUsed,
            diskMount = diskMount,
            netRxBytes = rx,
            netTxBytes = tx,
            netRxRate = rxRate,
            netTxRate = txRate,
            load1 = load1,
            load5 = load5,
            load15 = load15,
            uptimeSec = uptimeSec,
            processes = processes,
            sampledAt = now,
        )
    }

    private fun cpuUsage(cur: List<Long>?, prev: List<Long>?): Float {
        if (cur == null || cur.size < 4) return 0f
        val totalCur = cur.take(8).sum()
        val idleCur = (cur.getOrNull(3) ?: 0L) + (cur.getOrNull(4) ?: 0L)
        if (prev != null && prev.size == cur.size) {
            val totalPrev = prev.take(8).sum()
            val idlePrev = (prev.getOrNull(3) ?: 0L) + (prev.getOrNull(4) ?: 0L)
            val dt = totalCur - totalPrev
            val di = idleCur - idlePrev
            if (dt > 0) return (100f * (1f - di.toFloat() / dt.toFloat())).coerceIn(0f, 100f)
        }
        if (totalCur > 0) return (100f * (1f - idleCur.toFloat() / totalCur.toFloat())).coerceIn(0f, 100f)
        return 0f
    }
}
