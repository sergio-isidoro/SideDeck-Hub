package com.example.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.rounded.Air
import androidx.compose.material.icons.rounded.WaterDrop
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.i18n.AppStrings
import com.example.i18n.LocalStrings
import com.example.i18n.locale
import com.example.model.*
import com.example.ui.theme.LocalDashColors
import com.example.ui.theme.widgetColorAt
import com.example.util.clampTo
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * CLOCK widget (web 1:1 + universal size fitting):
 * - Drop order: date -> header (handled by DashboardCard)
 * - Time auto-fits width & height down to 10 sp so digits are never clipped horizontally or vertically.
 */
@Composable
fun ClockWidgetContent(
    widget: WidgetConfig,
    accent: Color,
    widthDp: Dp,
    heightDp: Dp,
    textScale: Float
) {
    val colors = LocalDashColors.current
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            nowMs = System.currentTimeMillis()
            delay(1000L)
        }
    }

    val metrics = remember(widthDp, heightDp) { CardLayoutMetrics.compute(widthDp, heightDp) }
    val dateObj = remember(nowMs / 1000L) { Date(nowMs) }
    val appLocale = LocalStrings.current.locale()     // (the web writes dates in the dashboard's language)
    val dateFormat = remember(appLocale) {
        SimpleDateFormat(android.text.format.DateFormat.getBestDateTimePattern(appLocale, "EEEEdMMMM"), appLocale)
    }

    val clockBrush = Brush.verticalGradient(
        colors = listOf(colors.text, lerp(colors.text, accent, 0.40f))
    )

    BoxWithConstraints(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center
    ) {
        val availW = maxWidth.value.coerceAtLeast(12f)
        val availH = maxHeight.value.coerceAtLeast(12f)
        val showSeconds = widget.cols > 1   // the web: seconds in a card of 2+ columns (the time shrinks to fit)
        val timeFormat = remember(showSeconds) {
            SimpleDateFormat(if (showSeconds) "HH:mm:ss" else "HH:mm", Locale.getDefault())
        }
        val timeStr = timeFormat.format(dateObj)

        val dateSp = (12.5f * textScale).clampTo(10f, 17f)
        val showDate = heightDp > 120.dp && availH >= 52f && availW >= 54f
        val timeMaxH = (availH - if (showDate) (dateSp * 1.45f + 4f) else 0f).coerceAtLeast(12f)

        // the web's size: clamp(16, min(h × 0.36, w × 0.21), 110) of the card's content box, at the card's scale
        val targetBaseSp = min(metrics.innerHDp * 0.36f, metrics.innerWDp * 0.21f).clampTo(16f, 110f)
        val targetSp = (targetBaseSp * textScale).clampTo(12f, 120f)

        val fittedSp = rememberFittedFontSize(
            text = timeStr,
            targetSp = targetSp,
            minSp = 10f,
            maxWidthDp = availW.dp,
            maxHeightDp = timeMaxH.dp,
            fontWeight = FontWeight.Bold,
            letterSpacingSp = -1.5f
        )

        Column(
            modifier = Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Text(
                text = timeStr,
                style = TextStyle(
                    brush = clockBrush,
                    fontSize = fittedSp.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Default,
                    letterSpacing = (-1.5).sp,
                    fontFeatureSettings = "tnum"
                ),
                textAlign = TextAlign.Center,
                maxLines = 1,
                softWrap = false
            )
            if (showDate) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = dateFormat.format(dateObj),
                    color = colors.muted,
                    fontSize = dateSp.sp,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

/**
 * WEATHER widget:
 * - Drop order: forecast days -> feels/humidity/wind -> condition & location -> header (DashboardCard)
 * - Forecast columns use equal weight, 4 dp gap, 1-line ellipsis, and drop days from the end so names never collide.
 * - Uses Material Rounded icons instead of emoji glyphs for humidity & wind.
 */
@Composable
fun WeatherWidgetContent(
    data: WidgetLiveData,
    accent: Color,
    widthDp: Dp,
    heightDp: Dp,
    textScale: Float,
    widget: WidgetConfig? = null
) {
    // the web (widgets-extra.js WEATHER, app.css .wx*): the condition's emoji (42 sp, 30 in a low card) beside the
    // temperature (30 / 24 sp, bold) over "condition · place"; then "feels · 💧 humidity · 💨 wind"; the next days
    // (5 in a card of 2+ columns, else 3; none in a 1 × 1): name, emoji, highest and lowest, chance of rain; at the
    // bottom, or beside in a wide card that isn't tall (w ≥ 440, h ≤ 240). Too little room: the "feels" line, the
    // rain, the days, "condition · place", then the header leave; too narrow: the last days, then the big emoji.
    val colors = LocalDashColors.current
    val strings = LocalStrings.current
    val weather = data.weatherInfo
    val metrics = remember(widthDp, heightDp) { CardLayoutMetrics.compute(widthDp, heightDp) }
    val compact = metrics.isCompact
    val subSp = WebText.small(textScale)
    if (weather == null) {
        WebLineText(strings.setCityInPcSettings, subSp, colors.muted)
        return
    }
    val slack = LocalCardSlack.current
    val todayStr = remember { SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date()) }
    val label = listOf(Formatters.weatherCondition(weather.code, strings), weather.place).filter { it.isNotBlank() }.joinToString(" · ")
    val tempStr = "${weather.temp.roundToInt()}${weather.unit}"
    val emojiSp = (if (compact) 30f else 42f) * textScale
    val tempSp = (if (compact) 24f else 30f) * textScale
    val maxSp = 15f * textScale
    val cols = widget?.cols ?: 2
    val rows = widget?.rows ?: 2
    val wide = metrics.innerWDp >= 440f && metrics.innerHDp <= 240f
    val days = weather.daily.take(if (cols >= 2) 5 else 3)
    val daysAllowed = (!compact || wide) && !(rows < 2 && cols < 2) && days.isNotEmpty()
    val anyRain = days.any { it.rain >= 1.0 }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val availW = maxWidth.value
        val availH = maxHeight.value          // (the content box and the slack under it)
        val lh = 1.35f
        val wxH = { lab: Boolean -> max(emojiSp, tempSp * lh + if (lab) subSp * lh else 0f) }
        val xH = 6f + subSp * lh
        val daysH = { rain: Boolean ->
            (if (wide) 0f else 8f) + subSp * lh + 20f * textScale * lh + maxSp * lh + 2f + (if (rain && anyRain) 1f + subSp * lh else 0f)
        }
        var showX = !compact || wide
        var showRain = true
        var showDays = daysAllowed
        var showLabel = true
        fun total(): Float {
            val left = wxH(showLabel) + if (showX) xH else 0f
            return if (wide && showDays) max(left, daysH(showRain)) else left + if (showDays) daysH(showRain) else 0f
        }
        if (total() > availH + 1f) showX = false
        if (total() > availH + 1f) showRain = false
        if (total() > availH + 1f) showDays = false
        if (total() > availH + 1f) showLabel = false
        // narrow: the big emoji leaves when the temperature has no room beside it
        val leftW = if (wide && showDays) (availW - 16f) / 2.15f else availW
        val tempW = rememberTextWidthDp(tempStr, tempSp, FontWeight.Bold)
        val showEmoji = leftW >= emojiSp * 1.1f + 12f + tempW
        // the days: they leave from the end while one's name or temperatures don't fit its share
        val dayNames = days.map { day -> if (day.date.take(10) == todayStr) strings.today else formatShortWeekday(day.date, strings.locale()) }
        val dayW = days.mapIndexed { i, day ->
            max(rememberTextWidthDp(dayNames[i], subSp),
                rememberTextWidthDp("${day.max.roundToInt()}°", maxSp, FontWeight.Bold) + rememberTextWidthDp(" ${day.min.roundToInt()}°", subSp))
        }
        val daysW = if (wide) (availW - 16f) * 1.15f / 2.15f else availW
        var n = days.size
        while (n > 1 && dayW.take(n).any { it > (daysW - 6f * (n - 1)) / n + 1f }) n--

        val left = @Composable {
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (showEmoji) {
                        // the web's weather icon (WeatherIcons, the same paths), one em of the emoji's old size
                        Image(WeatherIcons.forCode(weather.code, weather.day), contentDescription = label,
                            modifier = Modifier.size(with(LocalDensity.current) { emojiSp.sp.toDp() }))
                        Spacer(Modifier.width(12.dp))
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = tempStr,
                            style = TextStyle(color = colors.text, fontSize = tempSp.sp, lineHeight = (tempSp * lh).sp, lineHeightStyle = WEB_LINE,
                                fontWeight = FontWeight.Bold, fontFeatureSettings = "tnum"),
                            maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis
                        )
                        if (showLabel) WebLineText(label, subSp, colors.muted)
                    }
                }
                if (showX) {
                    Spacer(Modifier.height(6.dp))
                    // feels like · drop humidity · wind speed, the icons as the web's (1.15 em, inline)
                    val iconDp = with(LocalDensity.current) { (subSp * 1.15f).sp.toDp() }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        WebLineText("${strings.feelsLike} ${weather.feels.roundToInt()}° · ", subSp, colors.muted, numeric = true)
                        Image(WeatherIcons.icon("drop"), contentDescription = null, modifier = Modifier.size(iconDp))
                        WebLineText(" ${weather.humidity.roundToInt()}% · ", subSp, colors.muted, numeric = true)
                        Image(WeatherIcons.icon("wind"), contentDescription = null, modifier = Modifier.size(iconDp))
                        WebLineText(" ${weather.wind.roundToInt()} ${weather.windUnit}", subSp, colors.muted, numeric = true)
                    }
                }
            }
        }
        val daysRow = @Composable { mod: Modifier ->
            Row(modifier = mod, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                days.take(n).forEachIndexed { i, day ->
                    Column(modifier = Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(0.5.dp)) {
                        WebLineText(dayNames[i], subSp, colors.muted)
                        // (each part exactly its web line height, so the fit above is exact)
                        Box(Modifier.height(with(LocalDensity.current) { (20f * textScale * lh).sp.toDp() }), contentAlignment = Alignment.Center) {
                            Image(WeatherIcons.forCode(day.code, true), contentDescription = null,
                                modifier = Modifier.size(with(LocalDensity.current) { (20f * textScale).sp.toDp() }))
                        }
                        Text(
                            text = buildAnnotatedString {
                                withStyle(SpanStyle(color = colors.text, fontWeight = FontWeight.Bold)) { append("${day.max.roundToInt()}°") }
                                withStyle(SpanStyle(color = colors.muted, fontSize = subSp.sp)) { append(" ${day.min.roundToInt()}°") }
                            },
                            style = TextStyle(fontSize = maxSp.sp, lineHeight = (maxSp * lh).sp, lineHeightStyle = WEB_LINE, fontFeatureSettings = "tnum"),
                            maxLines = 1, softWrap = false
                        )
                        if (showRain && day.rain >= 1.0) WebLineText("${day.rain.roundToInt()}%", subSp, colors.muted, numeric = true)
                    }
                }
            }
        }
        if (wide && showDays) {
            Row(modifier = Modifier.fillMaxSize()) {
                Box(Modifier.weight(1f)) { left() }
                Spacer(Modifier.width(16.dp))
                daysRow(Modifier.weight(1.15f))
            }
        } else {
            // the days at the bottom of the content box (web: margin-top auto); with too little room they go down
            // into the bottom padding (the slack the fit allowed), never squeezed
            Column(modifier = Modifier.fillMaxSize()) {
                left()
                if (showDays) {
                    Spacer(Modifier.height((availH - total() - slack.value).coerceAtLeast(0f).dp))
                    daysRow(Modifier.fillMaxWidth().padding(top = 8.dp).wrapContentHeight(unbounded = true))
                }
            }
        }
    }
}

/**
 * CALENDAR widget:
 * - Never renders an orphan day header ("Today") without at least one event beneath it.
 * - Whole lines only via BoxWithConstraints; omits time column on ultra-narrow cards before cutting titles.
 */
@Composable
fun CalendarWidgetContent(
    data: WidgetLiveData,
    accent: Color,
    widthDp: Dp,
    heightDp: Dp,
    textScale: Float
) {
    // the web (widgets-extra.js CALENDAR): a day label (bold, widget color) before each day's events; an event
    // is its time (small, 54 dp) and title (· location, dim, not in a low card); whole lines only, from the top
    val colors = LocalDashColors.current
    val strings = LocalStrings.current
    val nowIso = SimpleDateFormat("yyyy-MM-dd'T'HH:mm", Locale.US).format(Date())
    val events = data.calendarInfo?.events.orEmpty().filter { it.end.isBlank() || it.end.take(16) > nowIso }.take(12)
    val metrics = remember(widthDp, heightDp) { CardLayoutMetrics.compute(widthDp, heightDp) }
    val compact = metrics.isCompact
    val rowSp = WebText.row(compact, textScale)   // web: .rows .r, 13.5 sp in a low card
    val smallSp = WebText.small(textScale)
    val lh = if (compact) 1.25f else 1.35f
    if (events.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopStart) {
            WebLineText(strings.noEvents, smallSp, colors.muted)
        }
        return
    }
    val todayStr = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
    val tomorrowStr = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, 1) }.time)
    // the lines that are day labels (one before each day's first event): never the last line shown
    val heads = remember(events) {
        val out = HashSet<Int>(); var last = ""; var n = 0
        events.forEach { ev -> val d = ev.start.take(10); if (d != last) { out += n; n++; last = d }; n++ }
        out
    }
    WholeLines(
        modifier = Modifier.fillMaxSize(),
        gap = if (compact) 3.dp else 4.dp,
        spread = if (compact) Spread.EVENLY else Spread.NONE,
        heads = heads
    ) {
        var lastDay = ""
        events.forEachIndexed { i, ev ->
            val day = ev.start.take(10)
            if (day != lastDay) {
                val label = when (day) { todayStr -> strings.today; tomorrowStr -> strings.tomorrow; else -> formatCalendarDayHeader(day, strings.locale()) }
                WebLineText(label, 12f * textScale, accent,
                    if (i > 0 && !compact) Modifier.padding(top = 4.dp) else Modifier, weight = FontWeight.Bold, lineHeight = lh)
                lastDay = day
            }
            val on = !ev.allDay && ev.start.take(16) <= nowIso
            val time = if (ev.allDay) strings.allDay else ev.start.substringAfter("T", "").take(5)
            Row(verticalAlignment = Alignment.CenterVertically) {
                WebLineText(time, smallSp, if (on) accent else colors.muted, Modifier.widthIn(min = 54.dp), lineHeight = lh, numeric = true)
                Spacer(Modifier.width(8.dp))
                Text(
                    text = buildAnnotatedString {
                        withStyle(SpanStyle(color = colors.text, fontWeight = if (on) FontWeight.Bold else FontWeight.Normal)) { append(ev.title) }
                        if (!compact && ev.location.isNotBlank()) withStyle(SpanStyle(color = colors.dim)) { append(" · "); append(ev.location) }
                    },
                    style = TextStyle(fontSize = rowSp.sp, lineHeight = (rowSp * lh).sp, lineHeightStyle = WEB_LINE),
                    maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

private fun formatCodexWindow(windowMin: Int, strings: AppStrings): String = when {
    windowMin >= 10080 -> strings.weekLabel
    windowMin >= 60 && windowMin % 60 == 0 -> "${windowMin / 60} h"
    else -> "${windowMin}m"
}

/**
 * AI widget (web 1:1):
 * - Whole lines only via BoxWithConstraints + safe clampTo
 * - Drops optional parts (tokens label, burn rate, bar, reset line) gracefully on tight cards.
 */
@Composable
fun AiWidgetContent(
    data: WidgetLiveData,
    accent: Color,
    widthDp: Dp,
    heightDp: Dp,
    textScale: Float
) {
    // the web (widgets-extra.js AI): Claude Code (tokens, bar, reset · burn), its sessions, then each Codex
    // limit and its bar; every line and bar is a line of the list, whole lines only, from the top
    val colors = LocalDashColors.current
    val strings = LocalStrings.current
    val ai = data.aiInfo
    if (ai == null || (ai.claude == null && ai.codex == null)) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text("—", color = colors.muted) }
        return
    }
    val metrics = remember(widthDp, heightDp) { CardLayoutMetrics.compute(widthDp, heightDp) }
    val compact = metrics.isCompact
    val rowSp = WebText.row(compact, textScale)
    val smallSp = WebText.small(textScale)
    val lh = if (compact) 1.25f else 1.35f
    val nowMs = System.currentTimeMillis()
    WholeLines(
        modifier = Modifier.fillMaxSize(),
        gap = if (compact) 3.dp else 5.dp,
        spread = if (compact) Spread.EVENLY else Spread.NONE
    ) {
        ai.claude?.let { claude ->
            val block = claude.block
            if (block != null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    WebLineText("Claude Code", rowSp, colors.text, Modifier.weight(1f, fill = false), weight = FontWeight.Bold, lineHeight = lh)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = buildAnnotatedString {
                            withStyle(SpanStyle(color = colors.text)) { append(Formatters.formatCompactTokens(block.tokens)) }
                            withStyle(SpanStyle(color = colors.dim, fontSize = smallSp.sp)) { append(" "); append(strings.tokensLabel) }
                        },
                        style = TextStyle(fontSize = rowSp.sp, lineHeight = (rowSp * lh).sp, lineHeightStyle = WEB_LINE, fontFeatureSettings = "tnum"),
                        maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis
                    )
                }
                val frac = if (block.end > block.start) ((nowMs - block.start).toDouble() / (block.end - block.start)).toFloat().clampTo(0f, 1f) else 0f
                GradientProgressBar(fraction = frac, accentColor = accent, height = 6.dp)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    WebLineText("${strings.resetsIn} ${Formatters.formatDurationSeconds(((block.end - nowMs) / 1000L).coerceAtLeast(0L))}",
                        smallSp, colors.dim, Modifier.weight(1f), lineHeight = lh, numeric = true)
                    Spacer(Modifier.width(8.dp))
                    WebLineText("${Formatters.formatCompactTokens(claude.burn.roundToInt().toLong())}/min", smallSp, colors.dim, lineHeight = lh, numeric = true)
                }
            } else {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    WebLineText("Claude Code", rowSp, colors.text, Modifier.weight(1f), weight = FontWeight.Bold, lineHeight = lh)
                    WebLineText("—", rowSp, colors.dim, lineHeight = lh)
                }
            }
            // sessions: none in a low card (web: .ai-s hidden), else up to rows × 2 − 1
            if (!compact) {
                claude.sessions.take(max(1, (heightDp.value / 120f).roundToInt() * 2 - 1)).forEach { s ->
                    val dotColor = when { s.working -> colors.ok; s.active -> colors.warn; else -> colors.dim }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(7.dp).clip(CircleShape).background(dotColor))
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = buildAnnotatedString {
                                withStyle(SpanStyle(color = colors.text)) { append(s.project) }
                                if (s.title.isNotBlank()) withStyle(SpanStyle(color = colors.dim)) { append(" · "); append(s.title) }
                            },
                            style = TextStyle(fontSize = smallSp.sp, lineHeight = (smallSp * lh).sp, lineHeightStyle = WEB_LINE),
                            maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(Modifier.width(8.dp))
                        WebLineText(
                            if (s.tokens > 0) Formatters.formatCompactTokens(s.tokens)
                            else Formatters.formatDurationSeconds(((nowMs - s.last) / 1000L).coerceAtLeast(0L)),
                            smallSp, colors.dim, lineHeight = lh, numeric = true
                        )
                    }
                }
            }
        }
        ai.codex?.let { codex ->
            listOfNotNull(codex.primary, codex.secondary).forEach { lim ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    WebLineText("Codex · ${formatCodexWindow(lim.window, strings)}", smallSp, colors.text, Modifier.weight(1f), lineHeight = lh)
                    Spacer(Modifier.width(8.dp))
                    WebLineText("${lim.used.roundToInt()}%", smallSp, colors.text, lineHeight = lh, numeric = true)
                }
                GradientProgressBar(fraction = (lim.used / 100.0).toFloat().clampTo(0f, 1f), accentColor = accent, height = 6.dp)
            }
        }
        ai.providers.forEach { prov ->
            val pDot = when (prov.status) {
                "working" -> colors.ok
                "active" -> colors.warn
                else -> colors.dim
            }
            val rightTxt = if (prov.tokens > 0L) {
                "${Formatters.formatCompactTokens(prov.tokens)} ${strings.tokensLabel}"
            } else {
                prov.detail.ifBlank { prov.status }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(7.dp).clip(CircleShape).background(pDot))
                Spacer(Modifier.width(6.dp))
                WebLineText(prov.name, rowSp, colors.text, Modifier.weight(1f), weight = FontWeight.Bold, lineHeight = lh)
                Spacer(Modifier.width(8.dp))
                WebLineText(rightTxt, smallSp, colors.dim, lineHeight = lh, numeric = true)
            }
            if (!compact) {
                prov.sessions.take(2).forEach { s ->
                    val sDot = when { s.working -> colors.ok; s.active -> colors.warn; else -> colors.dim }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(6.dp).clip(CircleShape).background(sDot))
                        Spacer(Modifier.width(8.dp))
                        WebLineText(
                            listOf(s.project, s.title).filter { it.isNotBlank() }.joinToString(" · "),
                            smallSp, colors.dim, Modifier.weight(1f), lineHeight = lh
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CodexLimitRow(
    label: String,
    usedPct: Double,
    barColor: Color,
    textSp: Float,
    showBar: Boolean = true
) {
    val colors = LocalDashColors.current
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = label,
                color = colors.text,
                fontSize = textSp.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = "${usedPct.roundToInt()}%",
                style = TextStyle(
                    color = colors.text,
                    fontSize = textSp.sp,
                    fontFamily = FontFamily.Default,
                    fontFeatureSettings = "tnum"
                ),
                maxLines = 1
            )
        }
        if (showBar) {
            GradientProgressBar(fraction = (usedPct / 100.0).toFloat(), accentColor = barColor, height = 6.dp)
        }
    }
}

@Composable
fun StatusWidgetContent(
    data: WidgetLiveData,
    heightDp: Dp,
    textScale: Float
) {
    // the web (widgets.js STATUS): seven lines (muted name, value), whole lines only, from the top
    val colors = LocalDashColors.current
    val strings = LocalStrings.current
    val diag = data.diagnostics
    val hello = data.pcHello
    val connectedSec = diag.connectedSinceMs?.let { ((System.currentTimeMillis() - it) / 1000L).coerceAtLeast(0L) }
    val compact = heightDp <= 170.dp
    val rowSp = WebText.row(compact, textScale)
    val lh = if (compact) 1.25f else 1.35f
    val rows = listOf(
        "PC" to (hello?.host?.ifBlank { "—" } ?: "—"),
        strings.statusAgent to (hello?.agent?.ifBlank { "—" } ?: "—"),
        strings.latency to (diag.rttMs?.let { "${it} ms" } ?: "—"),
        strings.framesPerSec to String.format(Locale.US, "%.1f/s", diag.framesPerSec),
        strings.sensors to "${diag.subscribedCount} / ${data.catalog.size}",
        strings.dataRate to Formatters.formatBytes(diag.bytesPerSec, true).full,
        strings.connectedFor to (connectedSec?.let { Formatters.formatDurationSeconds(it) } ?: "—")
    )
    WholeLines(
        modifier = Modifier.fillMaxSize(),
        gap = if (compact) 3.dp else 6.dp,
        spread = if (compact) Spread.EVENLY else Spread.NONE
    ) {
        rows.forEach { (k, v) ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                WebLineText(k, rowSp, colors.muted, Modifier.weight(1f), lineHeight = lh)
                Spacer(Modifier.width(8.dp))
                WebLineText(v, rowSp, colors.text, lineHeight = lh, numeric = true)
            }
        }
    }
}

/**
 * POMODORO widget (crash-proof safe clamps + narrow/short adaptive drop order):
 * - Drop order: phase label -> header (DashboardCard) -> secondary buttons (Skip, then Reset) -> Play/Pause last.
 * - Time auto-fits width & height down to 10 sp so "25:00" is never cut to "25" or "25:".
 */
@Composable
fun PomodoroWidgetContent(
    widget: WidgetConfig,
    data: WidgetLiveData,
    accent: Color,
    widthDp: Dp,
    heightDp: Dp,
    textScale: Float,
    reduceMotion: Boolean,
    onToggle: (Int, Int) -> Unit,
    onReset: (Int) -> Unit,
    onSkip: (Int, Int) -> Unit,
    enabled: Boolean = true
) {
    // the web (widgets-extra.js POMODORO, app.css .pomo-*): centred phase label, time (the .big size of the card),
    // and a row of round buttons 4 dp under it: play/pause 70 dp and reset / skip 58 dp, 40 / 36 dp in a low card,
    // 6 dp apart, 18 dp icons. Too narrow: the other buttons leave from the end; too low: label, header, buttons.
    val colors = LocalDashColors.current
    val strings = LocalStrings.current
    val pomo = data.pomodoroState
    val workMin = widget.effectiveWorkMin()
    val breakMin = widget.effectiveBreakMin()
    val remSec = pomo.remainingSec.coerceAtLeast(0)
    val timeStr = "%02d:%02d".format(remSec / 60, remSec % 60)
    val phaseLabel = when {
        // (the web: "Focus" or "Break", the long break too)
        !pomo.isBreak -> strings.focus
        else -> strings.shortBreak
    }
    val metrics = remember(widthDp, heightDp) { CardLayoutMetrics.compute(widthDp, heightDp) }
    val compact = metrics.isCompact
    val sideBg = colors.card2

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val availW = maxWidth.value
        val availH = maxHeight.value
        val labelSp = 12.5f * textScale
        val timeTarget = (min(metrics.innerHDp * 0.26f, metrics.innerWDp * 0.17f).clampTo(14f, 76f)) * textScale
        val mainBtn = if (compact) 40f else 70f
        val sideBtn = if (compact) 36f else 58f
        val gap = 6f
        // what fits under the time, in the web's drop order: the label first, then (after the header) the buttons
        val timeLineH = timeTarget * 1.05f
        val showButtons = availH >= timeLineH + 4f + mainBtn - 1f
        val showLabel = !compact && availH >= labelSp * 1.35f + timeLineH + (if (showButtons) 4f + mainBtn else 0f)
        val sideCount = when {
            !showButtons -> 0
            availW >= mainBtn + 2 * (sideBtn + gap) -> 2
            availW >= mainBtn + sideBtn + gap -> 1
            else -> 0
        }
        val timeMaxH = availH - (if (showButtons) 4f + mainBtn else 0f) - (if (showLabel) labelSp * 1.35f else 0f)
        val timeSp = rememberFittedFontSize(
            text = timeStr, targetSp = timeTarget, minSp = 10f,
            maxWidthDp = availW.dp, maxHeightDp = timeMaxH.coerceAtLeast(12f).dp,
            fontWeight = FontWeight.Bold, letterSpacingSp = -1.0f
        )

        Column(
            modifier = Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            if (showLabel) {
                WebLineText("$phaseLabel · ${pomo.completedSessions} 🍅", labelSp, colors.muted)
            }
            Text(
                text = timeStr,
                style = TextStyle(
                    color = if (pomo.running) accent else colors.text,
                    fontSize = timeSp.sp,
                    lineHeight = (timeSp * 1.05f).sp, lineHeightStyle = WEB_LINE,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Default,
                    letterSpacing = (-1.0).sp,
                    fontFeatureSettings = "tnum"
                ),
                maxLines = 1,
                softWrap = false
            )
            if (showButtons) {
                Spacer(Modifier.height(4.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(gap.dp), verticalAlignment = Alignment.CenterVertically) {
                    val playInteraction = remember { MutableInteractionSource() }
                    val playPressed by playInteraction.collectIsPressedAsState()
                    val playScale by animateFloatAsState(
                        targetValue = if (playPressed && !reduceMotion) 0.95f else 1f,
                        animationSpec = tween(150),
                        label = "pomo_play_scale"
                    )
                    Box(
                        modifier = Modifier
                            .scale(playScale)
                            .size(mainBtn.dp)
                            .drawBehind {
                                drawBoxShadow(
                                    color = accent.copy(alpha = 0.65f),
                                    offsetY = 5.dp,
                                    blur = 16.dp,
                                    spread = (-5).dp,
                                    cornerRadius = (mainBtn / 2).dp
                                )
                            }
                            .clip(CircleShape)
                            .background(accent)
                            .clickable(
                                interactionSource = playInteraction,
                                indication = androidx.compose.material3.ripple(color = Color.White),
                                enabled = enabled
                            ) { onToggle(workMin, breakMin) },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = WebIcons.get(if (pomo.running) "pause" else "play"),
                            contentDescription = "Start or pause pomodoro",
                            tint = Color.White,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    if (sideCount >= 1) {
                        PomodoroRoundButton(size = sideBtn.dp, bgColor = sideBg, enabled = enabled, reduceMotion = reduceMotion,
                            onClick = { onReset(workMin) }) {
                            Icon(WebIcons.get("refresh"), contentDescription = "Reset pomodoro", tint = accent, modifier = Modifier.size(18.dp))
                        }
                    }
                    if (sideCount >= 2) {
                        PomodoroRoundButton(size = sideBtn.dp, bgColor = sideBg, enabled = enabled, reduceMotion = reduceMotion,
                            onClick = { onSkip(workMin, breakMin) }) {
                            Icon(WebIcons.get("skip_next"), contentDescription = "Skip phase", tint = accent, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PomodoroRoundButton(
    size: Dp,
    bgColor: Color,
    enabled: Boolean,
    reduceMotion: Boolean,
    onClick: () -> Unit,
    content: @Composable BoxScope.() -> Unit
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && !reduceMotion) 0.95f else 1f,
        animationSpec = tween(150),
        label = "pomo_side_scale"
    )
    Box(
        modifier = Modifier
            .scale(scale)
            .size(size)
            .clip(CircleShape)
            .background(bgColor)
            .clickable(
                interactionSource = interaction,
                indication = androidx.compose.material3.ripple(),
                enabled = enabled,
                onClick = onClick
            ),
        contentAlignment = Alignment.Center,
        content = content
    )
}

/**
 * CHECKLIST widget:
 * - Drop order: "Add item" field -> header (handled by DashboardCard)
 * - Hides "Add item" input on narrow cards (< 100 dp) so it never truncates to "Adi".
 * - Hides trailing delete icon on narrow cards (< 88 dp) so checkbox + label fit cleanly.
 */
@Composable
fun ChecklistWidgetContent(
    widget: WidgetConfig,
    accent: Color,
    heightDp: Dp,
    textScale: Float,
    onUpdateItems: (List<ChecklistItem>) -> Unit,
    enabled: Boolean = true,
    note: Boolean = false      // the note widget: the same list without the box (web: EMPTY, .note-list)
) {
    val colors = LocalDashColors.current
    val strings = LocalStrings.current
    var draft by remember { mutableStateOf("") }
    val compactCard = heightDp <= 170.dp
    val textSp = WebText.row(compactCard, textScale)

    fun submitDraft() {
        val clean = draft.trim()
        if (clean.isNotEmpty()) {
            onUpdateItems(widget.items + ChecklistItem(text = clean))
            draft = ""
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val availW = maxWidth.value.coerceAtLeast(16f)
        val availH = maxHeight.value.coerceAtLeast(16f)
        val showInput = heightDp > 170.dp && availH >= 70f && availW >= 60f
        val showDelete = availW >= 88f

        Column(modifier = Modifier.fillMaxSize()) {
            BoxWithConstraints(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                // the web's list (.chk-list): whole lines only, from the top (spread out in a low card)
                WholeLines(
                    modifier = Modifier.fillMaxSize(),
                    gap = if (compactCard) 3.dp else 2.dp,
                    spread = if (compactCard) Spread.EVENLY else Spread.NONE
                ) {
                    if (note && widget.items.isEmpty()) WebLineText(strings.noteEmpty, WebText.small(textScale), colors.muted)
                    widget.items.forEach { item ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (!note) Box(
                                modifier = Modifier
                                    .size(18.dp)
                                    .clip(RoundedCornerShape(5.dp))
                                    .background(if (item.done) accent else colors.card2)
                                    .then(
                                        if (!item.done) {
                                            Modifier.border(1.5.dp, colors.muted.copy(alpha = 0.7f), RoundedCornerShape(5.dp))
                                        } else {
                                            Modifier
                                        }
                                    )
                                    .clickable(enabled = enabled) {
                                        onUpdateItems(
                                            widget.items.map {
                                                if (it.id == item.id) it.copy(done = !item.done) else it
                                            }
                                        )
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                if (item.done) {
                                    Icon(
                                        imageVector = Icons.Filled.Check,
                                        contentDescription = "Checked",
                                        tint = colors.background,
                                        modifier = Modifier.size(13.dp)
                                    )
                                }
                            }
                            if (note) {
                                // a bullet, as a list's (web: .note-b, 7 px, the widget's colour)
                                Spacer(Modifier.width(4.dp))
                                Box(Modifier.size(7.dp).clip(CircleShape).background(accent))
                                Spacer(Modifier.width(9.dp))
                            }
                            if (availW >= 44f) {
                                if (!note) Spacer(Modifier.width(if (availW < 76f) 5.dp else 8.dp))
                                Text(
                                    text = item.text,
                                    style = TextStyle(
                                        color = if (item.done && !note) colors.muted else colors.text,
                                        fontSize = textSp.sp,
                                        lineHeight = (textSp * (if (compactCard) 1.25f else 1.35f)).sp, lineHeightStyle = WEB_LINE,
                                        textDecoration = if (item.done && !note) TextDecoration.LineThrough else TextDecoration.None
                                    ),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier
                                        .weight(1f)
                                        .clickable(enabled = enabled && !note) {
                                            onUpdateItems(
                                                widget.items.map {
                                                    if (it.id == item.id) it.copy(done = !item.done) else it
                                                }
                                            )
                                        }
                                )
                            }
                            if (showDelete) {
                                Spacer(Modifier.width(6.dp))
                                Box(
                                    modifier = Modifier
                                        .height(18.dp)
                                        .clickable(enabled = enabled) { onUpdateItems(widget.items.filterNot { it.id == item.id }) }
                                        .padding(horizontal = 4.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text("×", style = TextStyle(color = colors.muted, fontSize = 18.sp, lineHeight = 18.sp, lineHeightStyle = WEB_LINE))
                                }
                            }
                        }
                    }
                }
            }

            if (showInput) {
                Spacer(Modifier.height(6.dp))
                val inputShape = RoundedCornerShape(10.dp)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(inputShape)
                        .background(colors.card2.copy(alpha = 0.65f))
                        .border(1.dp, colors.line, inputShape)
                        .padding(horizontal = 10.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    BasicTextField(
                        value = draft,
                        onValueChange = { if (enabled) draft = it },
                        enabled = enabled,
                        singleLine = true,
                        textStyle = TextStyle(color = colors.text, fontSize = textSp.sp),
                        cursorBrush = SolidColor(accent),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { submitDraft() }),
                        modifier = Modifier.weight(1f),
                        decorationBox = { inner ->
                            if (draft.isEmpty()) {
                                Text(
                                    if (note) strings.noteAdd else strings.addTaskHint,
                                    color = colors.muted,
                                    fontSize = textSp.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            inner()
                        }
                    )
                    if (draft.isNotBlank()) {
                        Icon(
                            imageVector = Icons.Filled.Add,
                            contentDescription = "Add checklist item",
                            tint = accent,
                            modifier = Modifier
                                .size(18.dp)
                                .clickable(enabled = enabled) { submitDraft() }
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun EmptyNoteWidgetContent(
    widget: WidgetConfig,
    textScale: Float
) {
    // the web's .note: its text as typed (lines and all), 14 px on 1.4, the text colour; the lines that fit
    val colors = LocalDashColors.current
    val fontSp = 14f * textScale
    val lineHSp = fontSp * 1.4f
    BoxWithConstraints(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.TopStart
    ) {
        val maxLines = (maxHeight.value / lineHSp).toInt().coerceAtLeast(1)
        Text(
            text = widget.text.orEmpty(),
            color = colors.text,
            fontSize = fontSp.sp,
            lineHeight = lineHSp.sp,
            maxLines = maxLines,
            overflow = TextOverflow.Ellipsis
        )
    }
}

private fun formatShortWeekday(isoDate: String, locale: Locale): String {
    return try {
        val parser = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        val d = parser.parse(isoDate.take(10)) ?: return isoDate.take(5)
        SimpleDateFormat(android.text.format.DateFormat.getBestDateTimePattern(locale, "EEE"), locale).format(d)
    } catch (_: Exception) {
        isoDate.take(5)
    }
}

private fun formatCalendarDayHeader(isoDate: String, locale: Locale): String {
    return try {
        val parser = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        val d = parser.parse(isoDate.take(10)) ?: return isoDate.take(10)
        // (the web capitalises each word of a day label)
        SimpleDateFormat(android.text.format.DateFormat.getBestDateTimePattern(locale, "EEEEdMMM"), locale).format(d)
            .split(" ").joinToString(" ") { w -> w.replaceFirstChar { it.uppercase() } }
    } catch (_: Exception) {
        isoDate.take(10)
    }
}
