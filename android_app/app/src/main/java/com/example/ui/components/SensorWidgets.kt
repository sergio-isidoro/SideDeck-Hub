package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.i18n.LocalStrings
import com.example.model.*
import com.example.ui.theme.LocalDashColors
import com.example.ui.theme.seriesColorAt
import com.example.ui.theme.widgetColorAt
import com.example.util.clampTo
import kotlin.math.atan2
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * VALUE widget (web 1:1 + universal size fitting):
 * - Drop order: subtitle -> header (handled by DashboardCard)
 * - Main value grows with card up to 76 sp (clamp(14, min(h*0.26, w*0.17), 76) * textScale)
 *   and shrinks down to 10 sp via TextMeasurer so the number is never clipped.
 */
@Composable
fun ValueWidgetContent(
    widget: WidgetConfig,
    data: WidgetLiveData,
    widthDp: Dp,
    heightDp: Dp,
    textScale: Float
) {
    val colors = LocalDashColors.current
    val sensorId = widget.sensors.firstOrNull()
    val sensor = sensorId?.let { data.catalogMap[it] }
    val value = sensorId?.let { data.sensorValues[it] }
    val formatted = Formatters.formatSensorValue(value, sensor?.unit.orEmpty())
    val metrics = remember(widthDp, heightDp) { CardLayoutMetrics.compute(widthDp, heightDp) }

    // the web: the sensor's name under a custom title (the title already names the widget), else its group
    val subtitle = if (!widget.title.isNullOrBlank()) {
        sensor?.name ?: sensorId.orEmpty()
    } else {
        sensor?.group?.takeIf { it.isNotBlank() } ?: sensor?.name ?: sensorId.orEmpty()
    }

    BoxWithConstraints(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center
    ) {
        val availW = maxWidth.value.coerceAtLeast(12f)
        val availH = maxHeight.value.coerceAtLeast(12f)
        val subSp = (12.5f * textScale).clampTo(10f, 17f)
        // the web's size: clamp(14, min(h × 0.26, w × 0.17), 76) of the card's content box, drawn at the card's scale
        val targetBaseSp = min(metrics.innerHDp * 0.26f, metrics.innerWDp * 0.17f).clampTo(14f, 76f)
        val targetSp = (targetBaseSp * textScale).clampTo(12f, 92f)
        // the subtitle is the first part to leave when the number and it don't both fit (web: .sub)
        val showSubtitle = subtitle.isNotBlank() && availH >= targetSp * 1.12f + subSp * 1.35f + 2f
        val showUnit = formatted.unit.isNotEmpty() && availW >= 42f

        val valueMaxH = (availH - if (showSubtitle) (subSp * 1.45f + 4f) else 0f).coerceAtLeast(12f)
        val numberMaxW = if (showUnit) (availW * 0.78f).coerceAtLeast(14f) else availW

        val fittedSp = rememberFittedFontSize(
            text = formatted.number,
            targetSp = targetSp,
            minSp = 10f,
            maxWidthDp = numberMaxW.dp,
            maxHeightDp = valueMaxH.dp,
            fontWeight = FontWeight.Bold,
            letterSpacingSp = -1.0f
        )
        val unitSp = (fittedSp * 0.42f).clampTo(8.5f, 34f)

        Column(
            modifier = Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Row(
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.Center
            ) {
                Text(
                    text = formatted.number,
                    style = TextStyle(
                        color = colors.text,
                        fontSize = fittedSp.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Default,
                        letterSpacing = (-1.0).sp,
                        fontFeatureSettings = "tnum"
                    ),
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier.alignByBaseline()
                )
                if (showUnit) {
                    Spacer(Modifier.width(if (availW < 70f) 2.dp else 4.dp))
                    Text(
                        text = formatted.unit,
                        style = TextStyle(
                            color = colors.muted,
                            fontSize = unitSp.sp,
                            fontWeight = FontWeight.SemiBold,
                            fontFamily = FontFamily.Default
                        ),
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.alignByBaseline()
                    )
                }
            }
            if (showSubtitle) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    color = colors.muted,
                    fontSize = subSp.sp,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

/**
 * GAUGE widget (web SVG 1:1):
 * - Drop order: header (handled by DashboardCard when body < 44 dp)
 * - viewBox 120 x 84, arc from (14, 74) to (106, 74), r = 50 (~226.15 deg)
 * - Value never clips; unit hides only if vertical space is too tight.
 */
@Composable
fun GaugeWidgetContent(
    widget: WidgetConfig,
    data: WidgetLiveData,
    accent: Color,
    widthDp: Dp,
    heightDp: Dp,
    textScale: Float
) {
    val colors = LocalDashColors.current
    val density = LocalDensity.current
    val textMeasurer = rememberTextMeasurer()

    val sensorId = widget.sensors.firstOrNull()
    val sensor = sensorId?.let { data.catalogMap[it] }
    val value = sensorId?.let { data.sensorValues[it] }
    val formatted = Formatters.formatSensorValue(value, sensor?.unit.orEmpty())
    val minV = sensor?.min ?: 0.0
    val maxV = Formatters.sensorMax(sensor, widget.customMax)
    val target = if (value != null && value > 0.0 && maxV > minV) {
        ((value - minV) / (maxV - minV)).toFloat().clampTo(0f, 1f)
    } else 0f
    // the arc moves as the web's (stroke-dasharray transition, 0.5 s ease)
    val fraction = webTransition(target, 500)

    val slack = LocalCardSlack.current
    val dy = remember { sqrt(50.0 * 50.0 - 46.0 * 46.0).toFloat() }
    val cxSvg = 60f
    val cySvg = 74f - dy
    val startAngle = remember { Math.toDegrees(atan2(dy.toDouble(), -46.0)).toFloat() }
    val endAngle = remember { Math.toDegrees(atan2(dy.toDouble(), 46.0)).toFloat() }
    val totalSweep = remember { (360f - startAngle) + endAngle }

    Box(
        modifier = Modifier.fillMaxSize().padding(bottom = slack),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            if (size.width <= 4f || size.height <= 4f) return@Canvas
            val s = min(size.width / 120f, size.height / 84f).coerceAtLeast(0.05f)
            val ox = (size.width - 120f * s) / 2f
            val oy = (size.height - 84f * s) / 2f

            val strokePx = (10f * s).coerceAtLeast(2.dp.toPx())
            val radiusPx = (50f * s).coerceAtLeast(strokePx)
            val cx = ox + cxSvg * s
            val cy = oy + cySvg * s
            val arcTopLeft = Offset(cx - radiusPx, cy - radiusPx)
            val arcSize = Size(radiusPx * 2f, radiusPx * 2f)

            drawArc(
                color = colors.text.copy(alpha = 0.08f),
                startAngle = startAngle,
                sweepAngle = totalSweep,
                useCenter = false,
                topLeft = arcTopLeft,
                size = arcSize,
                style = Stroke(width = strokePx, cap = StrokeCap.Round)
            )

            if (fraction > 0.001f) {
                val sweep = totalSweep * fraction

                // the web's drop-shadow (4 px, widget color 55%): a few wider, fainter strokes under the arc
                // (not a blur filter, which flickers as the arc moves)
                val blur = 4.dp.toPx()
                listOf(1f to 0.10f, 0.6f to 0.13f, 0.3f to 0.16f).forEach { (k, a) ->
                    drawArc(
                        color = accent.copy(alpha = a),
                        startAngle = startAngle,
                        sweepAngle = sweep,
                        useCenter = false,
                        topLeft = arcTopLeft,
                        size = arcSize,
                        style = Stroke(width = strokePx + 2f * blur * k, cap = StrokeCap.Round)
                    )
                }

                drawArc(
                    brush = Brush.linearGradient(
                        colors = listOf(accent.copy(alpha = 0.55f), accent),
                        start = Offset(ox + 14f * s, oy),
                        end = Offset(ox + 106f * s, oy)
                    ),
                    startAngle = startAngle,
                    sweepAngle = sweep,
                    useCenter = false,
                    topLeft = arcTopLeft,
                    size = arcSize,
                    style = Stroke(width = strokePx, cap = StrokeCap.Round)
                )
            }

            // Fit value text cleanly inside inner arc cavity without clipping
            val minValPx = 9.sp.toPx()
            val rawValPx = max(minValPx, 22f * s * textScale)
            val maxTextW = (radiusPx * 1.48f).coerceAtLeast(size.width * 0.45f)
            val initialLayout = textMeasurer.measure(
                text = formatted.number,
                style = TextStyle(
                    color = colors.text,
                    fontSize = with(density) { rawValPx.toSp() },
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Default,
                    letterSpacing = (-0.6).sp,
                    fontFeatureSettings = "tnum"
                ),
                maxLines = 1,
                softWrap = false
            )
            val fitScale = if (initialLayout.size.width > maxTextW && initialLayout.size.width > 0) {
                (maxTextW / initialLayout.size.width).clampTo(0.45f, 1f)
            } else 1f
            val valLayout = if (fitScale < 0.99f) {
                textMeasurer.measure(
                    text = formatted.number,
                    style = TextStyle(
                        color = colors.text,
                        fontSize = with(density) { (rawValPx * fitScale).coerceAtLeast(8.sp.toPx()).toSp() },
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Default,
                        letterSpacing = (-0.4).sp,
                        fontFeatureSettings = "tnum"
                    ),
                    maxLines = 1,
                    softWrap = false
                )
            } else initialLayout

            val valTop = ((oy + 58f * s) - valLayout.firstBaseline)
                .clampTo(0f, (size.height - valLayout.size.height).coerceAtLeast(0f))
            val valLeft = ((ox + 60f * s) - valLayout.size.width / 2f)
                .clampTo(0f, (size.width - valLayout.size.width).coerceAtLeast(0f))
            drawText(valLayout, topLeft = Offset(valLeft, valTop))

            if (formatted.unit.isNotEmpty() && size.height >= 34.dp.toPx()) {
                val unitPx = max(7.5.sp.toPx(), 11f * s * textScale)
                val unitLayout = textMeasurer.measure(
                    text = formatted.unit,
                    style = TextStyle(
                        color = colors.muted,
                        fontSize = with(density) { unitPx.toSp() },
                        fontWeight = FontWeight.SemiBold,
                        fontFamily = FontFamily.Default
                    ),
                    maxLines = 1,
                    softWrap = false
                )
                val unitTop = (oy + 76f * s) - unitLayout.firstBaseline
                val unitLeft = ((ox + 60f * s) - unitLayout.size.width / 2f)
                    .clampTo(0f, (size.width - unitLayout.size.width).coerceAtLeast(0f))
                if (unitTop >= valTop + valLayout.size.height * 0.72f &&
                    unitTop + unitLayout.size.height <= size.height + 1f
                ) {
                    drawText(unitLayout, topLeft = Offset(unitLeft, unitTop))
                }
            }
        }
    }
}

/**
 * BAR widget (web 1:1):
 * - Drop order: header (handled by DashboardCard)
 * - Bars inside lists are 6 dp (9 dp for single bar); dropped on ultra-short rows so value fits whole
 */
@Composable
fun BarWidgetContent(
    widget: WidgetConfig,
    data: WidgetLiveData,
    accent: Color,
    heightDp: Dp,
    textScale: Float
) {
    // the web (widgets.js BAR): per sensor a small line (name, value) over a 6 dp bar, whole lines only
    val colors = LocalDashColors.current
    val sensorIds = widget.sensors.take(4)
    if (sensorIds.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text("—", color = colors.muted) }
        return
    }
    val compact = heightDp <= 170.dp
    val smallSp = WebText.small(textScale)
    WholeLines(
        modifier = Modifier.fillMaxSize(),
        gap = if (compact) 3.dp else 6.dp,
        spread = if (compact) Spread.EVENLY else Spread.AROUND
    ) {
        sensorIds.forEach { id ->
            val sensor = data.catalogMap[id]
            val value = data.sensorValues[id]
            val maxV = Formatters.sensorMax(sensor, widget.customMax)
            val minV = sensor?.min ?: 0.0
            val frac = if (value != null && maxV > minV) ((value - minV) / (maxV - minV)).toFloat() else 0f
            Column {
                // the line box is the list line's (15 sp × 1.35, 13.5 sp × 1.25 in a low card), its text small
                val lineH = if (compact) 13.5f * 1.25f else 15f * 1.35f
                Row(verticalAlignment = Alignment.CenterVertically) {
                    WebLineText(sensor?.name ?: id, smallSp, colors.text, Modifier.weight(1f), lineHeight = lineH / 12.5f)
                    Spacer(Modifier.width(8.dp))
                    WebLineText(Formatters.formatSensorValue(value, sensor?.unit.orEmpty()).full, smallSp, colors.text,
                        lineHeight = lineH / 12.5f, numeric = true)
                }
                GradientProgressBar(fraction = frac, accentColor = widget.sensorColors[id]?.let(::widgetColorAt) ?: accent, height = 6.dp)
            }
        }
    }
}

// the web's label: seconds under 10 min, then minutes, then hours
private fun formatChartWindow(sec: Int): String = when {
    sec < 600 -> "${sec}s"
    sec < 3600 -> "${sec / 60} min"
    else -> "${sec / 3600} h"
}

/**
 * CHART widget (web 1:1):
 * - Drop order: legend -> header (chart needs >= 36 dp)
 * - Dashed grid lines at 25%, 50%, 75%; 2 dp lines with round joins; first series vertical fill 33% -> 0
 * - Window label hides when canvas is too small so it never collides with curves.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ChartWidgetContent(
    widget: WidgetConfig,
    data: WidgetLiveData,
    accent: Color,
    widthDp: Dp,
    heightDp: Dp,
    textScale: Float
) {
    // the web (widgets.js CHART, drawChart): dashed lines at 25 / 50 / 75 %, one scale for every series (0–100 when
    // all are %, else the highest × 1.15), each series as it was sampled (one point per pixel, keeping the peaks, only
    // in a long window), 2 dp lines, a light fill under the first; the window ("60s") in the corner. The legend under
    // it: dot, name, value; whole items, wrapping, at most a third of the card's height; each value keeps the room of
    // the widest it has been (the highest value), so the items never jump from line to line. A low card (one row high)
    // keeps one line of legend, 3 dp under the chart, while the chart keeps 36 dp (26 in a very low card).
    val colors = LocalDashColors.current
    val sensorIds = widget.sensors.take(6)
    val windowSec = widget.windowSec.clampTo(30, 7200)
    val windowMs = windowSec * 1000L
    val windowLabel = remember(windowSec) { formatChartWindow(windowSec) }
    val slack = LocalCardSlack.current
    val nowMs = remember(data.sensorValues) { System.currentTimeMillis() }
    val lineColors = sensorIds.mapIndexed { i, id -> widget.sensorColors[id]?.let(::widgetColorAt) ?: if (i == 0) accent else seriesColorAt(widget.color, i) }
    val legendSp = 12f * textScale
    val legendLine = legendSp * 1.35f

    BoxWithConstraints(modifier = Modifier.fillMaxSize().padding(bottom = slack)) {
        val availW = maxWidth.value.coerceAtLeast(12f)
        val availH = maxHeight.value.coerceAtLeast(12f)
        val compact = heightDp <= 170.dp
        val xs = CardLayoutMetrics.compute(widthDp, heightDp).innerHDp <= 88f
        // the legend: a third of the card's content height at most (web: max-height ch × .34), only whole lines; one
        val legendMaxH = (availH + slack.value) * 0.34f
        val legendLines = if (compact) 1 else ((legendMaxH + 4f) / (legendLine + 4f)).toInt()
        val legendGap = if (compact) 3f else 6f
        val showLegend = sensorIds.isNotEmpty() && legendLines >= 1 && availH - legendGap - legendLine >= (if (xs) 26f else 36f)
        val names = sensorIds.map { id -> data.catalogMap[id]?.name ?: id }
        val labels = sensorIds.mapIndexed { i, id ->
            val s = data.catalogMap[id]
            // the same name twice (Download of two network cards): with its group
            if (names.count { it == names[i] } > 1 && s != null && s.group.isNotBlank()) "${s.group} · ${names[i]}" else names[i]
        }

        Column(modifier = Modifier.fillMaxSize()) {
            Box(modifier = Modifier.fillMaxWidth().weight(1f)) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val w = size.width
                    val h = size.height
                    if (w <= 4f || h <= 4f) return@Canvas
                    val dash = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 4.dp.toPx()), 0f)
                    for (f in listOf(0.25f, 0.5f, 0.75f)) {
                        val y = (h * f).roundToInt() + 0.5f
                        drawLine(colors.line, Offset(0f, y), Offset(w, y), strokeWidth = 1.dp.toPx(), pathEffect = dash)
                    }
                    val t0 = nowMs - windowMs
                    val series = sensorIds.map { id -> data.histories[id].orEmpty().filter { it.timeMs >= t0 - 2000L } }
                    var top = 0.0
                    var bottom = 0.0
                    for (pts in series) for (p in pts) if (p.timeMs >= t0) { if (p.value > top) top = p.value; if (p.value < bottom) bottom = p.value }
                    val allPct = sensorIds.isNotEmpty() && sensorIds.all { data.catalogMap[it]?.unit == "%" }
                    top = if (allPct) max(100.0, top) else if (top <= 0.0) 1.0 else top * 1.15
                    widget.customMax?.takeIf { it > 0.0 }?.let { top = max(top, it) }
                    val span = (top - bottom).takeIf { it > 0.0 } ?: 1.0
                    val px = { t: Long -> ((t - t0).toDouble() / windowMs * w).toFloat() }
                    val py = { v: Double -> (h - 2.dp.toPx() - ((v - bottom) / span).toFloat() * (h - 4.dp.toPx())) }
                    series.forEachIndexed { idx, raw ->
                        // a long window: one point per pixel (keeping the highest), else every point where it was taken
                        val pts = if (raw.size > w * 1.5f) {
                            val out = ArrayList<HistoryPoint>(); var last = Int.MIN_VALUE
                            for (p in raw) {
                                val x = kotlin.math.floor(px(p.timeMs)).toInt()
                                if (x != last) { out += p; last = x } else if (p.value > out.last().value) out[out.lastIndex] = p
                            }
                            out
                        } else raw
                        if (pts.size < 2) return@forEachIndexed
                        val path = Path()
                        pts.forEachIndexed { i, p -> if (i == 0) path.moveTo(px(p.timeMs), py(p.value)) else path.lineTo(px(p.timeMs), py(p.value)) }
                        val color = lineColors[idx]
                        if (idx == 0) {
                            val fill = Path().apply { addPath(path); lineTo(px(pts.last().timeMs), h); lineTo(px(pts.first().timeMs), h); close() }
                            drawPath(fill, Brush.verticalGradient(listOf(color.copy(alpha = 0.33f), color.copy(alpha = 0f)), startY = 0f, endY = h))
                        }
                        drawPath(path, color, style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Butt, join = StrokeJoin.Round))
                    }
                }
                Text(
                    text = windowLabel, color = colors.dim, fontSize = 11.sp, lineHeight = 11.sp,
                    modifier = Modifier.align(Alignment.BottomEnd).padding(end = 2.dp, bottom = 2.dp)
                )
            }

            if (showLegend) {
                Spacer(Modifier.height(legendGap.dp))
                // each value keeps the width of the widest it has had: of the highest value (now, in the window, or the sensor's top)
                val valueW = sensorIds.mapIndexed { i, id ->
                    val s = data.catalogMap[id]
                    val unit = s?.unit.orEmpty()
                    val hi = maxOf(data.histories[id].orEmpty().maxOfOrNull { it.value } ?: 0.0, data.sensorValues[id] ?: 0.0, s?.max ?: 0.0)
                    rememberTextWidthDp(Formatters.formatSensorValue(hi, unit).full, legendSp)
                }
                LegendFlow(maxLines = legendLines, lineH = legendLine, hGap = 14f, vGap = 4f) {
                    sensorIds.forEachIndexed { idx, id ->
                        val s = data.catalogMap[id]
                        val fmt = Formatters.formatSensorValue(data.sensorValues[id], s?.unit.orEmpty())
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(9.dp).clip(CircleShape).background(lineColors[idx]))
                            Spacer(Modifier.width(5.dp))
                            Text(
                                text = labels[idx],
                                style = TextStyle(color = colors.text, fontSize = legendSp.sp, fontWeight = FontWeight.SemiBold,
                                    lineHeight = legendLine.sp, lineHeightStyle = WEB_LINE),
                                maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            Text(
                                text = " " + fmt.full,
                                style = TextStyle(color = colors.muted, fontSize = legendSp.sp, lineHeight = legendLine.sp,
                                    lineHeightStyle = WEB_LINE, fontFeatureSettings = "tnum"),
                                maxLines = 1, softWrap = false,
                                modifier = Modifier.widthIn(min = (valueW[idx] + legendSp * 0.3f).dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

/** the web's legend: items side by side, wrapping onto new lines (14 dp apart, 4 between lines); an item wider than
 *  the card is cut to it ("…"); only the lines that fit ([maxLines]), whole items */
@Composable
private fun LegendFlow(maxLines: Int, lineH: Float, hGap: Float, vGap: Float, content: @Composable () -> Unit) {
    androidx.compose.ui.layout.Layout(content = content, modifier = Modifier.fillMaxWidth()) { ms, c ->
        val w = c.maxWidth
        val hg = hGap.dp.roundToPx(); val vg = vGap.dp.roundToPx(); val lh = lineH.dp.roundToPx()
        val ps = ms.map { it.measure(androidx.compose.ui.unit.Constraints(maxWidth = w)) }
        val pos = ArrayList<Triple<Int, Int, Int>>()   // index, x, line
        var x = 0; var line = 0
        for ((i, p) in ps.withIndex()) {
            if (x > 0 && x + p.width > w) { x = 0; line++ }
            if (line >= maxLines) break
            pos += Triple(i, x, line); x += p.width + hg
        }
        val lines = (pos.maxOfOrNull { it.third } ?: -1) + 1
        val height = if (lines == 0) 0 else lines * lh + (lines - 1) * vg
        layout(w, height) {
            for ((i, px, ln) in pos) ps[i].place(px, ln * (lh + vg) + (lh - ps[i].height) / 2)
        }
    }
}

/**
 * HARDWARE widget:
 * - Narrow row drop order: bar first (< 112 dp), temperature (> 200 dp only), then shrink text.
 * - Whole lines only via BoxWithConstraints.
 */
@Composable
fun HardwareWidgetContent(
    data: WidgetLiveData,
    accent: Color,
    widthDp: Dp,
    heightDp: Dp,
    textScale: Float
) {
    // the web (widgets.js HARDWARE): CPU / GPU / RAM lines of name (40 dp), bar, temperature, load (52 dp)
    val colors = LocalDashColors.current
    val metrics = remember(widthDp, heightDp) { CardLayoutMetrics.compute(widthDp, heightDp) }
    val compact = metrics.isCompact

    val cpuLoadId = data.catalog.firstOrNull { it.id == "cpu.load" }?.id
        ?: data.catalog.firstOrNull { it.cat.equals("CPU", true) && it.unit == "%" }?.id
    val cpuTempId = data.catalog.firstOrNull { it.cat.equals("CPU", true) && it.unit == "°C" }?.id
    val gpuLoadId = data.catalog.firstOrNull { it.cat.equals("GPU", true) && it.unit == "%" }?.id
    val gpuTempId = data.catalog.firstOrNull { it.cat.equals("GPU", true) && it.unit == "°C" }?.id
    val ramLoadId = data.catalog.firstOrNull { it.id == "ram.load" }?.id
        ?: data.catalog.firstOrNull { it.cat.equals("RAM", true) && it.unit == "%" }?.id
    val rows = listOf(Triple("CPU", cpuLoadId, cpuTempId), Triple("GPU", gpuLoadId, gpuTempId), Triple("RAM", ramLoadId, null))
        .filter { it.second != null }

    val rowSp = WebText.row(compact, textScale)
    val nameSp = (if (compact) 12.5f else 13f) * textScale
    val smallSp = WebText.small(textScale)
    val lh = if (compact) 1.25f else 1.35f
    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val availW = maxWidth.value
        val nameW = if (metrics.isNarrow) 34f else 40f
        val tempW = rememberTextWidthDp("00.0 °C", smallSp)
        // the temperature leaves a narrow card, or a line that has no room for it (the bar shrinks first)
        val showTemp = !metrics.isNarrow && availW >= nameW + 8f + tempW + 8f + 52f
        WholeLines(
            modifier = Modifier.fillMaxSize(),
            gap = if (compact) 3.dp else 6.dp,
            spread = if (compact) Spread.EVENLY else Spread.AROUND
        ) {
            rows.forEach { (label, loadId, tempId) ->
                val load = loadId?.let { data.sensorValues[it] }
                val temp = tempId?.let { data.sensorValues[it] }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    WebLineText(label, nameSp, colors.text, Modifier.width(nameW.dp), weight = FontWeight.Bold, lineHeight = lh)
                    Spacer(Modifier.width(8.dp))
                    GradientProgressBar(
                        fraction = ((load ?: 0.0) / 100.0).toFloat(),
                        accentColor = accent,
                        height = 6.dp,
                        modifier = Modifier.weight(1f)
                    )
                    if (showTemp) {
                        Spacer(Modifier.width(8.dp))
                        WebLineText(if (temp != null) Formatters.formatSensorValue(temp, "°C").full else "", smallSp, colors.dim,
                            lineHeight = lh, numeric = true)
                    }
                    Spacer(Modifier.width(8.dp))
                    WebLineText(Formatters.formatSensorValue(load, "%").full, rowSp, colors.text, Modifier.widthIn(min = 52.dp),
                        lineHeight = lh, align = TextAlign.End, numeric = true)
                }
            }
        }
    }
}

private data class NetworkRowItem(
    val icon: ImageVector?,
    val label: String,
    val shortLabel: String,
    val value: String,
    val boldValue: Boolean
)

/**
 * NETWORK widget:
 * - Uses Icons.Rounded.ArrowDownward / ArrowUpward instead of Unicode arrow glyphs
 *   so system fonts never render broken characters.
 * - Drops label text on narrow cards (< 108 dp) so icon + speed never clip.
 */
@Composable
fun NetworkWidgetContent(
    data: WidgetLiveData,
    accent: Color,
    widthDp: Dp,
    heightDp: Dp,
    textScale: Float
) {
    // the web (widgets.js NETWORK): "↓ Download" / "↑ Upload" (bold values) and the internet ping;
    // the arrows are icons here (some phones' fonts draw ↓ ↑ as other glyphs)
    val colors = LocalDashColors.current
    val strings = LocalStrings.current
    val metrics = remember(widthDp, heightDp) { CardLayoutMetrics.compute(widthDp, heightDp) }
    val compact = metrics.isCompact

    val downs = data.catalog.filter { it.id.startsWith("net.") && it.id.endsWith(".down") }
    val busiestPrefix = downs.maxByOrNull { item ->
        val prefix = item.id.removeSuffix(".down")
        (data.sensorValues["$prefix.down"] ?: 0.0) + (data.sensorValues["$prefix.up"] ?: 0.0)
    }?.id?.removeSuffix(".down")
    val down = busiestPrefix?.let { Formatters.formatSensorValue(data.sensorValues["$it.down"], "B/s").full } ?: "—"
    val up = busiestPrefix?.let { Formatters.formatSensorValue(data.sensorValues["$it.up"], "B/s").full } ?: "—"
    val ping = Formatters.formatSensorValue(data.sensorValues["ping.internet"], "ms").full

    val rowSp = WebText.row(compact, textScale)
    val lh = if (compact) 1.25f else 1.35f
    val rows = listOf(
        NetworkRowItem(Icons.Rounded.ArrowDownward, strings.networkDownload, "", down, true),
        NetworkRowItem(Icons.Rounded.ArrowUpward, strings.networkUpload, "", up, true),
        NetworkRowItem(null, strings.networkInternetPing, "", ping, false)
    )
    WholeLines(
        modifier = Modifier.fillMaxSize(),
        gap = if (compact) 3.dp else 6.dp,
        spread = if (compact) Spread.EVENLY else Spread.AROUND
    ) {
        rows.forEach { row ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (row.icon != null) {
                    Icon(row.icon, contentDescription = null, tint = colors.text, modifier = Modifier.size((rowSp * 0.95f).dp))
                    Spacer(Modifier.width(3.dp))
                }
                WebLineText(row.label, rowSp, colors.text, Modifier.weight(1f), lineHeight = lh)
                Spacer(Modifier.width(8.dp))
                WebLineText(row.value, rowSp, colors.text, weight = if (row.boldValue) FontWeight.Bold else FontWeight.Normal,
                    lineHeight = lh, numeric = true)
            }
        }
    }
}

/**
 * STORAGE widget (web 1:1):
 * - Single drive bar is 9 dp; multi-drive list bars are 6 dp; bars hide on ultra-short rows
 * - Narrow cards drop icon & long capacity strings before cutting names/percentages.
 */
@Composable
fun StorageWidgetContent(
    data: WidgetLiveData,
    accent: Color,
    widthDp: Dp,
    heightDp: Dp,
    textScale: Float
) {
    // the web (widgets.js STORAGE): per volume a line (disk icon + name, "used / total · load" small) over a bar
    val colors = LocalDashColors.current
    val strings = LocalStrings.current
    val metrics = remember(widthDp, heightDp) { CardLayoutMetrics.compute(widthDp, heightDp) }
    val compact = metrics.isCompact
    val volumes = data.catalog.filter { it.id.startsWith("vol.") && it.id.endsWith(".load") }
    if (volumes.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text("—", color = colors.muted) }
        return
    }
    val rowSp = WebText.row(compact, textScale)
    val smallSp = WebText.small(textScale)
    val lh = if (compact) 1.25f else 1.35f
    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val availW = maxWidth.value
        WholeLines(
            modifier = Modifier.fillMaxSize(),
            gap = if (compact) 3.dp else 6.dp,
            spread = if (compact) Spread.EVENLY else Spread.AROUND
        ) {
            volumes.forEach { vol ->
                val base = vol.id.removeSuffix(".load")
                val load = data.sensorValues[vol.id]
                val used = data.sensorValues["$base.used"]
                val total = data.sensorValues["$base.total"]
                val loadStr = Formatters.formatSensorValue(load, "%").full
                val text = if (used != null && total != null && total > 0.0) {
                    "${Formatters.formatSensorValue(used, "B").full} / ${Formatters.formatSensorValue(total, "B").full} · $loadStr"
                } else loadStr
                val barColor = when {
                    (load ?: 0.0) >= 95.0 -> colors.crit
                    (load ?: 0.0) >= 85.0 -> colors.warn
                    else -> accent
                }
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(WebIcons.get("save"), contentDescription = null, tint = accent, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(4.dp))
                        WebLineText(vol.group.ifBlank { base }, rowSp, colors.text, Modifier.weight(1f), lineHeight = lh)
                        Spacer(Modifier.width(8.dp))
                        WebLineText(text, smallSp, colors.text, Modifier.widthIn(max = (availW * 0.6f).dp), lineHeight = lh, numeric = true)
                    }
                    GradientProgressBar(fraction = ((load ?: 0.0) / 100.0).toFloat(), accentColor = barColor, height = 6.dp)
                }
            }
        }
    }
}

/**
 * PROCESSES widget (web 1:1):
 * - Narrow or short cards: one column (name + CPU), drop 2nd table & RAM before cutting names
 * - Whole lines only via BoxWithConstraints + safe clampTo.
 */
@Composable
fun ProcessesWidgetContent(
    data: WidgetLiveData,
    accent: Color,
    widthDp: Dp,
    heightDp: Dp,
    textScale: Float,
    widget: WidgetConfig? = null
) {
    // the web (widgets.js PROCESSES): a table by CPU and, in a card of more than one row or two columns, one by
    // memory, side by side when each gets 220 dp. A table: a header line (muted, small capitals), then lines of
    // name, CPU and RAM (muted, right). A low or narrow card: the CPU table alone, without header or RAM.
    val colors = LocalDashColors.current
    val strings = LocalStrings.current
    if (data.procs.cpu.isEmpty() && data.procs.mem.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text("—", color = colors.muted) }
        return
    }
    val metrics = remember(widthDp, heightDp) { CardLayoutMetrics.compute(widthDp, heightDp) }
    val compact = metrics.isCompact
    val tableSp = (if (compact) 11.5f else 12.5f) * textScale
    val thSp = 11f * textScale
    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val availW = maxWidth.value
        // a low card: no header line, no RAM; a narrow one: no RAM (web: cq-h / cq-w)
        val single = compact || metrics.isNarrow
        val showHead = !compact
        val withMem = !single && ((widget?.rows ?: 2) > 1 || (widget?.cols ?: 3) > 2) && data.procs.mem.isNotEmpty()
        val sideBySide = withMem && availW >= 220f * 2 + 16f
        // a table too narrow for its three columns loses the last one (web: data-narrow)
        val colW = if (sideBySide) (availW - 16f) / 2f else availW
        val showRam = !single && colW >= 190f

        @Composable
        fun lines(title: String, list: List<ProcEntry>, top: Dp) {
                if (showHead) {
                    Row(Modifier.padding(start = 4.dp, end = 4.dp, top = 3.dp + top, bottom = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(title.uppercase(), color = colors.muted, fontSize = thSp.sp, fontWeight = FontWeight.SemiBold,
                            letterSpacing = 0.6.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        Text("CPU", color = colors.muted, fontSize = thSp.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.6.sp,
                            maxLines = 1, modifier = Modifier.padding(start = 8.dp))
                        if (showRam) Text("RAM", color = colors.muted, fontSize = thSp.sp, fontWeight = FontWeight.SemiBold,
                            letterSpacing = 0.6.sp, maxLines = 1, modifier = Modifier.padding(start = 8.dp))
                    }
                }
                list.forEach { p ->
                    Row(Modifier.padding(horizontal = 4.dp, vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                        WebLineText(p.name, tableSp, colors.text, Modifier.weight(1f))
                        Spacer(Modifier.width(8.dp))
                        WebLineText(procCpuText(p.cpu), tableSp, colors.muted, numeric = true)
                        if (showRam) {
                            Spacer(Modifier.width(8.dp))
                            WebLineText(Formatters.formatSensorValue(p.mem, "B").full, tableSp, colors.muted, numeric = true)
                        }
                    }
                }
        }

        @Composable
        fun table(title: String, list: List<ProcEntry>, modifier: Modifier) {
            // a table taller than its lines shares the height among them (each line centred in its share)
            WholeLines(modifier = modifier, gap = 0.dp, spread = Spread.AROUND) { lines(title, list, 0.dp) }
        }

        val cpuList = data.procs.cpu.ifEmpty { data.procs.mem }
        when {
            sideBySide -> Row(Modifier.fillMaxSize()) {
                table(strings.byCpu, cpuList, Modifier.weight(1f).fillMaxHeight())
                Spacer(Modifier.width(16.dp))
                table(strings.byMemory, data.procs.mem, Modifier.weight(1f).fillMaxHeight())
            }
            withMem -> {
                // one under the other: the memory table only with two lines of it at least, else left out whole
                val cpuCount = (if (showHead) 1 else 0) + cpuList.size
                WholeLines(Modifier.fillMaxSize(), gap = 0.dp, spread = Spread.AROUND, tailFrom = cpuCount, tailMin = (if (showHead) 1 else 0) + 2) {
                    lines(strings.byCpu, cpuList, 0.dp)
                    lines(strings.byMemory, data.procs.mem, 4.dp)
                }
            }
            else -> table(strings.byCpu, cpuList, Modifier.fillMaxSize())
        }
    }
}

/** the web's process CPU: one decimal and "%" with no space ("7.0%") */
private fun procCpuText(v: Double?): String = if (v == null) "—" else String.format(java.util.Locale.US, "%.1f%%", v)

@Composable
private fun ProcessSectionHeader(title: String, headerSp: Float) {
    val colors = LocalDashColors.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            color = colors.muted,
            fontSize = headerSp.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.6.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        Text(
            text = "CPU",
            color = colors.muted,
            fontSize = headerSp.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.5.sp,
            textAlign = TextAlign.End,
            maxLines = 1,
            modifier = Modifier.width(50.dp)
        )
        Text(
            text = "RAM",
            color = colors.muted,
            fontSize = headerSp.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.5.sp,
            textAlign = TextAlign.End,
            maxLines = 1,
            modifier = Modifier.width(62.dp)
        )
    }
}

@Composable
private fun ProcessFullRow(proc: ProcEntry, rowSp: Float) {
    val colors = LocalDashColors.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = proc.name,
            color = colors.text,
            fontSize = rowSp.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        Text(
            text = procCpuText(proc.cpu),
            style = TextStyle(
                color = colors.muted,
                fontSize = rowSp.sp,
                fontFamily = FontFamily.Default,
                fontFeatureSettings = "tnum"
            ),
            textAlign = TextAlign.End,
            maxLines = 1,
            modifier = Modifier.width(50.dp)
        )
        Text(
            text = Formatters.formatSensorValue(proc.mem, "MB").full,
            style = TextStyle(
                color = colors.muted,
                fontSize = rowSp.sp,
                fontFamily = FontFamily.Default,
                fontFeatureSettings = "tnum"
            ),
            textAlign = TextAlign.End,
            maxLines = 1,
            modifier = Modifier.width(62.dp)
        )
    }
}
