package com.example.ui.components

import android.graphics.BitmapFactory
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import com.example.model.ReminderConfig
import com.example.i18n.locale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.i18n.LocalStrings
import com.example.model.ImageConfig
import com.example.model.ReminderTime
import com.example.model.WidgetConfig
import com.example.ui.theme.LocalDashColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.roundToInt

/**
 * REMINDER (web widgets-extra.js REMINDER, app.css .rm-list): the reminders added here on the phone, the next ones first
 * (the past ones after), each on a line with its countdown in a pill: accent colour, yellow from its notice, red when
 * due, grey once past. "+ Add reminder" under them (left out first in a low card; then a tap on the card adds one).
 * A tap on a reminder changes or deletes it, in a window with its date and time, description and advance notice.
 */
@Composable
fun ReminderWidgetContent(widget: WidgetConfig, accent: Color, heightDp: Dp, textScale: Float, callbacks: WidgetCallbacks) {
    val colors = LocalDashColors.current
    val strings = LocalStrings.current
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(widget.id) { while (true) { delay(15_000L); now = System.currentTimeMillis() } }
    var editing by remember { mutableStateOf<ReminderConfig?>(null) }
    var adding by remember { mutableStateOf(false) }
    val compact = heightDp <= 170.dp
    val rowSp = WebText.row(compact, textScale)
    val pillSp = 12f * textScale
    val items = remember(widget.rems, now) {
        widget.rems.sortedBy { ReminderTime.parse(it.at) ?: Long.MAX_VALUE }
            .map { it to ReminderTime.state(it, now) }
            .sortedBy { if (it.second == "past") 1 else 0 }
    }
    BoxWithConstraints(Modifier.fillMaxSize().clickable(enabled = callbacks.enabled) { adding = true }) {
        val showAdd = maxHeight.value >= (if (compact) 64f else 56f)
        Column(Modifier.fillMaxSize()) {
            Box(Modifier.weight(1f).fillMaxWidth()) {
                WholeLines(modifier = Modifier.fillMaxSize(), gap = if (compact) 3.dp else 2.dp, spread = if (compact) Spread.EVENLY else Spread.NONE) {
                    if (items.isEmpty()) WebLineText(strings.remEmpty, WebText.small(textScale), colors.muted)
                    items.forEach { (r, st) ->
                        val at = ReminderTime.parse(r.at)
                        val tone = when (st) { "soon" -> colors.warn; "due" -> colors.crit; "past" -> colors.muted; else -> accent }
                        Row(Modifier.fillMaxWidth().clickable(enabled = callbacks.enabled) { editing = r }, verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                r.text.ifBlank { at?.let { ReminderTime.date(it, strings) } ?: strings.remNone },
                                style = TextStyle(color = if (st == "past") colors.muted else colors.text, fontSize = rowSp.sp,
                                    fontWeight = if (st == "past") FontWeight.Normal else FontWeight.SemiBold,
                                    lineHeight = (rowSp * (if (compact) 1.25f else 1.35f)).sp, lineHeightStyle = WEB_LINE),
                                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f)
                            )
                            Spacer(Modifier.width(8.dp))
                            Box(Modifier.clip(RoundedCornerShape(50)).background(tone.copy(alpha = if (st == "past") 0.08f else 0.15f)).padding(horizontal = 8.dp, vertical = 1.dp)) {
                                Text(at?.let { ReminderTime.left(it - now, strings) } ?: "—",
                                    style = TextStyle(color = tone, fontSize = pillSp.sp, fontWeight = FontWeight.Bold, lineHeight = (pillSp * 1.35f).sp,
                                        lineHeightStyle = WEB_LINE, fontFeatureSettings = "tnum"), maxLines = 1, softWrap = false)
                            }
                        }
                    }
                }
            }
            if (showAdd) {
                Spacer(Modifier.height(6.dp))
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).border(1.dp, colors.line, RoundedCornerShape(8.dp))
                        .clickable(enabled = callbacks.enabled) { adding = true }.padding(vertical = 5.dp),
                    horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(WebIcons.get("plus"), null, tint = colors.muted, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(strings.remAdd, color = colors.muted, fontSize = (13f * textScale).sp, maxLines = 1)
                }
            }
        }
    }
    if (adding || editing != null) {
        ReminderEditDialog(
            reminder = editing,
            onDismiss = { adding = false; editing = null },
            onSave = { r ->
                val cur = editing
                callbacks.onUpdateReminders(widget.id, if (cur != null) widget.rems.map { if (it.id == cur.id) r else it } else widget.rems + r)
                adding = false; editing = null
            },
            onDelete = editing?.let { cur -> { callbacks.onUpdateReminders(widget.id, widget.rems.filterNot { it.id == cur.id }); editing = null } }
        )
    }
}

/** the window to add a reminder (null) or change one: date and time (the phone's pickers), description, advance notice */
@Composable
private fun ReminderEditDialog(reminder: ReminderConfig?, onDismiss: () -> Unit, onSave: (ReminderConfig) -> Unit, onDelete: (() -> Unit)?) {
    val colors = LocalDashColors.current
    val strings = LocalStrings.current
    val context = LocalContext.current
    val start = remember(reminder) {
        java.util.Calendar.getInstance().apply {
            val t = reminder?.let { ReminderTime.parse(it.at) }
            if (t != null) timeInMillis = t else { add(java.util.Calendar.DAY_OF_YEAR, 1); set(java.util.Calendar.HOUR_OF_DAY, 9); set(java.util.Calendar.MINUTE, 0) }
        }
    }
    var cal by remember(reminder) { mutableStateOf(start.timeInMillis) }
    var text by remember(reminder) { mutableStateOf(reminder?.text.orEmpty()) }
    var before by remember(reminder) { mutableIntStateOf(reminder?.before ?: 1440) }
    var menu by remember { mutableStateOf(false) }
    val opts = listOf(0, 15, 60, 180, 1440, 2880, 10080)
    val label = { m: Int ->
        when {
            m == 0 -> strings.remB0
            m < 60 -> strings.remBm.replace("{n}", "$m")
            m < 1440 -> strings.remBh.replace("{n}", "${m / 60}")
            m < 10080 -> strings.remBd.replace("{n}", "${m / 1440}")
            else -> strings.remBw.replace("{n}", "${m / 10080}")
        }
    }
    val isoFormatter = remember { java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm", java.util.Locale.US) }
    val timeFormatter = remember { java.text.SimpleDateFormat("HH:mm", java.util.Locale.US) }
    val dateFormatter = remember(strings) { java.text.DateFormat.getDateInstance(java.text.DateFormat.MEDIUM, strings.locale()) }
    val iso = { t: Long -> isoFormatter.format(java.util.Date(t)) }
    // its own window (not AlertDialog): wider, it scrolls, and lying down (landscape) the date and time sit on the left
    // and the description and notice on the right, so it fits a low screen
    val landscape = androidx.compose.ui.platform.LocalConfiguration.current.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
    val whenPart: @Composable () -> Unit = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(strings.remAt, color = colors.muted, fontSize = 13.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val c = java.util.Calendar.getInstance().apply { timeInMillis = cal }
                androidx.compose.material3.OutlinedButton(onClick = {
                    android.app.DatePickerDialog(context, { _, y, mo, d ->
                        cal = java.util.Calendar.getInstance().apply { timeInMillis = cal; set(y, mo, d) }.timeInMillis
                    }, c.get(java.util.Calendar.YEAR), c.get(java.util.Calendar.MONTH), c.get(java.util.Calendar.DAY_OF_MONTH)).show()
                }, modifier = Modifier.weight(1.4f)) { Text(dateFormatter.format(java.util.Date(cal)), color = colors.text, maxLines = 1) }
                androidx.compose.material3.OutlinedButton(onClick = {
                    android.app.TimePickerDialog(context, { _, h, mi ->
                        cal = java.util.Calendar.getInstance().apply { timeInMillis = cal; set(java.util.Calendar.HOUR_OF_DAY, h); set(java.util.Calendar.MINUTE, mi) }.timeInMillis
                    }, c.get(java.util.Calendar.HOUR_OF_DAY), c.get(java.util.Calendar.MINUTE), true).show()
                }, modifier = Modifier.weight(1f)) { Text(timeFormatter.format(java.util.Date(cal)), color = colors.text, maxLines = 1) }
            }
            Text(strings.remBefore, color = colors.muted, fontSize = 13.sp)
            Box {
                androidx.compose.material3.OutlinedButton(onClick = { menu = true }, modifier = Modifier.fillMaxWidth()) { Text(label(before), color = colors.text) }
                androidx.compose.material3.DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    opts.forEach { m -> androidx.compose.material3.DropdownMenuItem(text = { Text(label(m)) }, onClick = { before = m; menu = false }) }
                }
            }
        }
    }
    val textPart: @Composable () -> Unit = {
        androidx.compose.material3.OutlinedTextField(value = text, onValueChange = { text = it.take(200) }, singleLine = !landscape,
            minLines = if (landscape) 3 else 1, maxLines = if (landscape) 4 else 1,
            label = { Text(strings.remText) }, modifier = Modifier.fillMaxWidth())
    }
    androidx.compose.ui.window.Dialog(onDismissRequest = onDismiss, properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) {
        androidx.compose.material3.Surface(
            shape = RoundedCornerShape(24.dp), color = colors.card,
            modifier = Modifier.padding(16.dp).widthIn(max = if (landscape) 640.dp else 420.dp).fillMaxWidth()
        ) {
            Column(Modifier.verticalScroll(androidx.compose.foundation.rememberScrollState()).padding(horizontal = 22.dp, vertical = if (landscape) 16.dp else 22.dp),
                verticalArrangement = Arrangement.spacedBy(if (landscape) 10.dp else 14.dp)) {
                Text(if (reminder == null) strings.remNew else strings.remEdit, color = colors.text, fontWeight = FontWeight.Bold, fontSize = 20.sp)
                if (landscape) {
                    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        Box(Modifier.weight(1f)) { whenPart() }
                        Column(Modifier.weight(1f).padding(top = 6.dp)) { textPart() }
                    }
                } else {
                    textPart(); whenPart()
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    if (onDelete != null) androidx.compose.material3.TextButton(onClick = onDelete) { Text(strings.remDelete, color = colors.crit) }
                    Spacer(Modifier.weight(1f))
                    androidx.compose.material3.TextButton(onClick = onDismiss) { Text(strings.remCancel, color = colors.muted) }
                    Spacer(Modifier.width(4.dp))
                    androidx.compose.material3.Button(onClick = {
                        onSave((reminder ?: ReminderConfig()).copy(at = iso(cal), text = text.trim(), before = before))
                    }) { Text(strings.remSave) }
                }
            }
        }
    }
}

/**
 * IMAGE (web widgets-extra.js IMAGE, app.css .img): the PC's pictures (asked by id and kept on the phone), one after
 * the other every few seconds with a fade or a slide, filling the card (cover), whole (contain) or stretched (fill).
 * A tap pauses or plays, the animated GIFs too (a pause sign in the corner). Rounded corners, a faint background.
 */
@Composable
fun ImageWidgetContent(widget: WidgetConfig, data: WidgetLiveData, callbacks: WidgetCallbacks, textScale: Float) {
    val colors = LocalDashColors.current
    val strings = LocalStrings.current
    val g = widget.img ?: ImageConfig()
    val ready = g.ids.filter { it in data.mediaReady }
    LaunchedEffect(g.ids, data.mediaReady) {
        val missing = g.ids.filter { it !in data.mediaReady }
        if (missing.isNotEmpty()) callbacks.onNeedMedia(missing)
    }
    var paused by remember(widget.id, g.play) { mutableStateOf(!g.play) }
    var cur by remember(widget.id) { mutableIntStateOf(0) }
    // the pictures decoded beforehand (kept in PictureCache): the next one is ready when its transition starts, so it
    // moves in with it (decoded only then, it appeared after the transition, which seemed not to happen)
    var decoded by remember(widget.id) { mutableIntStateOf(0) }
    LaunchedEffect(ready) {
        for (rid in ready) {
            val f = callbacks.mediaFile(rid) ?: continue
            if (PictureCache.peek(f) == null) { withContext(Dispatchers.IO) { PictureCache.load(f) }; decoded++ }
        }
    }
    LaunchedEffect(paused, ready.size, g.every) {
        while (!paused && ready.size > 1) {
            delay(g.every.coerceAtLeast(2) * 1000L)
            cur = (cur + 1) % ready.size
        }
    }
    // (the card's bottom padding is not taken: the picture sits in the middle, the same space all round, as on the web)
    Box(
        Modifier.fillMaxSize().padding(bottom = LocalCardSlack.current).clip(RoundedCornerShape(10.dp)).background(colors.text.copy(alpha = 0.05f))
            .clickable(enabled = ready.isNotEmpty()) { paused = !paused }
    ) {
        if (ready.isEmpty()) {
            Column(Modifier.fillMaxSize().padding(6.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                Icon(WebIcons.get("image"), null, tint = colors.accent.copy(alpha = 0.8f), modifier = Modifier.size(30.dp))
                Spacer(Modifier.height(6.dp))
                Text(if (g.ids.isEmpty()) strings.imgNone else strings.imgLoading, color = colors.muted, fontSize = (12.5f * textScale).sp,
                    textAlign = TextAlign.Center, maxLines = 3, overflow = TextOverflow.Ellipsis)
            }
        } else {
            val id = ready[cur.coerceIn(0, ready.lastIndex)]
            val animate = !paused && g.gif
            decoded                                             // (drawn again once a picture is decoded)
            // the transition, timed by the clock here: Compose's animations follow the phone's "animation scale", and
            // with animations off (a common choice on a dashboard phone) the picture just changed, with no transition
            var shown by remember(widget.id) { mutableStateOf(id) }
            var leaving by remember(widget.id) { mutableStateOf<String?>(null) }
            var prog by remember(widget.id) { mutableFloatStateOf(1f) }
            LaunchedEffect(id) {
                val old = shown
                shown = id
                if (old == id || g.fx == "none") { leaving = null; prog = 1f; return@LaunchedEffect }
                leaving = old; prog = 0f
                val t0 = System.nanoTime()
                while (prog < 1f) {
                    withFrameNanos { }
                    prog = ((System.nanoTime() - t0) / 700_000_000f).coerceIn(0f, 1f)
                }
                leaving = null
            }
            val e = FastOutSlowInEasing.transform(prog)
            // one call site for both pictures, keyed by id: the one leaving is the same composition it was while shown
            // (re-made, a GIF was blank for a frame: a flash); the new one is drawn over it, and the old one stays
            // opaque under it (two half-transparent pictures let the card's dark background through: a dark flash)
            val layers = listOfNotNull(leaving, shown).distinct()
            for (lid in layers) {
                key(lid) {
                    val out = leaving != null && lid == leaving
                    Box(Modifier.fillMaxSize().graphicsLayer {
                        if (leaving == null) return@graphicsLayer
                        if (out) when (g.fx) {
                            "slide" -> translationX = -size.width * e
                            "up" -> translationY = -size.height * e
                            "zoom" -> { val k = 1f - 0.12f * e; scaleX = k; scaleY = k; if (g.fit == "contain") alpha = 1f - e }
                            else -> if (g.fit == "contain") alpha = 1f - e
                        } else when (g.fx) {
                            "slide" -> translationX = size.width * (1f - e)
                            "up" -> translationY = size.height * (1f - e)
                            "zoom" -> { val k = 1.18f - 0.18f * e; scaleX = k; scaleY = k; alpha = e }
                            else -> alpha = e
                        }
                    }) { MediaPicture(callbacks.mediaFile(lid), g.fit, animate && !out) }
                }
            }
            if (paused) {
                Box(
                    Modifier.align(Alignment.BottomEnd).padding(8.dp).size(28.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.55f)),
                    contentAlignment = Alignment.Center
                ) { Icon(WebIcons.get("pause"), null, tint = Color.White, modifier = Modifier.size(15.dp)) }
            }
        }
    }
}

/** one picture (decoded beforehand into PictureCache, or here off the main thread); an animated GIF plays while [animate] */
@Suppress("DEPRECATION")
@Composable
private fun MediaPicture(file: File?, fit: String, animate: Boolean) {
    val pic by produceState(file?.let { PictureCache.peek(it) }, file) {
        if (value == null && file != null) value = withContext(Dispatchers.IO) { PictureCache.load(file) }
    }
    when (val p = pic) {
        // a GIF: its frames drawn into a bitmap of ours, scaled as any picture (the system's animated drawable is drawn
        // apart from the layout, and didn't fill or stretch the card as asked)
        is android.graphics.Movie -> GifPicture(p, fit, animate)
        is androidx.compose.ui.graphics.ImageBitmap -> Image(
            bitmap = p, contentDescription = null, modifier = Modifier.fillMaxSize(),
            contentScale = when (fit) { "contain" -> ContentScale.Fit; "fill" -> ContentScale.FillBounds; else -> ContentScale.Crop },
            filterQuality = androidx.compose.ui.graphics.FilterQuality.Medium
        )
        else -> Box(Modifier.fillMaxSize())
    }
}

/** the decoded pictures, by file (and its date), up to ~64 MB: a still one as a bitmap, a GIF as its Movie */
@Suppress("DEPRECATION")
private object PictureCache {
    private val cache = object : android.util.LruCache<String, Any>(64 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Any): Int = when (value) {
            is androidx.compose.ui.graphics.ImageBitmap -> value.width * value.height * 4
            is android.graphics.Movie -> value.width() * value.height() * 4 * 2
            else -> 1
        }.coerceAtLeast(1)
    }
    private fun key(f: File) = f.path + "@" + f.lastModified()
    fun peek(f: File): Any? = cache.get(key(f))
    fun load(f: File): Any? {
        cache.get(key(f))?.let { return it }
        val v: Any? = try {
            if (f.name.endsWith(".gif")) android.graphics.Movie.decodeFile(f.path)?.takeIf { it.width() > 0 && it.height() > 0 }
                ?: decodeBitmap(f)
            else decodeBitmap(f)
        } catch (_: Throwable) { null }
        if (v != null) cache.put(key(f), v)
        return v
    }
    private fun decodeBitmap(f: File): androidx.compose.ui.graphics.ImageBitmap? {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(f.path, o)
        var sample = 1
        while (maxOf(o.outWidth, o.outHeight) / sample > 2200) sample *= 2
        return BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = sample })?.asImageBitmap()
    }
}

/** an animated GIF: android.graphics.Movie draws each frame (disposal and all) into a bitmap, which is drawn filling
 *  the card (cover), whole (contain) or stretched (fill); paused (or its animation off), the frame of the moment stays */
@Suppress("DEPRECATION")
@Composable
private fun GifPicture(m: android.graphics.Movie, fit: String, animate: Boolean) {
    val w = m.width().coerceAtLeast(1); val h = m.height().coerceAtLeast(1)
    // (its first frame drawn at once: a new picture is never an empty bitmap for a frame)
    val bmp = remember(m) {
        android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888).also { b ->
            try { m.setTime(0); m.draw(android.graphics.Canvas(b), 0f, 0f) } catch (_: Exception) { }
        }
    }
    val img = remember(bmp) { bmp.asImageBitmap() }
    var frame by remember(m) { mutableIntStateOf(0) }
    val started = remember(m) { android.os.SystemClock.uptimeMillis() }
    LaunchedEffect(m, animate) {
        val c = android.graphics.Canvas(bmp)
        val dur = m.duration().takeIf { it > 0 } ?: 1000
        while (true) {
            m.setTime(((android.os.SystemClock.uptimeMillis() - started) % dur).toInt())
            bmp.eraseColor(0)
            m.draw(c, 0f, 0f)
            frame++
            if (!animate) break
            delay(25L)
        }
    }
    androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
        frame                                   // (drawn again on each frame)
        val iw = w.toFloat(); val ih = h.toFloat()
        val s = when (fit) { "contain" -> minOf(size.width / iw, size.height / ih); else -> maxOf(size.width / iw, size.height / ih) }
        val dw = if (fit == "fill") size.width else iw * s
        val dh = if (fit == "fill") size.height else ih * s
        drawImage(img, srcOffset = androidx.compose.ui.unit.IntOffset.Zero, srcSize = androidx.compose.ui.unit.IntSize(w, h),
            dstOffset = androidx.compose.ui.unit.IntOffset(((size.width - dw) / 2f).roundToInt(), ((size.height - dh) / 2f).roundToInt()),
            dstSize = androidx.compose.ui.unit.IntSize(dw.roundToInt().coerceAtLeast(1), dh.roundToInt().coerceAtLeast(1)),
            filterQuality = androidx.compose.ui.graphics.FilterQuality.Medium)
    }
}
