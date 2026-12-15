package me.cloudmain.boxmanager

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import org.json.JSONException
import org.json.JSONObject

private class Sample(val data: JSONObject) {
    val time = try {
        Instant.parse(data.getString("timestamp"))
    } catch (_: java.time.format.DateTimeParseException) {
        throw JSONException("Invalid sample timestamp")
    }
    val cpu = data.optDouble("cpuUsedPct")
    val memory = data.optDouble("memUsed") * 100 / data.optDouble("memTotal")
}

private val clock = DateTimeFormatter.ofPattern("HH:mm:ss").withZone(ZoneId.systemDefault())

private fun percent(value: Double) =
    if (value in 0.0..100.0) String.format(Locale.US, "%.1f%%", value) else "—"

private fun bytes(value: Double): String {
    if (!value.isFinite() || value < 0) return "—"
    val units = listOf("B", "KiB", "MiB", "GiB", "TiB")
    var size = value
    var i = 0
    while (size >= 1024 && i < units.lastIndex) {
        size /= 1024
        i++
    }
    return String.format(Locale.US, if (i == 0) "%.0f %s" else "%.1f %s", size, units[i])
}

private fun JSONObject.capacity(key: String) =
    "${bytes(optDouble(key + "Used"))} / ${bytes(optDouble(key + "Total"))}"

private fun JSONObject.speed(key: String): String {
    val value = bytes(optDouble(key + "BytesPerSec"))
    return if (value == "—") value else "$value/s"
}

@Composable
internal fun MachineDetails(
    initial: Machine,
    api: Api,
    lifecycle: Lifecycle,
    onError: (Exception) -> String,
    onBack: (Machine) -> Unit
) {
    var box by remember(initial) { mutableStateOf(initial) }
    var samples by remember(initial) { mutableStateOf<List<Sample>>(emptyList()) }
    var error by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(true) }
    var refresh by remember { mutableIntStateOf(0) }
    LaunchedEffect(initial, refresh) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            do {
                loading = true
                try {
                    box = withContext(Dispatchers.IO) { api.machine(initial) }
                    samples = withContext(Dispatchers.IO) {
                        val data = api.metrics(box)
                        List(data.length()) { Sample(data.getJSONObject(it)) }
                    }
                    error = ""
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    samples = emptyList()
                    error = onError(e)
                } finally {
                    loading = false
                }
                if (box.state != "running" || error.isNotEmpty()) break
                delay(30_000)
            } while (isActive)
        }
    }

    BackHandler { onBack(box) }
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)
        .statusBarsPadding().navigationBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { onBack(box) }) {
                Icon(painterResource(R.drawable.back), contentDescription = "返回服务器列表")
            }
            Text("服务器详情", Modifier.weight(1f), fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            IconButton(onClick = { refresh++ }, enabled = !loading) {
                if (loading) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                else Icon(painterResource(R.drawable.refresh), contentDescription = "刷新监控")
            }
        }
        HorizontalDivider(thickness = 0.5.dp, color = Palette.Border)
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1f).padding(end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(box.name, Modifier.weight(1f, fill = false), fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
                    if (box.main) {
                        Spacer(Modifier.width(8.dp))
                        Text("主力机", Modifier.background(Palette.Subtle, RoundedCornerShape(4.dp))
                            .padding(horizontal = 6.dp, vertical = 2.dp), fontSize = 11.sp, color = Palette.TextSecondary)
                    }
                }
                Box(Modifier.size(7.dp).background(box.statusColor(), CircleShape))
                Spacer(Modifier.width(6.dp))
                Text(box.label(), fontSize = 13.sp, color = box.statusColor())
            }
            val running = box.state == "running"
            when {
                error.isNotEmpty() -> Text(error, color = MaterialTheme.colorScheme.error)
                samples.isNotEmpty() -> Usage(samples, running)
                loading -> Note("正在读取监控数据…")
                running -> Note("近 5 分钟暂无采样，将在 30 秒后自动刷新。")
                else -> Note("近 5 分钟暂无采样。查看详情不会唤醒服务器。")
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outline)
            Text("服务器配置", fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            DetailRow("规格", "${box.cores} vCPU · ${bytes(box.memory * 1048576.0)} · ${box.disk} GiB")
            if (box.gpu.isNotBlank()) DetailRow("GPU", box.gpu)
            DetailRow("模板", box.template)
            DetailRow("空闲休眠", idleLabel(box.idle))
            Spacer(Modifier.height(8.dp))
        }
    }
}

@Composable
private fun Usage(samples: List<Sample>, running: Boolean) {
    val last = samples.last()
    val data = last.data
    val history = !running || last.time.isBefore(Instant.now().minusSeconds(90))
    val label = if (history) "历史采样" else "最近采样"
    Note("$label ${clock.format(last.time)}" + if (running) "   ·   每 30 秒刷新" else "   ·   服务器未运行")
    Trend("CPU", data.optInt("cpuCount").takeIf { it > 0 }?.let { "$it vCPU" } ?: "—", samples) { it.cpu }
    Trend("内存", data.capacity("mem"), samples) { it.memory }
    if (data.has("gpuUsedPct")) DetailRow("GPU 占用", percent(data.optDouble("gpuUsedPct")))
    if (data.has("gpuMemUsed")) DetailRow("显存", data.capacity("gpuMem"))
    if (running && !data.isNull("diskUsed")) {
        val used = data.optDouble("diskUsed") * 100 / data.optDouble("diskTotal")
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            DetailRow("数据盘", "${data.capacity("disk")}  ·  ${percent(used)}")
            if (used in 0.0..100.0) {
                val color = when {
                    used >= 95 -> Palette.Red
                    used >= 85 -> Palette.Amber
                    else -> Palette.Ink
                }
                Box(Modifier.fillMaxWidth().height(4.dp).background(Palette.Inset, CircleShape)) {
                    Box(Modifier.fillMaxWidth(used.toFloat() / 100).fillMaxHeight().background(color, CircleShape))
                }
            }
        }
    }
    // The newest host sample can precede its network and disk counters.
    val io = samples.lastOrNull {
        it.data.has("netInBytesPerSec") || it.data.has("netOutBytesPerSec") ||
            it.data.has("diskReadBytesPerSec") || it.data.has("diskWriteBytesPerSec")
    }
    if (io != null) {
        HorizontalDivider(color = MaterialTheme.colorScheme.outline)
        Note("吞吐量   ·   ${clock.format(io.time)}")
        DetailRow("网络收 / 发", "${io.data.speed("netIn")}  /  ${io.data.speed("netOut")}")
        DetailRow("磁盘读 / 写", "${io.data.speed("diskRead")}  /  ${io.data.speed("diskWrite")}")
    }
}

@Composable
private fun Trend(title: String, caption: String, samples: List<Sample>, value: (Sample) -> Double) {
    val ink = MaterialTheme.colorScheme.onSurface
    Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(12.dp))
        .padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1.2f)) {
            Text(title, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            Text(percent(value(samples.last())), fontSize = 27.sp, fontWeight = FontWeight.SemiBold)
            Note(caption)
        }
        Column(Modifier.weight(1f), horizontalAlignment = Alignment.End) {
            Canvas(Modifier.fillMaxWidth().height(52.dp).padding(3.dp)) {
                val end = samples.last().time.epochSecond
                for (y in listOf(0f, size.height / 2, size.height)) {
                    drawLine(ink.copy(alpha = 0.07f), Offset(0f, y), Offset(size.width, y), 0.5.dp.toPx())
                }
                var previous: Offset? = null
                var previousTime = 0L
                for (sample in samples) {
                    val pct = value(sample)
                    val time = sample.time.epochSecond
                    if (pct !in 0.0..100.0 || end - time !in 0..300) continue
                    val point = Offset(size.width * (1 - (end - time) / 300f), size.height * (1 - pct.toFloat() / 100))
                    if (previous != null && time - previousTime <= 45) {
                        drawLine(ink, previous, point, 2.dp.toPx(), StrokeCap.Round)
                    }
                    drawCircle(ink, if (time == end) 3.dp.toPx() else 1.25.dp.toPx(), point)
                    previous = point
                    previousTime = time
                }
            }
            Note("近 5 分钟")
        }
    }
}

@Composable
private fun Note(text: String) {
    Text(text, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun DetailRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, Modifier.weight(1f).padding(start = 12.dp), textAlign = TextAlign.End,
            fontSize = 13.sp, fontWeight = FontWeight.Medium)
    }
}
