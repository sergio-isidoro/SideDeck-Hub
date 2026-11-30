package com.example.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.i18n.LocalStrings
import com.example.i18n.locale
import com.example.model.TimerConfig
import com.example.model.TimerRun
import com.example.model.WidgetConfig
import com.example.ui.theme.LocalDashColors
import kotlinx.coroutines.delay
import java.util.Calendar
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** black or white on the theme where it would vanish: what sits on the widget's colour gets an outline / dark text */
@Composable
private fun inkOutline(accent: Color): Color? {
    val dark = LocalDashColors.current.isDark
    return when {
        dark && accent == Color.Black -> Color.White.copy(alpha = 0.75f)
        !dark && accent == Color.White -> Color.Black.copy(alpha = 0.6f)
        else -> null
    }
}

private fun onAccent(accent: Color): Color = if (accent == Color.White) Color(0xFF111111) else Color.White

/**
 * MONTH (web widgets-extra.js MONTH, app.css .mo-*): the month's days in a grid; today in the widget's colour, a dot on
 * days with calendar events; ‹ › go to the months before and after, a tap on the name comes back to this one.
 */
@Composable
fun MonthWidgetContent(data: WidgetLiveData, accent: Color, heightDp: Dp, textScale: Float, enabled: Boolean) {
    val colors = LocalDashColors.current
    val strings = LocalStrings.current
    val loc = strings.locale()
    var off by remember { mutableIntStateOf(0) }
    var today by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { delay(60_000L); today = System.currentTimeMillis() } }
    val now = Calendar.getInstance().apply { timeInMillis = today }
    val first = (now.clone() as Calendar).apply { set(Calendar.DAY_OF_MONTH, 1); add(Calendar.MONTH, off) }
    val sunday = loc.toLanguageTag().let { it.startsWith("en-US") || it == "en" || it.startsWith("pt-BR") }
    val lead = ((first.get(Calendar.DAY_OF_WEEK) - Calendar.SUNDAY) + (if (sunday) 0 else 6)) % 7
    val days = first.getActualMaximum(Calendar.DAY_OF_MONTH)
    val weeks = (lead + days + 6) / 7
    val evDays = remember(data.calendarInfo, first.get(Calendar.MONTH), first.get(Calendar.YEAR)) {
        data.calendarInfo?.events.orEmpty().mapNotNull { ev ->
            com.example.model.ReminderTime.parse(ev.start)?.let { t -> Calendar.getInstance().apply { timeInMillis = t } }
        }.filter { it.get(Calendar.MONTH) == first.get(Calendar.MONTH) && it.get(Calendar.YEAR) == first.get(Calendar.YEAR) }
            .map { it.get(Calendar.DAY_OF_MONTH) }.toSet()
    }
    val monthName = java.text.SimpleDateFormat(if (first.get(Calendar.YEAR) == now.get(Calendar.YEAR)) "LLLL" else "LLLL yyyy", loc)
        .format(first.time).replaceFirstChar { it.titlecase(loc) }
    val wd = (0 until 7).map { i ->
        val c = Calendar.getInstance().apply { set(2024, Calendar.JANUARY, (if (sunday) 7 else 1) + i) }
        java.text.SimpleDateFormat("EEEEE", loc).format(c.time)
    }
    val ink = inkOutline(accent)
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val showHead = maxHeight.value >= 90f
        val headH = if (showHead) 24f else 0f
        val wdH = 14f
        val cellH = ((maxHeight.value - headH - wdH) / weeks).coerceAtLeast(8f)
        val daySp = (min(cellH * 0.48f, 13f) * textScale).coerceAtLeast(7f)
        Column(Modifier.fillMaxSize()) {
            if (showHead) {
                Row(Modifier.fillMaxWidth().height(headH.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("‹", color = colors.muted, fontSize = 18.sp, textAlign = TextAlign.Center,
                        modifier = Modifier.width(26.dp).clip(RoundedCornerShape(7.dp)).clickable(enabled = enabled) { off-- })
                    Text(monthName, color = colors.text, fontSize = (13.5f * textScale).sp, fontWeight = FontWeight.Bold, maxLines = 1,
                        overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
                        modifier = Modifier.weight(1f).clickable(enabled = enabled) { off = 0 })
                    Text("›", color = colors.muted, fontSize = 18.sp, textAlign = TextAlign.Center,
                        modifier = Modifier.width(26.dp).clip(RoundedCornerShape(7.dp)).clickable(enabled = enabled) { off++ })
                }
            }
            Row(Modifier.fillMaxWidth().height(wdH.dp)) {
                wd.forEach { Text(it, color = colors.muted, fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center, modifier = Modifier.weight(1f)) }
            }
            for (wk in 0 until weeks) {
                Row(Modifier.fillMaxWidth().weight(1f)) {
                    for (dc in 0 until 7) {
                        val i = wk * 7 + dc
                        val d = i - lead + 1
                        val inM = d in 1..days
                        val cal = (first.clone() as Calendar).apply { add(Calendar.DAY_OF_MONTH, d - 1) }
                        val isToday = cal.get(Calendar.YEAR) == now.get(Calendar.YEAR) && cal.get(Calendar.DAY_OF_YEAR) == now.get(Calendar.DAY_OF_YEAR)
                        Box(Modifier.weight(1f).fillMaxHeight().alpha(if (inM) 1f else 0.32f), contentAlignment = Alignment.Center) {
                            val circle = min(cellH - 2f, 26f).coerceAtLeast(10f)
                            Box(
                                Modifier.size(circle.dp).clip(CircleShape)
                                    .then(if (isToday) Modifier.background(accent) else Modifier)
                                    .then(if (isToday && ink != null) Modifier.border(1.5.dp, ink, CircleShape) else Modifier),
                                contentAlignment = Alignment.Center
                            ) {
                                Text("${cal.get(Calendar.DAY_OF_MONTH)}", color = if (isToday) onAccent(accent) else colors.text, fontSize = daySp.sp,
                                    fontWeight = if (isToday) FontWeight.Bold else FontWeight.Normal, maxLines = 1,
                                    style = TextStyle(fontFeatureSettings = "tnum"))
                            }
                            if (inM && d in evDays) {
                                Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 0.5.dp).size(4.dp).clip(CircleShape)
                                    .background(if (isToday) colors.text else accent))
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * TIMER (web widgets-extra.js TIMER): a countdown from its minutes (− + change them while stopped) or a stopwatch;
 * at zero the card turns red for a moment, with the reminders' window, a notification and a vibration.
 */
@Composable
fun TimerWidgetContent(
    widget: WidgetConfig, accent: Color, widthDp: Dp, heightDp: Dp, textScale: Float, enabled: Boolean,
    onUpdate: (TimerConfig) -> Unit, onDone: () -> Unit
) {
    val colors = LocalDashColors.current
    val strings = LocalStrings.current
    val t = widget.tmr ?: TimerConfig()
    val down = t.mode != "up"
    val run = t.run ?: TimerRun(left = t.min * 60.0)
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val running = if (down) run.end != null else run.since != null
    LaunchedEffect(running, run.end) {
        while (running) {
            now = System.currentTimeMillis()
            if (down && run.end != null && run.end <= now) { onDone(); break }
            delay(200L)
        }
        now = System.currentTimeMillis()
    }
    val secs = if (down) (if (run.end != null) (run.end - now) / 1000.0 else run.left) else run.acc + (if (run.since != null) (now - run.since) / 1000.0 else 0.0)
    val s = max(0, secs.roundToInt())
    val timeStr = if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
    val label = if (down) strings.tmrDown.replace("{n}", "${t.min}") else strings.tmrUp
    val ink = inkOutline(accent)

    fun toggle() {
        val n = System.currentTimeMillis()
        onUpdate(t.copy(run = if (down) {
            if (run.end != null) run.copy(end = null, left = max(0.0, (run.end - n) / 1000.0))
            else { val left = if (run.left <= 0) t.min * 60.0 else run.left; run.copy(end = n + (left * 1000).toLong(), left = left) }
        } else {
            if (run.since != null) run.copy(since = null, acc = run.acc + (n - run.since) / 1000.0) else run.copy(since = n)
        }))
    }
    fun reset() { onUpdate(t.copy(run = if (down) TimerRun(left = t.min * 60.0) else TimerRun())) }
    fun step(d: Int) { if (!running) { val m = (t.min + d).coerceIn(1, 600); onUpdate(t.copy(min = m, run = TimerRun(left = m * 60.0))) } }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val availW = maxWidth.value; val availH = maxHeight.value
        val compact = heightDp <= 170.dp
        val mainBtn = if (compact) 40f else 58f
        val sideBtn = if (compact) 34f else 46f
        val labelSp = 12.5f * textScale
        val timeTarget = (min(availH * 0.34f, availW * 0.2f)).coerceIn(14f, 76f) * textScale
        val showButtons = availH >= timeTarget * 1.05f + 4f + mainBtn - 1f
        val showLabel = !compact && availH >= labelSp * 1.35f + timeTarget * 1.05f + (if (showButtons) 4f + mainBtn else 0f)
        val sides = down && showButtons && availW >= mainBtn + 3 * sideBtn + 18f
        val timeSp = rememberFittedFontSize(timeStr, timeTarget, 10f, availW.dp,
            (availH - (if (showButtons) 4f + mainBtn else 0f) - (if (showLabel) labelSp * 1.35f else 0f)).coerceAtLeast(12f).dp)
        Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            if (showLabel) WebLineText(label, labelSp, colors.muted)
            Text(timeStr, style = TextStyle(color = if (running) accent.takeIf { ink == null } ?: colors.text else colors.text, fontSize = timeSp.sp,
                lineHeight = (timeSp * 1.05f).sp, lineHeightStyle = WEB_LINE, fontWeight = FontWeight.Bold, letterSpacing = (-1).sp,
                fontFeatureSettings = "tnum"), maxLines = 1, softWrap = false)
            if (showButtons) {
                Spacer(Modifier.height(4.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    @Composable
                    fun RoundBtn(icon: String, size: Float, main: Boolean, on: Boolean = true, click: () -> Unit) {
                        Box(
                            Modifier.size(size.dp).clip(CircleShape)
                                .background(if (main) accent else accent.copy(alpha = 0.16f))
                                .then(if (ink != null) Modifier.border(1.5.dp, ink, CircleShape) else Modifier)
                                .alpha(if (on) 1f else 0.4f)
                                .clickable(enabled = enabled && on) { click() },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(WebIcons.get(icon), null, tint = if (main) onAccent(accent) else if (ink != null) colors.text else accent,
                                modifier = Modifier.size(if (main) 20.dp else 17.dp))
                        }
                    }
                    if (sides) RoundBtn("minus", sideBtn, false, !running) { step(-1) }
                    RoundBtn(if (running) "pause" else "play", mainBtn, true) { toggle() }
                    if (availW >= mainBtn + sideBtn + 8f) RoundBtn("refresh", sideBtn, false) { reset() }
                    if (sides) RoundBtn("plus", sideBtn, false, !running) { step(1) }
                }
            }
        }
    }
}

/** QUEUE (web widgets-extra.js QUEUE): what plays on the PC, the media played before it, and the media keys */
@Composable
fun QueueWidgetContent(data: WidgetLiveData, accent: Color, heightDp: Dp, textScale: Float, onRunAction: (String, Double?, Boolean) -> Unit, enabled: Boolean) {
    val colors = LocalDashColors.current
    val strings = LocalStrings.current
    val m = data.mediaInfo
    val art = rememberBase64Bitmap(m?.art)
    val items = data.queueInfo?.items.orEmpty()
    val compact = heightDp <= 170.dp
    val rowSp = WebText.row(compact, textScale)
    val ink = inkOutline(accent)
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val showBtns = maxHeight.value >= 110f
        val showArt = maxHeight.value >= 80f
        Column(Modifier.fillMaxSize()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (art != null && showArt) {
                    Image(art, null, contentScale = ContentScale.Crop, modifier = Modifier.size(44.dp).clip(RoundedCornerShape(8.dp)))
                    Spacer(Modifier.width(10.dp))
                }
                Column(Modifier.weight(1f)) {
                    if (m != null) WebLineText(((if (m.playing) strings.qNow else strings.qPaused) + (if (m.app.isNotBlank()) " · ${m.app}" else "")).uppercase(),
                        11f * textScale, accent.takeIf { ink == null } ?: colors.muted, weight = FontWeight.SemiBold)
                    WebLineText(m?.title ?: strings.nothingPlaying, rowSp, colors.text, weight = FontWeight.Bold)
                    if (m != null && (m.artist.isNotBlank() || m.album.isNotBlank())) WebLineText(m.artist.ifBlank { m.album }, WebText.small(textScale), colors.muted)
                }
            }
            Box(Modifier.weight(1f).fillMaxWidth().padding(top = 6.dp)) {
                WholeLines(Modifier.fillMaxSize(), gap = 4.dp, heads = if (items.isNotEmpty()) setOf(0) else emptySet()) {
                    if (items.isNotEmpty()) WebLineText(strings.qBefore, 12f * textScale, accent.takeIf { ink == null } ?: colors.muted, weight = FontWeight.Bold)
                    items.forEach { q ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(WebIcons.get("music"), null, tint = colors.muted, modifier = Modifier.size(14.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(q.title + (if (q.artist.isNotBlank()) " · ${q.artist}" else ""), color = colors.text, fontSize = rowSp.sp, maxLines = 1,
                                overflow = TextOverflow.Ellipsis, style = TextStyle(lineHeight = (rowSp * 1.35f).sp, lineHeightStyle = WEB_LINE))
                        }
                    }
                }
            }
            if (showBtns) {
                Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically) {
                    listOf("media.prev" to "skip_previous", "media.play_pause" to (if (m?.playing == true) "pause" else "play"), "media.next" to "skip_next").forEach { (id, ic) ->
                        val main = id == "media.play_pause"
                        val has = data.actionsMap.containsKey(id)
                        Box(
                            Modifier.size(if (main) 46.dp else 38.dp).clip(CircleShape)
                                .background(if (main) accent else accent.copy(alpha = 0.16f))
                                .then(if (ink != null) Modifier.border(1.5.dp, ink, CircleShape) else Modifier)
                                .clickable(enabled = enabled && has) { onRunAction(id, null, false) },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(WebIcons.get(ic), null, tint = if (main) onAccent(accent) else if (ink != null) colors.text else accent, modifier = Modifier.size(if (main) 20.dp else 17.dp))
                        }
                    }
                }
            }
        }
    }
}

/**
 * CLIPBOARD (web widgets-extra.js CLIPBOARD): the texts last copied on the PC; a tap copies one to this phone.
 * "Send a text to the PC" opens a window with the phone's clipboard in it, to send to the PC's.
 */
@Composable
fun ClipboardWidgetContent(data: WidgetLiveData, accent: Color, heightDp: Dp, textScale: Float, enabled: Boolean, onSend: (String) -> Unit) {
    val colors = LocalDashColors.current
    val strings = LocalStrings.current
    val context = LocalContext.current
    val clip = data.clipInfo
    val compact = heightDp <= 170.dp
    val rowSp = WebText.row(compact, textScale)
    var sending by remember { mutableStateOf(false) }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val showSend = maxHeight.value >= 70f
        Column(Modifier.fillMaxSize()) {
            Box(Modifier.weight(1f).fillMaxWidth()) {
                WholeLines(Modifier.fillMaxSize(), gap = 4.dp) {
                    when {
                        clip == null -> Text(strings.clipOff, color = colors.muted, fontSize = WebText.small(textScale).sp, maxLines = 3)
                        clip.items.isEmpty() -> WebLineText(strings.clipEmpty, WebText.small(textScale), colors.muted)
                        else -> clip.items.forEach { it2 ->
                            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable(enabled = enabled) {
                                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                cm.setPrimaryClip(ClipData.newPlainText("PC", it2.text))
                                Toast.makeText(context, strings.clipCopied, Toast.LENGTH_SHORT).show()
                            }.padding(vertical = 3.dp, horizontal = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(it2.text.replace(Regex("\\s+"), " "), color = colors.text, fontSize = rowSp.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f), style = TextStyle(lineHeight = (rowSp * 1.35f).sp, lineHeightStyle = WEB_LINE))
                                Spacer(Modifier.width(8.dp))
                                Icon(WebIcons.get("copy"), null, tint = colors.muted, modifier = Modifier.size(14.dp))
                            }
                        }
                    }
                }
            }
            if (showSend) {
                Spacer(Modifier.height(6.dp))
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).border(1.dp, colors.line, RoundedCornerShape(8.dp))
                        .clickable(enabled = enabled && clip != null) { sending = true }.padding(vertical = 5.dp),
                    horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(WebIcons.get("upload"), null, tint = colors.muted, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(strings.clipSend, color = colors.muted, fontSize = (13f * textScale).sp, maxLines = 1)
                }
            }
        }
    }
    if (sending) {
        val initial = remember {
            (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).primaryClip
                ?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty()
        }
        var text by remember { mutableStateOf(initial.take(20000)) }
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { sending = false },
            containerColor = colors.card,
            title = { Text(strings.clipSend, color = colors.text, fontWeight = FontWeight.Bold) },
            text = {
                androidx.compose.material3.OutlinedTextField(value = text, onValueChange = { text = it.take(20000) }, minLines = 3, maxLines = 6,
                    label = { Text(strings.clipText) }, modifier = Modifier.fillMaxWidth())
            },
            confirmButton = {
                androidx.compose.material3.Button(onClick = { if (text.isNotEmpty()) { onSend(text); sending = false } }, enabled = text.isNotEmpty()) { Text(strings.clipGo) }
            },
            dismissButton = { androidx.compose.material3.TextButton(onClick = { sending = false }) { Text(strings.remCancel, color = colors.muted) } }
        )
    }
}

/** RECENT (web widgets-extra.js RECENT): the PC's programs (icons in a row), Quick access folders and recent files; a tap opens one there */
@Composable
fun RecentWidgetContent(widget: WidgetConfig, data: WidgetLiveData, accent: Color, heightDp: Dp, textScale: Float, enabled: Boolean, onOpen: (String, String) -> Unit) {
    val colors = LocalDashColors.current
    val strings = LocalStrings.current
    val r = data.recentInfo
    val show = widget.recShow ?: "all"
    val compact = heightDp <= 170.dp
    val rowSp = WebText.row(compact, textScale)
    if (r == null) {
        Text(strings.rcOff, color = colors.muted, fontSize = WebText.small(textScale).sp, maxLines = 4)
        return
    }
    val apps = if (show == "all" || show == "apps") r.apps else emptyList()
    val places = when (show) { "all", "folders" -> r.folders + r.files; "files" -> r.files; else -> emptyList() }
    if (apps.isEmpty() && places.isEmpty()) { WebLineText(strings.rcEmpty, WebText.small(textScale), colors.muted); return }
    val kindIcon = mapOf("folder" to "folder", "image" to "image", "video" to "videocam", "music" to "music", "doc" to "file", "code" to "code", "archive" to "archive")
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val perRow = max(1, (maxWidth.value / 64f).toInt())
        WholeLines(Modifier.fillMaxSize(), gap = 4.dp) {
            apps.chunked(perRow).take(if (places.isEmpty()) 4 else 1).forEach { rowApps ->
                Row(Modifier.fillMaxWidth()) {
                    rowApps.forEach { a ->
                        val ic = rememberBase64Bitmap(a.icon)
                        Column(Modifier.weight(1f).clip(RoundedCornerShape(10.dp)).clickable(enabled = enabled) { onOpen(a.id, a.name) }.padding(vertical = 4.dp),
                            horizontalAlignment = Alignment.CenterHorizontally) {
                            if (ic != null) Image(ic, null, modifier = Modifier.size(30.dp))
                            else Icon(WebIcons.get("apps"), null, tint = colors.muted, modifier = Modifier.size(26.dp))
                            Spacer(Modifier.height(3.dp))
                            Text(a.name, color = colors.muted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
                        }
                    }
                    repeat(perRow - rowApps.size) { Spacer(Modifier.weight(1f)) }
                }
            }
            places.forEach { x ->
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable(enabled = enabled) { onOpen(x.id, x.name) }.padding(vertical = 3.dp, horizontal = 2.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    val folder = x.kind == "folder"
                    val tone = if (folder) Color(0xFFEAB308) else accent
                    Box(Modifier.size(24.dp).clip(RoundedCornerShape(7.dp)).background(tone.copy(alpha = 0.17f)), contentAlignment = Alignment.Center) {
                        Icon(WebIcons.get(kindIcon[x.kind] ?: "file"), null, tint = if (tone == Color.Black || tone == Color.White) colors.text else tone, modifier = Modifier.size(14.dp))
                    }
                    Spacer(Modifier.width(8.dp))
                    Text(x.name, color = colors.text, fontSize = rowSp.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false),
                        style = TextStyle(lineHeight = (rowSp * 1.35f).sp, lineHeightStyle = WEB_LINE))
                    if (x.where.isNotBlank()) Text(" · ${x.where}", color = colors.muted, fontSize = rowSp.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

/**
 * SWITCHER (web widgets-extra.js SWITCHER, app.css .swt-*): the next program (Alt+Tab) in a wide button in the widget's
 * colour; under it the virtual desktops: ‹ › and which one of how many (‹ › off with a single desktop, or at the ends).
 */
@Composable
fun SwitcherWidgetContent(data: WidgetLiveData, accent: Color, heightDp: Dp, textScale: Float, onRunAction: (String, Double?, Boolean) -> Unit, enabled: Boolean) {
    val colors = LocalDashColors.current
    val strings = LocalStrings.current
    val ink = inkOutline(accent)
    val d = data.desktopsInfo
    val appAction = data.actionsMap["sys.next_app"]
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val showLabel = maxHeight.value >= 96f
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                Modifier.fillMaxWidth().weight(1f).heightIn(max = 64.dp).clip(RoundedCornerShape(14.dp)).background(accent)
                    .then(if (ink != null) Modifier.border(1.5.dp, ink, RoundedCornerShape(14.dp)) else Modifier)
                    .clickable(enabled = enabled && appAction != null) { onRunAction("sys.next_app", null, false) }
                    .padding(horizontal = 10.dp),
                horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(WebIcons.get("layers"), null, tint = onAccent(accent), modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text(appAction?.name ?: strings.swApp, color = onAccent(accent), fontWeight = FontWeight.Bold, fontSize = (14f * textScale).sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                val n = d?.count ?: 0
                val cur = d?.current ?: 0
                @Composable
                fun Nav(icon: String, id: String, on: Boolean) {
                    Box(
                        Modifier.size(40.dp).clip(CircleShape).background(accent.copy(alpha = 0.16f))
                            .then(if (ink != null) Modifier.border(1.5.dp, ink, CircleShape) else Modifier)
                            .alpha(if (on) 1f else 0.35f)
                            .clickable(enabled = enabled && on) { onRunAction(id, null, false) },
                        contentAlignment = Alignment.Center
                    ) { Icon(WebIcons.get(icon), null, tint = if (ink != null) colors.text else accent, modifier = Modifier.size(18.dp)) }
                }
                val many = d == null || n >= 2
                Nav("chev_left", "sys.desktop_prev", data.actionsMap.containsKey("sys.desktop_prev") && many && (d == null || cur > 1))
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    if (d != null) Text("$cur / $n", color = colors.text, fontWeight = FontWeight.Bold, fontSize = (16f * textScale).sp, style = TextStyle(fontFeatureSettings = "tnum"))
                    if (showLabel || d == null) WebLineText(if (d != null && n < 2) strings.swOne else strings.swDesk, 11.5f * textScale, colors.muted,
                        align = TextAlign.Center)
                }
                Nav("chev_right", "sys.desktop_next", data.actionsMap.containsKey("sys.desktop_next") && many && (d == null || cur < n))
            }
        }
    }
}

/**
 * FOOTBALL (web widgets-extra.js FOOTBALL, app.css .fb-*): tabs over the league and team chosen on the PC (Settings ›
 * Data › Football): the team's game (crests, score or kick-off, live minute in red, goals), today's games, the table
 * (the team's row kept in sight) and the next games with the last five results as coloured letters. The tab is kept here.
 */
@Composable
fun FootballWidgetContent(widget: WidgetConfig, data: WidgetLiveData, accent: Color, textScale: Float) {
    val colors = LocalDashColors.current
    val strings = LocalStrings.current
    val context = LocalContext.current
    val tabs = (widget.fbTabs ?: com.example.model.FB_TABS).ifEmpty { listOf("game") }
    val prefs = remember { context.getSharedPreferences("fbtab", Context.MODE_PRIVATE) }
    var tab by remember(widget.id, tabs) { mutableStateOf(prefs.getString(widget.id, null)?.takeIf { it in tabs } ?: widget.fbTab?.takeIf { it in tabs } ?: tabs.first()) }
    val fb = data.footballInfo
    val ink = inkOutline(accent)
    val label = mapOf("game" to strings.fbGame, "today" to strings.fbToday, "table" to strings.fbTable, "next" to strings.fbNext)
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(colors.text.copy(alpha = 0.06f)).padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            tabs.forEach { t ->
                val on = t == tab
                Box(Modifier.weight(1f).clip(RoundedCornerShape(8.dp)).background(if (on) accent else Color.Transparent)
                    .then(if (on && ink != null) Modifier.border(1.dp, ink, RoundedCornerShape(8.dp)) else Modifier)
                    .clickable { tab = t; prefs.edit().putString(widget.id, t).apply() }.padding(vertical = 5.dp), contentAlignment = Alignment.Center) {
                    Text(label[t] ?: t, color = if (on) onAccent(accent) else colors.muted, fontSize = (12f * textScale).sp, fontWeight = FontWeight.SemiBold,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        if (fb?.stale == true) Text("⚠ " + strings.fbStale, color = colors.warn, fontSize = 11.sp, maxLines = 1,
            textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (fb == null) FbEmpty(strings.fbSetup, accent)
            else when (tab) {
                "game" -> FbGameTab(fb, accent, textScale)
                "today" -> FbList(fb, fb.today.sortedWith(compareBy({ when (it.state) { "in" -> 0; "pre" -> 1; else -> 2 } }, { it.date })), accent, textScale, strings.fbNoToday)
                "table" -> FbTableTab(fb, accent, textScale)
                else -> FbNextTab(fb, accent, textScale)
            }
        }
        // the data's source, as its terms ask
        if (fb != null && fb.src.isNotBlank()) Text(strings.fbSrc.replace("{s}", fb.src), color = colors.muted.copy(alpha = 0.8f), fontSize = 10.5.sp,
            maxLines = 1, textAlign = TextAlign.End, modifier = Modifier.fillMaxWidth())
    }
}

@Composable
private fun FbEmpty(text: String, accent: Color) {
    val colors = LocalDashColors.current
    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Icon(WebIcons.get("ball"), null, tint = accent.takeIf { it != Color.Black && it != Color.White } ?: colors.muted, modifier = Modifier.size(30.dp))
        Spacer(Modifier.height(8.dp))
        Text(text, color = colors.muted, fontSize = 12.5.sp, textAlign = TextAlign.Center, maxLines = 3)
    }
}

/** an ESPN date ("2026-11-30T20:15Z") in this phone's time: the time today, else the day too */
private fun fbTime(iso: String, loc: java.util.Locale, long: Boolean): String {
    val t = runCatching {
        val fmt = java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm", java.util.Locale.US).apply { timeZone = java.util.TimeZone.getTimeZone("UTC") }
        fmt.parse(iso.take(16))
    }.getOrNull() ?: return ""
    val now = Calendar.getInstance(); val c = Calendar.getInstance().apply { time = t }
    val time = java.text.SimpleDateFormat("HH:mm", loc).format(t)
    if (now.get(Calendar.YEAR) == c.get(Calendar.YEAR) && now.get(Calendar.DAY_OF_YEAR) == c.get(Calendar.DAY_OF_YEAR)) return time
    return java.text.SimpleDateFormat(if (long) "EEE d MMM" else "dd/MM", loc).format(t) + " · " + time
}

@Composable
private fun FbCrest(s: com.example.model.FbSide, accent: Color, size: Dp) {
    val img = rememberBase64Bitmap(s.logo)
    if (img != null) Image(img, null, modifier = Modifier.size(size))
    else Box(Modifier.size(size).clip(CircleShape).background(accent.copy(alpha = 0.18f)), contentAlignment = Alignment.Center) {
        Text(s.abbr.take(3), color = accent.takeIf { it != Color.Black && it != Color.White } ?: LocalDashColors.current.text,
            fontWeight = FontWeight.ExtraBold, fontSize = 13.sp)
    }
}

@Composable
private fun FbGameTab(fb: com.example.model.FootballInfo, accent: Color, textScale: Float) {
    val colors = LocalDashColors.current
    val strings = LocalStrings.current
    val e = fb.game
    if (fb.teamId == null || e == null) { FbEmpty(if (fb.teamId == null) strings.fbNoTeam else strings.fbNoGame, accent); return }
    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        WebLineText(e.comp.ifBlank { fb.league }.uppercase(), 11.5f * textScale, colors.muted)
        Spacer(Modifier.height(6.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                FbCrest(e.home, accent, 44.dp); Spacer(Modifier.height(5.dp))
                Text(e.home.name, color = colors.text, fontSize = (13f * textScale).sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Text(if (e.state == "pre") "vs" else "${e.home.score ?: 0} - ${e.away.score ?: 0}", color = if (e.state == "pre") colors.muted else colors.text,
                fontSize = (if (e.state == "pre") 18f else 32f * textScale).sp, fontWeight = FontWeight.ExtraBold,
                style = TextStyle(fontFeatureSettings = "tnum"), modifier = Modifier.padding(horizontal = 8.dp))
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                FbCrest(e.away, accent, 44.dp); Spacer(Modifier.height(5.dp))
                Text(e.away.name, color = colors.text, fontSize = (13f * textScale).sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Spacer(Modifier.height(4.dp))
        when (e.state) {
            "in" -> Text("● ${e.clock}", color = colors.crit, fontWeight = FontWeight.Bold, fontSize = (13f * textScale).sp)
            "post" -> Text(strings.fbFt, color = colors.muted, fontWeight = FontWeight.Bold, fontSize = (13f * textScale).sp)
            else -> Text(fbTime(e.date, strings.locale(), true), color = colors.muted, fontSize = (13f * textScale).sp)
        }
        if (e.goals.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                for (home in listOf(true, false)) {
                    Column(Modifier.weight(1f), horizontalAlignment = if (home) Alignment.End else Alignment.Start) {
                        e.goals.filter { it.home == home }.forEach { g ->
                            Text("${g.player} ${g.min}" + (if (g.pen) " (P)" else "") + (if (g.og) " (AG)" else ""), color = colors.muted, fontSize = (12f * textScale).sp, maxLines = 1)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FbList(fb: com.example.model.FootballInfo, evs: List<com.example.model.FbEvent>, accent: Color, textScale: Float, empty: String) {
    val colors = LocalDashColors.current
    val strings = LocalStrings.current
    if (evs.isEmpty()) { FbEmpty(empty, accent); return }
    WholeLines(Modifier.fillMaxSize(), gap = 3.dp) {
        evs.forEach { e ->
            val mine = fb.teamId != null && (e.home.id == fb.teamId || e.away.id == fb.teamId)
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(7.dp)).background(if (mine) accent.copy(alpha = 0.14f) else Color.Transparent)
                .padding(horizontal = 4.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                val st = when (e.state) { "in" -> "● ${e.clock}"; "post" -> strings.fbFt; else -> fbTime(e.date, strings.locale(), false) }
                Text(st, color = if (e.state == "in") colors.crit else colors.muted, fontSize = (11.5f * textScale).sp, fontWeight = FontWeight.SemiBold,
                    maxLines = 1, modifier = Modifier.width(56.dp))
                Text(e.home.name, color = colors.text, fontSize = (13f * textScale).sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.End, modifier = Modifier.weight(1f))
                Text(if (e.state == "pre") "–" else "${e.home.score ?: 0}-${e.away.score ?: 0}", color = colors.text, fontWeight = FontWeight.Bold,
                    fontSize = (13f * textScale).sp, textAlign = TextAlign.Center, modifier = Modifier.width(40.dp), style = TextStyle(fontFeatureSettings = "tnum"))
                Text(e.away.name, color = colors.text, fontSize = (13f * textScale).sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun FbTableLine(rank: String, name: String, p: String, gd: String, pts: String, head: Boolean, me: Boolean, accent: Color, sp: Float) {
    val colors = LocalDashColors.current
    val c = if (head) colors.muted else colors.text
    val size = (if (head) 11f else sp).sp
    val fw = if (me) FontWeight.Bold else FontWeight.Normal
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp)).background(if (me) accent.copy(alpha = 0.16f) else Color.Transparent).padding(horizontal = 4.dp, vertical = 2.dp)) {
        Text(rank, color = c, fontSize = size, fontWeight = fw, textAlign = TextAlign.End, modifier = Modifier.width(22.dp))
        Spacer(Modifier.width(6.dp))
        Text(name, color = c, fontSize = size, fontWeight = fw, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        Text(p, color = c, fontSize = size, textAlign = TextAlign.End, modifier = Modifier.width(28.dp))
        Text(gd, color = c, fontSize = size, textAlign = TextAlign.End, modifier = Modifier.width(38.dp))
        Text(pts, color = c, fontSize = size, fontWeight = if (head) FontWeight.Normal else FontWeight.Bold, textAlign = TextAlign.End, modifier = Modifier.width(34.dp))
    }
}

@Composable
private fun FbTableTab(fb: com.example.model.FootballInfo, accent: Color, textScale: Float) {
    val strings = LocalStrings.current
    if (fb.table.isEmpty()) { FbEmpty(strings.fbNoTable, accent); return }
    val cols = strings.fbCols.split("|")
    val sp = 12.5f * textScale
    // the team's row stays in sight: the rows above it leave first when they don't all fit
    val myIdx = fb.table.indexOfFirst { it.id == fb.teamId }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val rowH = sp * 1.35f + 5f
        val fit = ((maxHeight.value - 20f) / rowH).toInt().coerceAtLeast(1)
        val from = if (myIdx >= fit) (myIdx - fit / 2).coerceIn(0, (fb.table.size - fit).coerceAtLeast(0)) else 0
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            FbTableLine("#", cols.getOrElse(0) { "" }, cols.getOrElse(1) { "" }, cols.getOrElse(2) { "" }, cols.getOrElse(3) { "" }, true, false, accent, sp)
            fb.table.drop(from).take(fit).forEach { r ->
                FbTableLine("${r.rank}", r.name, "${r.p}", (if (r.gd > 0) "+" else "") + r.gd, "${r.pts}", false, r.id == fb.teamId, accent, sp)
            }
        }
    }
}

@Composable
private fun FbNextTab(fb: com.example.model.FootballInfo, accent: Color, textScale: Float) {
    val colors = LocalDashColors.current
    val strings = LocalStrings.current
    val team = fb.teamId
    if (team == null) { FbEmpty(strings.fbNoTeam, accent); return }
    val wdl = strings.fbWdl.padEnd(3, '?')
    val ha = strings.fbHa.padEnd(2, '?')
    Column(Modifier.fillMaxSize()) {
        if (fb.last.isNotEmpty()) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(strings.fbForm, color = colors.muted, fontSize = (12f * textScale).sp)
                Spacer(Modifier.width(4.dp))
                fb.last.forEach { e ->
                    val home = e.home.id == team
                    val a = (if (home) e.home.score else e.away.score)?.toIntOrNull() ?: 0
                    val b = (if (home) e.away.score else e.home.score)?.toIntOrNull() ?: 0
                    val ch = when { a > b -> wdl[0]; a < b -> wdl[2]; else -> wdl[1] }
                    val bg = when { a > b -> Color(0xFF22C55E); a < b -> Color(0xFFEF4444); else -> Color(0xFF94A3B8) }
                    Box(Modifier.size(20.dp).clip(RoundedCornerShape(5.dp)).background(bg), contentAlignment = Alignment.Center) {
                        Text("$ch", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold)
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
        }
        WholeLines(Modifier.fillMaxWidth().weight(1f), gap = 3.dp) {
            fb.next.forEach { e ->
                val home = e.home.id == team
                val o = if (home) e.away else e.home
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(fbTime(e.date, strings.locale(), false), color = colors.muted, fontSize = (11.5f * textScale).sp, maxLines = 1, modifier = Modifier.width(92.dp))
                    Text("${o.name} (${if (home) ha[0] else ha[1]})", color = colors.text, fontSize = (13f * textScale).sp, maxLines = 1,
                        overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    if (e.comp.isNotBlank()) Text(e.comp, color = colors.muted, fontSize = 11.sp, maxLines = 1)
                }
            }
        }
    }
}
