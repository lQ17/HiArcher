package com.hiarcher.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.sqrt

private val ChartBg = Color(0xFF0B1120)
private val ChartCard = Color(0xFF1E293B)
private val ChartGrid = Color(0xFF334155)
private val ChartCyan = Color(0xFF38BDF8)
private val ChartRed = Color(0xFFEF4444)
private val ChartGreen = Color(0xFF22C55E)
private val ChartBlue = Color(0xFF60A5FA)
private val ChartAmber = Color(0xFFF59E0B)
private val ChartPurple = Color(0xFFC084FC)
private val ChartMuted = Color(0xFF94A3B8)

data class SampleAnalysis(
    val impactG: FloatArray,
    val gyroMagDps: FloatArray,
    val peakIndex: Int,
    val peakImpactG: Float,
    val peakTimeMs: Int,
    val maxGyroDps: Float,
    val durationSec: Float,
    val measuredRateHz: Float
)

fun analyzeSample(data: RecordedSampleData): SampleAnalysis {
    val frames = data.frames
    val n = frames.size
    if (n == 0) {
        return SampleAnalysis(FloatArray(0), FloatArray(0), 0, 0f, 0, 0f, 0f, 0f)
    }
    val impact = FloatArray(n)
    val gyroMag = FloatArray(n)
    var peakIdx = 0
    var peakG = 0f
    var maxGyro = 0f

    for (i in 0 until n) {
        val f = frames[i]
        val totalG = sqrt(f.axG * f.axG + f.ayG * f.ayG + f.azG * f.azG)
        val imp = abs(totalG - data.baselineG)
        impact[i] = imp
        if (imp > peakG) {
            peakG = imp
            peakIdx = i
        }
        val gMag = sqrt(f.gxDps * f.gxDps + f.gyDps * f.gyDps + f.gzDps * f.gzDps)
        gyroMag[i] = gMag
        if (gMag > maxGyro) {
            maxGyro = gMag
        }
    }

    val spanMs = (frames.last().dtMs - frames.first().dtMs).coerceAtLeast(1)
    val durationSec = spanMs / 1000f
    val rateHz = if (n > 1) (n - 1) * 1000f / spanMs else data.sampleRateHz.toFloat()

    return SampleAnalysis(
        impactG = impact,
        gyroMagDps = gyroMag,
        peakIndex = peakIdx,
        peakImpactG = peakG,
        peakTimeMs = frames[peakIdx].dtMs,
        maxGyroDps = maxGyro,
        durationSec = durationSec,
        measuredRateHz = rateHz
    )
}

/**
 * 紧凑缩略波形预览（用于刚录完弹出的打标弹窗）
 */
@Composable
fun MiniImpactPreviewChart(
    data: RecordedSampleData,
    thresholdG: Float,
    modifier: Modifier = Modifier
) {
    val analysis = remember(data) { analyzeSample(data) }
    val yMax = remember(analysis, thresholdG) {
        max(max(analysis.peakImpactG * 1.15f, thresholdG * 1.25f), 2.0f)
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(ChartBg)
            .padding(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text("合成冲击波形 (G)", color = ChartMuted, fontSize = 11.sp)
            Text(
                text = String.format(
                    Locale.US,
                    "峰值 %.2fG @ %.2fs",
                    analysis.peakImpactG,
                    analysis.peakTimeMs / 1000f
                ),
                color = ChartCyan,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold
            )
        }
        Spacer(modifier = Modifier.height(6.dp))
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(84.dp)
        ) {
            val n = analysis.impactG.size
            if (n < 2) return@Canvas
            val w = size.width
            val h = size.height

            // 阈值虚线
            val thY = h - (thresholdG / yMax).coerceIn(0f, 1f) * h
            drawLine(
                color = ChartAmber.copy(alpha = 0.7f),
                start = Offset(0f, thY),
                end = Offset(w, thY),
                strokeWidth = 2f,
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f), 0f)
            )

            // 折线抽稀避免过多点
            val step = (n / 300).coerceAtLeast(1)
            val path = Path()
            var first = true
            var i = 0
            while (i < n) {
                // 区间内取最大值以防漏掉尖峰
                var v = analysis.impactG[i]
                var peakJ = i
                val endJ = (i + step).coerceAtMost(n)
                for (j in i until endJ) {
                    if (analysis.impactG[j] > v) {
                        v = analysis.impactG[j]
                        peakJ = j
                    }
                }
                val x = (peakJ.toFloat() / (n - 1)) * w
                val y = h - (v / yMax).coerceIn(0f, 1f) * h
                if (first) {
                    path.moveTo(x, y)
                    first = false
                } else {
                    path.lineTo(x, y)
                }
                i += step
            }
            drawPath(path = path, color = ChartCyan, style = Stroke(width = 3f))

            // 主峰标记红点
            val px = (analysis.peakIndex.toFloat() / (n - 1)) * w
            val py = h - (analysis.peakImpactG / yMax).coerceIn(0f, 1f) * h
            drawCircle(color = ChartRed, radius = 6f, center = Offset(px, py))
        }
    }
}

/**
 * 全屏六轴波形曲线与解析数据查看弹窗
 */
@Composable
fun SampleChartFullScreenDialog(
    title: String,
    subtitle: String,
    data: RecordedSampleData,
    thresholdG: Float,
    onDismiss: () -> Unit
) {
    val analysis = remember(data) { analyzeSample(data) }
    var showThreeAxis by remember { mutableStateOf(false) }
    var focusPeakWindow by remember { mutableStateOf(false) }

    // 计算当前显示的时间窗口索引范围
    val range = remember(data, analysis, focusPeakWindow) {
        val frames = data.frames
        if (!focusPeakWindow || frames.isEmpty()) {
            0..(frames.size - 1).coerceAtLeast(0)
        } else {
            val peakT = analysis.peakTimeMs
            val startT = (peakT - 500).coerceAtLeast(0)
            val endT = peakT + 500
            var s = 0
            var e = frames.size - 1
            for (i in frames.indices) {
                if (frames[i].dtMs >= startT) {
                    s = i
                    break
                }
            }
            for (i in frames.indices.reversed()) {
                if (frames[i].dtMs <= endT) {
                    e = i
                    break
                }
            }
            if (e <= s) 0..(frames.size - 1).coerceAtLeast(0) else s..e
        }
    }

    val startSec = if (data.frames.isNotEmpty()) data.frames[range.first].dtMs / 1000f else 0f
    val endSec = if (data.frames.isNotEmpty()) data.frames[range.last].dtMs / 1000f else 0f

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = ChartBg
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(14.dp)
            ) {
                // 顶栏
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = title,
                            color = Color.White,
                            fontSize = 19.sp,
                            fontWeight = FontWeight.Bold
                        )
                        if (subtitle.isNotEmpty()) {
                            Text(text = subtitle, color = ChartMuted, fontSize = 12.sp)
                        }
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "关闭",
                            tint = Color.White
                        )
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    // 核心解析指标卡
                    Card(
                        colors = CardDefaults.cardColors(containerColor = ChartCard),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                StatPill("最大冲击", String.format(Locale.US, "%.2f G", analysis.peakImpactG), ChartCyan)
                                StatPill("主峰时刻", String.format(Locale.US, "%.2f s", analysis.peakTimeMs / 1000f), ChartRed)
                                StatPill("最大角速度", String.format(Locale.US, "%.0f °/s", analysis.maxGyroDps), ChartPurple)
                            }
                            HorizontalDivider(color = ChartGrid.copy(alpha = 0.6f))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "帧数: ${data.frames.size}",
                                    color = ChartMuted,
                                    fontSize = 12.sp
                                )
                                Text(
                                    text = String.format(Locale.US, "实测频率: %.1f Hz", analysis.measuredRateHz),
                                    color = ChartMuted,
                                    fontSize = 12.sp
                                )
                                Text(
                                    text = String.format(Locale.US, "基线: %.3f G", data.baselineG),
                                    color = ChartMuted,
                                    fontSize = 12.sp
                                )
                            }
                        }
                    }

                    // 视图模式切换
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilterChip(
                            selected = !showThreeAxis,
                            onClick = { showThreeAxis = false },
                            label = { Text("合成曲线", fontSize = 12.sp) }
                        )
                        FilterChip(
                            selected = showThreeAxis,
                            onClick = { showThreeAxis = true },
                            label = { Text("三轴分量", fontSize = 12.sp) }
                        )
                        Spacer(modifier = Modifier.weight(1f))
                        FilterChip(
                            selected = focusPeakWindow,
                            onClick = { focusPeakWindow = !focusPeakWindow },
                            label = { Text(if (focusPeakWindow) "已聚焦主峰 ±0.5s" else "聚焦主峰 ±0.5s", fontSize = 12.sp) }
                        )
                    }

                    // 图 1：加速度波形
                    Card(
                        colors = CardDefaults.cardColors(containerColor = ChartCard),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = if (!showThreeAxis) "加速度动态冲击 |a - base| (G)" else "加速度三轴分量 (G)",
                                    color = Color.White,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = String.format(Locale.US, "%.2fs ~ %.2fs", startSec, endSec),
                                    color = ChartMuted,
                                    fontSize = 11.sp
                                )
                            }
                            Spacer(modifier = Modifier.height(6.dp))
                            if (!showThreeAxis) {
                                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    LegendDot("动态冲击", ChartCyan)
                                    LegendDot(String.format(Locale.US, "当前阈值 %.1fG", thresholdG), ChartAmber)
                                    LegendDot("最高峰", ChartRed)
                                }
                                Spacer(modifier = Modifier.height(6.dp))
                                val yMax = ceil(max(max(analysis.peakImpactG * 1.15f, thresholdG * 1.2f), 2.0f)).coerceAtLeast(2f)
                                SingleSeriesChart(
                                    values = analysis.impactG,
                                    range = range,
                                    yMin = 0f,
                                    yMax = yMax,
                                    lineColor = ChartCyan,
                                    thresholdValue = thresholdG,
                                    highlightIndex = analysis.peakIndex,
                                    unit = "G"
                                )
                            } else {
                                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    LegendDot("ax", ChartRed)
                                    LegendDot("ay", ChartGreen)
                                    LegendDot("az", ChartBlue)
                                }
                                Spacer(modifier = Modifier.height(6.dp))
                                val axArr = remember(data) { FloatArray(data.frames.size) { data.frames[it].axG } }
                                val ayArr = remember(data) { FloatArray(data.frames.size) { data.frames[it].ayG } }
                                val azArr = remember(data) { FloatArray(data.frames.size) { data.frames[it].azG } }
                                val absMax = remember(axArr, ayArr, azArr, range) {
                                    var m = 2f
                                    for (i in range) {
                                        m = max(m, max(abs(axArr[i]), max(abs(ayArr[i]), abs(azArr[i]))))
                                    }
                                    ceil(m * 1.15f).coerceAtLeast(2f)
                                }
                                ThreeAxisChart(
                                    xVals = axArr,
                                    yVals = ayArr,
                                    zVals = azArr,
                                    range = range,
                                    yMin = -absMax,
                                    yMax = absMax,
                                    unit = "G"
                                )
                            }
                        }
                    }

                    // 图 2：陀螺仪角速度波形
                    Card(
                        colors = CardDefaults.cardColors(containerColor = ChartCard),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = if (!showThreeAxis) "陀螺仪合成角速度 (°/s)" else "陀螺仪三轴角速度 (°/s)",
                                    color = Color.White,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = String.format(Locale.US, "峰值 %.0f °/s", analysis.maxGyroDps),
                                    color = ChartPurple,
                                    fontSize = 11.sp
                                )
                            }
                            Spacer(modifier = Modifier.height(6.dp))
                            if (!showThreeAxis) {
                                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    LegendDot("合成角速度 |ω|", ChartPurple)
                                    LegendDot("冲击主峰时刻", ChartRed)
                                }
                                Spacer(modifier = Modifier.height(6.dp))
                                val yMax = (ceil(max(analysis.maxGyroDps * 1.15f, 50f) / 50f) * 50f)
                                SingleSeriesChart(
                                    values = analysis.gyroMagDps,
                                    range = range,
                                    yMin = 0f,
                                    yMax = yMax,
                                    lineColor = ChartPurple,
                                    thresholdValue = null,
                                    highlightIndex = analysis.peakIndex,
                                    unit = "°/s"
                                )
                            } else {
                                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    LegendDot("gx", ChartRed)
                                    LegendDot("gy", ChartGreen)
                                    LegendDot("gz", ChartBlue)
                                }
                                Spacer(modifier = Modifier.height(6.dp))
                                val gxArr = remember(data) { FloatArray(data.frames.size) { data.frames[it].gxDps } }
                                val gyArr = remember(data) { FloatArray(data.frames.size) { data.frames[it].gyDps } }
                                val gzArr = remember(data) { FloatArray(data.frames.size) { data.frames[it].gzDps } }
                                val absMax = remember(gxArr, gyArr, gzArr, range) {
                                    var m = 50f
                                    for (i in range) {
                                        m = max(m, max(abs(gxArr[i]), max(abs(gyArr[i]), abs(gzArr[i]))))
                                    }
                                    (ceil(m * 1.15f / 50f) * 50f).coerceAtLeast(50f)
                                }
                                ThreeAxisChart(
                                    xVals = gxArr,
                                    yVals = gyArr,
                                    zVals = gzArr,
                                    range = range,
                                    yMin = -absMax,
                                    yMax = absMax,
                                    unit = "°/s"
                                )
                            }
                        }
                    }

                    // 主峰前后关键帧原始数据表
                    Card(
                        colors = CardDefaults.cardColors(containerColor = ChartCard),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = "主峰前后解析数据（峰值前后 20 帧）",
                                color = Color.White,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "t(ms)   冲击G   ax     ay     az     |ω|(°/s)",
                                color = ChartMuted,
                                fontSize = 11.sp,
                                fontFamily = FontFamily.Monospace
                            )
                            HorizontalDivider(color = ChartGrid.copy(alpha = 0.5f))

                            val startIdx = (analysis.peakIndex - 5).coerceAtLeast(0)
                            val endIdx = (analysis.peakIndex + 15).coerceAtMost(data.frames.size - 1)
                            for (i in startIdx..endIdx) {
                                val f = data.frames[i]
                                val isPeak = (i == analysis.peakIndex)
                                val rowText = String.format(
                                    Locale.US,
                                    "%5d  %5.2f  %6.2f %6.2f %6.2f  %6.0f",
                                    f.dtMs,
                                    analysis.impactG[i],
                                    f.axG,
                                    f.ayG,
                                    f.azG,
                                    analysis.gyroMagDps[i]
                                )
                                Text(
                                    text = if (isPeak) "$rowText  <-- PEAK" else rowText,
                                    color = if (isPeak) ChartAmber else Color.White.copy(alpha = 0.9f),
                                    fontSize = 11.sp,
                                    fontWeight = if (isPeak) FontWeight.Bold else FontWeight.Normal,
                                    fontFamily = FontFamily.Monospace
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StatPill(label: String, value: String, color: Color) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(text = value, color = color, fontSize = 17.sp, fontWeight = FontWeight.Bold)
        Text(text = label, color = ChartMuted, fontSize = 11.sp)
    }
}

@Composable
private fun LegendDot(label: String, color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(color)
        )
        Spacer(modifier = Modifier.width(4.dp))
        Text(text = label, color = ChartMuted, fontSize = 11.sp)
    }
}

@Composable
private fun SingleSeriesChart(
    values: FloatArray,
    range: IntRange,
    yMin: Float,
    yMax: Float,
    lineColor: Color,
    thresholdValue: Float?,
    highlightIndex: Int,
    unit: String
) {
    val span = (yMax - yMin).coerceAtLeast(0.001f)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(160.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(ChartBg)
            .padding(horizontal = 6.dp, vertical = 8.dp)
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val count = range.last - range.first + 1
            if (count < 2 || values.isEmpty()) return@Canvas
            val w = size.width
            val h = size.height

            // 水平网格线 (4 等分)
            for (g in 0..4) {
                val gy = h * g / 4f
                drawLine(
                    color = ChartGrid.copy(alpha = 0.45f),
                    start = Offset(0f, gy),
                    end = Offset(w, gy),
                    strokeWidth = 1f
                )
            }

            // 阈值虚线
            if (thresholdValue != null && thresholdValue in yMin..yMax) {
                val ty = h - ((thresholdValue - yMin) / span) * h
                drawLine(
                    color = ChartAmber.copy(alpha = 0.85f),
                    start = Offset(0f, ty),
                    end = Offset(w, ty),
                    strokeWidth = 2f,
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 8f), 0f)
                )
            }

            // 峰值时刻竖虚线
            if (highlightIndex in range) {
                val hx = ((highlightIndex - range.first).toFloat() / (count - 1)) * w
                drawLine(
                    color = ChartRed.copy(alpha = 0.45f),
                    start = Offset(hx, 0f),
                    end = Offset(hx, h),
                    strokeWidth = 2f,
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 8f), 0f)
                )
            }

            // 曲线绘制（区间取最大值抽稀，保留所有尖峰）
            val step = (count / 400).coerceAtLeast(1)
            val path = Path()
            var first = true
            var idx = range.first
            while (idx <= range.last) {
                val endIdx = (idx + step).coerceAtMost(range.last + 1)
                var maxVal = values[idx]
                var maxPos = idx
                for (j in idx until endIdx) {
                    if (values[j] > maxVal) {
                        maxVal = values[j]
                        maxPos = j
                    }
                }
                val x = ((maxPos - range.first).toFloat() / (count - 1)) * w
                val y = h - ((maxVal - yMin) / span).coerceIn(0f, 1f) * h
                if (first) {
                    path.moveTo(x, y)
                    first = false
                } else {
                    path.lineTo(x, y)
                }
                idx += step
            }
            drawPath(path = path, color = lineColor, style = Stroke(width = 3f))

            // 标出峰值点
            if (highlightIndex in range) {
                val px = ((highlightIndex - range.first).toFloat() / (count - 1)) * w
                val py = h - ((values[highlightIndex] - yMin) / span).coerceIn(0f, 1f) * h
                drawCircle(color = ChartRed, radius = 6.5f, center = Offset(px, py))
            }
        }

        // 纵轴最大/中值/最小标签
        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Text(String.format(Locale.US, "%.0f%s", yMax, unit), color = ChartMuted, fontSize = 10.sp)
            Text(String.format(Locale.US, "%.0f%s", (yMax + yMin) / 2f, unit), color = ChartMuted, fontSize = 10.sp)
            Text(String.format(Locale.US, "%.0f%s", yMin, unit), color = ChartMuted, fontSize = 10.sp)
        }
    }
}

@Composable
private fun ThreeAxisChart(
    xVals: FloatArray,
    yVals: FloatArray,
    zVals: FloatArray,
    range: IntRange,
    yMin: Float,
    yMax: Float,
    unit: String
) {
    val span = (yMax - yMin).coerceAtLeast(0.001f)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(160.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(ChartBg)
            .padding(horizontal = 6.dp, vertical = 8.dp)
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val count = range.last - range.first + 1
            if (count < 2 || xVals.isEmpty()) return@Canvas
            val w = size.width
            val h = size.height

            for (g in 0..4) {
                val gy = h * g / 4f
                drawLine(
                    color = if (g == 2) ChartGrid else ChartGrid.copy(alpha = 0.45f),
                    start = Offset(0f, gy),
                    end = Offset(w, gy),
                    strokeWidth = if (g == 2) 1.5f else 1f
                )
            }

            val step = (count / 360).coerceAtLeast(1)
            val series = listOf(xVals to ChartRed, yVals to ChartGreen, zVals to ChartBlue)
            for ((arr, color) in series) {
                val path = Path()
                var first = true
                var idx = range.first
                while (idx <= range.last) {
                    val x = ((idx - range.first).toFloat() / (count - 1)) * w
                    val y = h - ((arr[idx] - yMin) / span).coerceIn(0f, 1f) * h
                    if (first) {
                        path.moveTo(x, y)
                        first = false
                    } else {
                        path.lineTo(x, y)
                    }
                    idx += step
                }
                drawPath(path = path, color = color.copy(alpha = 0.9f), style = Stroke(width = 2.4f))
            }
        }

        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Text(String.format(Locale.US, "+%.0f%s", yMax, unit), color = ChartMuted, fontSize = 10.sp)
            Text("0$unit", color = ChartMuted, fontSize = 10.sp)
            Text(String.format(Locale.US, "%.0f%s", yMin, unit), color = ChartMuted, fontSize = 10.sp)
        }
    }
}
