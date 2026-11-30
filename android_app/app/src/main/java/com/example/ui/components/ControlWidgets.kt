package com.example.ui.components

import android.graphics.BitmapFactory
import android.util.Base64
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.rounded.SportsEsports
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.i18n.LocalStrings
import com.example.model.GameInfo
import com.example.model.MediaInfo
import com.example.model.WidgetConfig
import com.example.ui.theme.LocalDashColors
import com.example.util.clampTo
import kotlinx.coroutines.delay
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

@Composable
fun rememberBase64Bitmap(raw: String?): ImageBitmap? = remember(raw) {
    if (raw.isNullOrBlank()) return@remember null
    try {
        val pure = raw.substringAfter(",", raw)
        val bytes = Base64.decode(pure, Base64.DEFAULT)
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
    } catch (_: Exception) {
        null
    }
}

/**
 * BUTTON widget (web 1:1 + universal size fitting):
 * - No header; sits inside the Density-scaled DashboardCard
 * - Switches to compact horizontal layout on ultra-short rows so icon & label never clip.
 */
@Composable
fun ButtonWidgetCard(
    widget: WidgetConfig,
    data: WidgetLiveData,
    accent: Color,
    widthDp: Dp,
    heightDp: Dp,
    textScale: Float,
    reduceMotion: Boolean,
    onTriggerAction: (String, Double?, Boolean) -> Unit,
    enabled: Boolean = true,
    modifier: Modifier = Modifier
) {
    // the web (widgets.js BUTTON, app.css .w[data-type=BUTTON] .act): no header; the whole card is the button, its
    // icon in a tinted box (34 dp, 9 dp around it, never wider than the card allows) over its name (13 sp, at most two
    // lines, only whole lines). A low, wide card (h ≤ 88, w ≥ 2.2 h) puts the name beside the icon.
    val colors = LocalDashColors.current
    val actionId = widget.actions.firstOrNull()
    val action = actionId?.let { data.actionsMap[it] }
    val stateVal = action?.state?.let { data.sensorValues[it] }
    val isActive = stateVal != null && stateVal != 0.0

    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && !reduceMotion) 0.95f else 1f,
        animationSpec = tween(150),
        label = "btn_scale"
    )

    val label = action?.name?.takeIf { it.isNotBlank() } ?: widget.title?.takeIf { it.isNotBlank() } ?: actionId ?: "Action"
    val macroBitmap = rememberBase64Bitmap(action?.image)
    val metrics = remember(widthDp, heightDp) { CardLayoutMetrics.compute(widthDp, heightDp) }
    val lowWide = metrics.innerHDp <= 88f && metrics.innerWDp >= 2.2f * metrics.innerHDp

    DashboardCard(
        accentColor = accent,
        modifier = modifier.scale(scale),
        widthDp = widthDp,
        heightDp = heightDp,
        showHeader = false,
        reduceMotion = reduceMotion
    ) {
        val slack = LocalCardSlack.current
        BoxWithConstraints(modifier = Modifier.fillMaxSize().padding(bottom = slack)) {
            val cw = (maxWidth.value - 12f).coerceAtLeast(4f)    // the button's 6 dp padding
            val ch = (maxHeight.value - 12f).coerceAtLeast(4f)
            val tileShape = RoundedCornerShape(14.dp)
            val badgeBgAlpha = when {
                pressed -> 0.34f
                isActive -> 0.30f
                else -> 0.16f
            }
            // (beside its name the icon follows the width only, as the web: in a very low card it may overflow, centred)
            val iconDp = (if (lowWide) min(34f, cw - 18f) else minOf(34f, cw - 18f, ch - 18f)).coerceAtLeast(8f)
            val boxDp = iconDp + 18f
            val labelSp = 13f * textScale
            val lineDp = labelSp * 1.15f
            // the whole lines the name has room for (the button's padding may take them): at most two
            val most = if (label.trim().contains(' ')) 2 else 1     // (one word is never broken over two lines)
            val lines = if (lowWide) min(most, ((ch + 12f + 1f) / lineDp).toInt()) else min(most, ((ch + 12f - boxDp - 8f + 1f) / lineDp).toInt())

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clip(tileShape)
                    .then(
                        if (isActive) Modifier.background(accent.copy(alpha = 0.30f)).border(1.dp, accent.copy(alpha = 0.60f), tileShape)
                        else Modifier
                    )
                    .clickable(
                        interactionSource = interactionSource,
                        indication = androidx.compose.material3.ripple(color = accent),
                        enabled = enabled && actionId != null
                    ) { if (enabled && actionId != null) onTriggerAction(actionId, null, false) }
                    .padding(6.dp),
                contentAlignment = Alignment.Center
            ) {
                val badge = @Composable {
                    if (macroBitmap != null) {
                        Image(bitmap = macroBitmap, contentDescription = label, contentScale = ContentScale.Fit, modifier = Modifier.size(30.dp))
                    } else {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(16.dp))
                                .background(accent.copy(alpha = badgeBgAlpha))
                                .padding(9.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Formatters.actionIcon(action?.icon),
                                contentDescription = label,
                                tint = if (isActive) colors.text else accent,
                                modifier = Modifier.size(iconDp.dp)
                            )
                        }
                    }
                }
                val text = @Composable { align: TextAlign, mod: Modifier ->
                    Text(
                        text = label,
                        style = TextStyle(color = colors.text, fontSize = labelSp.sp, fontWeight = FontWeight.SemiBold,
                            lineHeight = lineDp.sp, lineHeightStyle = WEB_LINE, textAlign = align),
                        maxLines = lines,
                        overflow = TextOverflow.Ellipsis,
                        modifier = mod
                    )
                }
                if (lowWide) {
                    Row(modifier = Modifier.wrapContentHeight(unbounded = true), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
                        badge()
                        if (lines >= 1) {
                            Spacer(Modifier.width(10.dp))
                            text(TextAlign.Start, Modifier.weight(1f, fill = false))
                        }
                    }
                } else {
                    Column(modifier = Modifier.wrapContentHeight(unbounded = true), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                        badge()
                        if (lines >= 1) {
                            Spacer(Modifier.height(8.dp))
                            text(TextAlign.Center, Modifier)
                        }
                    }
                }
            }
        }
    }
}

/**
 * Slider (web 1:1):
 * - 8 dp track filled with widget color up to value, then track color (text at 8%)
 * - Thumb: 22 dp white circle with shadow + 4 dp halo of widget color at 35% (scales down on ultra-short rows)
 */
@Composable
fun HaloSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit,
    accent: Color,
    enabled: Boolean = true,
    sliderHeight: Dp = 36.dp,
    thumbCore: Dp = 22.dp,
    haloPad: Dp = 4.dp,
    trackHeight: Dp = 8.dp,
    modifier: Modifier = Modifier
) {
    val colors = LocalDashColors.current
    var trackWidthPx by remember { mutableIntStateOf(1) }
    val clamped = value.clampTo(0f, 1f)
    val latestOnChange by rememberUpdatedState(onValueChange)
    val latestOnFinish by rememberUpdatedState(onValueChangeFinished)
    val latestEnabled by rememberUpdatedState(enabled)

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(sliderHeight)
            .onSizeChanged { trackWidthPx = it.width.coerceAtLeast(1) }
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                detectTapGestures { offset ->
                    if (!latestEnabled) return@detectTapGestures
                    val f = (offset.x / trackWidthPx.toFloat()).clampTo(0f, 1f)
                    latestOnChange(f)
                    latestOnFinish()
                }
            }
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                detectHorizontalDragGestures(
                    onDragEnd = { if (latestEnabled) latestOnFinish() },
                    onDragCancel = { if (latestEnabled) latestOnFinish() }
                ) { change, _ ->
                    if (!latestEnabled) return@detectHorizontalDragGestures
                    change.consume()
                    val f = (change.position.x / trackWidthPx.toFloat()).clampTo(0f, 1f)
                    latestOnChange(f)
                }
            },
        contentAlignment = Alignment.CenterStart
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(trackHeight)
                .drawBehind {
                    val r = size.height / 2f
                    val corner = CornerRadius(r, r)
                    drawRoundRect(
                        color = colors.text.copy(alpha = 0.08f),
                        cornerRadius = corner
                    )
                    if (clamped > 0.005f && size.width > 1f) {
                        val fillW = (size.width * clamped).coerceAtLeast(min(size.height, size.width))
                        drawRoundRect(
                            color = accent,
                            size = Size(fillW, size.height),
                            cornerRadius = corner
                        )
                    }
                }
        )
        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            val haloTotal = (thumbCore + haloPad * 2).coerceAtMost(maxWidth)
            val effectiveThumb = thumbCore.coerceAtMost(haloTotal)
            val travel = (maxWidth - haloTotal).coerceAtLeast(0.dp)
            Box(
                modifier = Modifier
                    .offset(x = travel * clamped)
                    .size(haloTotal)
                    .clip(CircleShape)
                    .background(accent.copy(alpha = 0.35f)),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .size(effectiveThumb)
                        .drawBehind {
                            // the thumb's shadow (0 2px 8px, black 35%): soft rings, not a blur filter (it flickers as it moves)
                            val c = Offset(size.width / 2f, size.height / 2f + 1.5.dp.toPx())
                            val blur = 3.dp.toPx()
                            for (i in 3 downTo 1) {
                                drawCircle(Color.Black.copy(alpha = 0.10f), radius = size.minDimension / 2f + blur * (i - 1) / 3f, center = c)
                            }
                        }
                        .clip(CircleShape)
                        .background(Color.White)
                )
            }
        }
    }
}

/**
 * SLIDER widget:
 * - Drop order: header (handled by DashboardCard when body < 40 dp)
 * - Value never clips; switches to horizontal value + track on ultra-short rows (< 46 dp).
 */
@Composable
fun SliderWidgetContent(
    widget: WidgetConfig,
    data: WidgetLiveData,
    accent: Color,
    widthDp: Dp,
    heightDp: Dp,
    textScale: Float,
    onTriggerAction: (String, Double?, Boolean) -> Unit,
    enabled: Boolean = true
) {
    // the web (widgets.js SLIDER, app.css .big / input[type=range]): the value, the .big size of the card
    // (clamp(14, min(h × .26, w × .17), 76)) with its unit (muted, .42 em, at least 11), over a 28 dp slider
    // (8 dp track, 22 dp thumb with a 4 dp ring), the two centred in the card
    val colors = LocalDashColors.current
    val actionId = widget.actions.firstOrNull() ?: "volume.set"
    val action = data.actionsMap[actionId]
    val minV = action?.param?.min ?: 0.0
    val maxV = action?.param?.max ?: 100.0
    val unit = action?.param?.unit ?: "%"
    val stateVal = action?.state?.let { data.sensorValues[it] } ?: data.sensorValues["audio.volume"]

    var dragging by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableFloatStateOf(0.5f) }
    val remoteFraction = if (stateVal != null && maxV > minV) ((stateVal - minV) / (maxV - minV)).toFloat().clampTo(0f, 1f) else 0f
    val displayedFraction = if (dragging) dragFraction else remoteFraction
    val valueText = if (action == null && stateVal == null) "—" else "${(minV + displayedFraction * (maxV - minV)).roundToInt()}"
    val metrics = remember(widthDp, heightDp) { CardLayoutMetrics.compute(widthDp, heightDp) }
    val slack = LocalCardSlack.current

    BoxWithConstraints(modifier = Modifier.fillMaxSize().padding(bottom = slack), contentAlignment = Alignment.Center) {
        val availW = maxWidth.value.coerceAtLeast(12f)
        val availH = maxHeight.value.coerceAtLeast(12f)
        val target = min(metrics.innerHDp * 0.26f, metrics.innerWDp * 0.17f).clampTo(14f, 76f) * textScale
        val numSp = rememberFittedFontSize(
            text = valueText, targetSp = target, minSp = 9f,
            maxWidthDp = (availW * 0.8f).dp, maxHeightDp = (availH + slack.value - 28f).coerceAtLeast(10f).dp,
            fontWeight = FontWeight.Bold, letterSpacingSp = -1f
        )
        val unitSp = max(numSp * 0.42f, 11f * textScale)
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.Center) {
                Text(
                    text = valueText,
                    style = TextStyle(color = colors.text, fontSize = numSp.sp, fontWeight = FontWeight.Bold, letterSpacing = (-1).sp,
                        lineHeight = (numSp * 1.1f).sp, lineHeightStyle = WEB_LINE, fontFeatureSettings = "tnum"),
                    maxLines = 1, softWrap = false, modifier = Modifier.alignByBaseline()
                )
                if (unit.isNotEmpty()) {
                    Text(
                        text = unit,
                        style = TextStyle(color = colors.muted, fontSize = unitSp.sp, fontWeight = FontWeight.SemiBold),
                        maxLines = 1, softWrap = false, modifier = Modifier.padding(start = 4.dp).alignByBaseline()
                    )
                }
            }
            HaloSlider(
                value = displayedFraction,
                onValueChange = { f ->
                    dragging = true
                    dragFraction = f
                    onTriggerAction(actionId, (minV + f * (maxV - minV)).roundToInt().toDouble(), true)
                },
                onValueChangeFinished = {
                    onTriggerAction(actionId, (minV + dragFraction * (maxV - minV)).roundToInt().toDouble(), false)
                    dragging = false
                },
                accent = accent,
                enabled = enabled && action != null,
                sliderHeight = 28.dp
            )
        }
    }
}

/**
 * MEDIA widget (web 1:1 + crash-proof safe clamps):
 * - Drop order: volume slider -> header (handled by DashboardCard)
 * - On narrow cards, drops buttons from the end (Mute, then Prev/Next), keeping Play/Pause.
 */
@Composable
fun MediaWidgetContent(
    data: WidgetLiveData,
    accent: Color,
    widthDp: Dp,
    heightDp: Dp,
    textScale: Float,
    reduceMotion: Boolean,
    onTriggerAction: (String, Double?, Boolean) -> Unit,
    enabled: Boolean = true
) {
    // the web (widgets.js MEDIA, app.css .media): previous, play/pause, next and mute as round buttons (with their
    // names when the card is neither low nor narrow), then the volume slider (28 dp), which leaves first
    val muted = (data.sensorValues["audio.mute"] ?: 0.0) != 0.0
    val vol = data.sensorValues["audio.volume"]
    var dragging by remember { mutableStateOf(false) }
    var dragFrac by remember { mutableFloatStateOf(((vol ?: 50.0) / 100.0).toFloat()) }
    val metrics = remember(widthDp, heightDp) { CardLayoutMetrics.compute(widthDp, heightDp) }
    val slack = LocalCardSlack.current

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val availW = maxWidth.value.coerceAtLeast(16f)
        val availH = maxHeight.value.coerceAtLeast(16f)      // (the content box and the slack under it)
        val sz = webMediaSizes(availW, metrics.isCompact, 4)
        val hasVolume = data.actionsMap.containsKey("volume.set")
        val showSlider = hasVolume && !metrics.isCompact && sz.main + 28f <= availH + 1f
        val f = min(1f, (availH - if (showSlider) 28f else 0f) / sz.main)    // never taller than the room
        val labels = !metrics.isCompact && !metrics.isNarrow
        Column(modifier = Modifier.fillMaxSize().padding(bottom = if (showSlider) slack else 0.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth().weight(1f),
                horizontalArrangement = Arrangement.spacedBy(sz.gap.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // (too narrow: mute leaves first, then next, then previous; play/pause stays)
                val ids = when (sz.count) {
                    4 -> listOf("media.prev", "media.play_pause", "media.next", "volume.mute")
                    3 -> listOf("media.prev", "media.play_pause", "media.next")
                    2 -> listOf("media.prev", "media.play_pause")
                    else -> listOf("media.play_pause")
                }
                for (id in ids) {
                    val main = id == "media.play_pause"
                    WebActButton(
                        sizeDp = (if (main) sz.main else sz.side) * f,
                        main = main,
                        on = id == "volume.mute" && muted,
                        icon = mediaActionIcon(data, id, MEDIA_FALLBACK_ICON[id] ?: "bolt"),
                        label = if (labels) data.actionsMap[id]?.name else null,
                        accent = accent,
                        textScale = textScale,
                        enabled = enabled,
                        reduceMotion = reduceMotion,
                        onClick = { onTriggerAction(id, null, false) }
                    )
                }
            }
            if (showSlider) {
                val shown = if (dragging) dragFrac else ((vol ?: 0.0) / 100.0).toFloat().clampTo(0f, 1f)
                HaloSlider(
                    value = shown,
                    onValueChange = { v ->
                        dragging = true
                        dragFrac = v
                        onTriggerAction("volume.set", (v * 100f).roundToInt().toDouble(), true)
                    },
                    onValueChangeFinished = {
                        onTriggerAction("volume.set", (dragFrac * 100f).roundToInt().toDouble(), false)
                        dragging = false
                    },
                    accent = accent,
                    enabled = enabled,
                    sliderHeight = 28.dp
                )
            }
        }
    }
}

internal val MEDIA_FALLBACK_ICON = mapOf("media.prev" to "skip_previous", "media.play_pause" to "play_pause", "media.next" to "skip_next", "volume.mute" to "volume_off")

/** the web's row of round buttons (.media): play/pause 70 dp, the others 58 (44 / 36 in a low card), 5 % apart
 *  (4–14 dp); too narrow, they all shrink alike (to 18 dp at least), then the others leave from the end */
internal data class WebMediaSizes(val main: Float, val side: Float, val gap: Float, val count: Int)

internal fun webMediaSizes(availW: Float, compact: Boolean, buttons: Int): WebMediaSizes {
    val gap = (availW * 0.05f).clampTo(4f, 14f)
    val baseMain = if (compact) 44f else 70f
    val baseSide = if (compact) 36f else 58f
    var n = buttons
    while (n > 1 && (n - 1) * (18f + gap) + 18f > availW) n--     // all at their smallest (18 dp) and still too wide
    val sides = n - 1
    val f = min(1f, (availW - sides * gap) / (baseMain + sides * baseSide))
    val side = max(18f, baseSide * f)
    val main = if (sides == 0) min(baseMain, availW)
        else if (baseSide * f >= 18f) baseMain * f else max(18f, min(baseMain, availW - sides * (side + gap)))
    return WebMediaSizes(main, side, gap, n)
}

/** a round button of the web's .media row: its icon (26 dp, smaller in a small button) over its name when it has room */
@Composable
internal fun WebActButton(
    sizeDp: Float,
    main: Boolean,
    on: Boolean,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String?,
    accent: Color,
    textScale: Float,
    enabled: Boolean,
    reduceMotion: Boolean,
    onClick: () -> Unit
) {
    val colors = LocalDashColors.current
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed && !reduceMotion) 0.95f else 1f, tween(150), label = "act_scale")
    val size = sizeDp.coerceAtLeast(8f)
    val iconDp = min(26f, size)   // (the web's icon stays 26 dp in a smaller button: the glyph has room around it)
    val labelSp = 12f * textScale
    val lineDp = labelSp * 1.15f
    // (the 6 dp padding may take them; one word is never broken over two lines: one line, "…")
    val lines = if (label.isNullOrBlank()) 0 else min(if (label.trim().contains(' ')) 2 else 1, ((size - iconDp - 5f + 1f) / lineDp).toInt())
    val bg = when {
        main -> accent
        on -> lerp(colors.card2, accent, 0.30f)
        else -> lerp(colors.card2, accent, 0.12f)
    }
    Box(
        modifier = Modifier
            .scale(scale)
            .size(size.dp)
            .then(if (main) Modifier.drawBehind {
                drawBoxShadow(color = accent, offsetY = 8.dp, blur = 22.dp, spread = (-8).dp, cornerRadius = (size / 2).dp)
            } else Modifier)
            .clip(CircleShape)
            .background(bg)
            .then(if (on) Modifier.border(1.dp, accent.copy(alpha = 0.6f), CircleShape) else Modifier)
            .clickable(interactionSource = interaction, indication = androidx.compose.material3.ripple(color = if (main) Color.White else accent),
                enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        // (the icon and name may take the 6 dp padding, as on the web: measured without it, centred)
        Column(modifier = Modifier.padding(horizontal = 6.dp).wrapContentHeight(unbounded = true),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Icon(icon, contentDescription = label, tint = if (main) Color.White else accent, modifier = Modifier.size(iconDp.dp))
            if (lines >= 1) {
                Spacer(Modifier.height(5.dp))
                Text(
                    text = label!!,
                    style = TextStyle(color = if (main) Color.White else colors.text, fontSize = labelSp.sp, fontWeight = FontWeight.SemiBold,
                        lineHeight = lineDp.sp, lineHeightStyle = WEB_LINE, textAlign = TextAlign.Center),
                    maxLines = lines, overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

/** a media button draws its action's own icon, as the web does (the agent names it), from the web's icon set */
internal fun mediaActionIcon(data: WidgetLiveData, actionId: String, fallback: String) =
    Formatters.actionIcon(data.actionsMap[actionId]?.icon?.takeIf { it.isNotBlank() } ?: fallback)

@Composable
private fun MediaRoundButton(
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
        label = "media_btn_scale"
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
 * NOW PLAYING widget:
 * - Drop order: progress bar & times -> album line -> header (DashboardCard) -> artist -> artwork
 * - On ultra-short rows (< 44 dp), switches to compact title + play/pause row.
 */
@Composable
fun NowPlayingWidgetContent(
    data: WidgetLiveData,
    accent: Color,
    widthDp: Dp,
    heightDp: Dp,
    textScale: Float,
    reduceMotion: Boolean,
    onTriggerAction: (String, Double?, Boolean) -> Unit,
    enabled: Boolean = true
) {
    // the web (widgets-extra.js NOWPLAYING, app.css .np*): the cover (64 dp, 40 in a narrow card, none in a low one
    // or when there is none) beside the title (15 sp, bold), artist and player (12.5 sp, muted); the progress bar
    // (6 dp) with its times; the previous / play-pause / next buttons at the bottom. Nothing playing: that line and
    // the buttons; a game and no music: the game. Too little room: progress, player, (header), artist, cover.
    val colors = LocalDashColors.current
    val strings = LocalStrings.current
    val media = data.mediaInfo
    val game = data.gameInfo?.takeIf { it.name.isNotBlank() }

    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(media?.playing, game?.since, enabled) {
        if (enabled && (media?.playing == true || game != null)) {
            while (true) { delay(1000L); nowMs = System.currentTimeMillis() }
        }
    }
    val metrics = remember(widthDp, heightDp) { CardLayoutMetrics.compute(widthDp, heightDp) }
    val compact = metrics.isCompact
    val cover = rememberBase64Bitmap(media?.art)
    val parts = nowPlayingParts(media, game, strings, nowMs)
    val livePosition = if (media != null && media.playing && media.t > 0L) {
        (media.position + (nowMs - media.t) / 1000.0).clampTo(0.0, maxOf(media.duration, 1.0))
    } else media?.position ?: 0.0
    val titleSp = 15f * textScale
    val subSp = 12.5f * textScale

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val availW = maxWidth.value.coerceAtLeast(16f)
        val availH = maxHeight.value.coerceAtLeast(16f)
        val sz = webMediaSizes(availW, compact, 3)
        val lay = nowPlayingLayout(metrics, parts, cover != null, media?.duration ?: 0.0, textScale, sz.main)
        // what fits under the header (the header itself is decided with the card): progress, player, artist, cover
        var showProg = lay.prog; var showApp = lay.app; var showArtist = lay.artist; var showArt = lay.art
        fun need() = nowPlayingHeight(lay.copy(prog = showProg, app = showApp, artist = showArtist, art = showArt), textScale, sz.main)
        if (need() > availH + 1f) showProg = false
        if (need() > availH + 1f) showApp = false
        if (need() > availH + 1f) showArtist = false
        if (need() > availH + 1f) showArt = false
        val f = min(1f, (availH - nowPlayingHeight(lay.copy(prog = showProg, app = showApp, artist = showArtist, art = showArt), textScale, 0f)
            - (if (compact) 4f else 0f)) / sz.main).coerceAtLeast(0.3f)
        val artDp = if (metrics.isNarrow) 40f else 64f
        val labels = !compact && !metrics.isNarrow

        Column(modifier = Modifier.fillMaxSize()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (showArt && cover != null) {
                    Image(
                        bitmap = cover, contentDescription = parts.title, contentScale = ContentScale.Crop,
                        alpha = if (media?.playing == false) 0.6f else 1f,
                        modifier = Modifier.size(artDp.dp).clip(RoundedCornerShape(10.dp)).background(colors.card2)
                    )
                    Spacer(Modifier.width(12.dp))
                }
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    WebLineText(parts.title, titleSp, colors.text, weight = FontWeight.Bold)
                    if (showArtist && parts.artist.isNotBlank()) WebLineText(parts.artist, subSp, colors.muted)
                    if (showApp && parts.app.isNotBlank()) WebLineText(parts.app, subSp, colors.muted)
                }
            }
            if (showProg && media != null) {
                Spacer(Modifier.height(8.dp))
                GradientProgressBar(fraction = (livePosition / media.duration).toFloat().clampTo(0f, 1f), accentColor = accent, height = 6.dp)
                Row(modifier = Modifier.fillMaxWidth().padding(top = 3.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                    WebLineText(formatMmSs(livePosition.toLong()), 11.5f * textScale, colors.muted, numeric = true)
                    WebLineText(formatMmSs(media.duration.toLong()), 11.5f * textScale, colors.muted, numeric = true)
                }
            }
            if (compact) Spacer(Modifier.height(4.dp))
            Row(
                modifier = Modifier.fillMaxWidth().weight(1f),
                horizontalArrangement = Arrangement.spacedBy(sz.gap.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically
            ) {
                for (id in listOf("media.prev", "media.play_pause", "media.next")) {
                    val main = id == "media.play_pause"
                    if (!main && sz.count < 3 && (id == "media.next" || sz.count < 2)) continue
                    WebActButton(
                        sizeDp = (if (main) sz.main else sz.side) * f,
                        main = main, on = false,
                        icon = mediaActionIcon(data, id, MEDIA_FALLBACK_ICON[id] ?: "bolt"),
                        label = if (labels) data.actionsMap[id]?.name else null,
                        accent = accent, textScale = textScale, enabled = enabled, reduceMotion = reduceMotion,
                        onClick = { onTriggerAction(id, null, false) }
                    )
                }
            }
        }
    }
}

/** what a now-playing card says: the song (title, artist or album, player), a game, or nothing playing */
internal data class NowPlayingParts(val title: String, val artist: String, val app: String)

internal fun nowPlayingParts(media: MediaInfo?, game: GameInfo?, strings: com.example.i18n.AppStrings, nowMs: Long): NowPlayingParts = when {
    media == null && game != null -> NowPlayingParts("🎮 " + game.name,
        "${strings.playingFor} ${Formatters.formatDurationSeconds(((nowMs - game.since) / 1000L).coerceAtLeast(0L))}", "Steam")
    media == null -> NowPlayingParts(strings.nothingPlaying, "", "")
    else -> NowPlayingParts(media.title.ifBlank { strings.wtNowPlaying }, media.artist.ifBlank { media.album }, media.app)
}

/** the parts a now-playing card can show, before the fit: a low card has no cover, progress or player line */
internal data class NowPlayingLayout(val compact: Boolean, val art: Boolean, val artist: Boolean, val app: Boolean, val prog: Boolean)

internal fun nowPlayingLayout(m: CardLayoutMetrics, p: NowPlayingParts, hasArt: Boolean, duration: Double, textScale: Float, mainBtn: Float) =
    NowPlayingLayout(m.isCompact, hasArt && !m.isCompact, p.artist.isNotBlank(), p.app.isNotBlank() && !m.isCompact, duration > 0.0 && !m.isCompact)

/** its height: the song's block (beside the cover), the progress, then the buttons (4 dp under it in a low card) */
internal fun nowPlayingHeight(l: NowPlayingLayout, textScale: Float, mainBtn: Float): Float {
    val text = 15f * textScale * 1.35f + (if (l.artist) 2f + 12.5f * textScale * 1.35f else 0f) + (if (l.app) 2f + 12.5f * textScale * 1.35f else 0f)
    val block = if (l.art) max(64f, text) else text
    val prog = if (l.prog) 8f + 6f + 3f + 11.5f * textScale * 1.35f else 0f
    return block + prog + (if (l.compact) 4f else 0f) + mainBtn
}

/** the web keeps a now-playing card's header while the song's title (and artist), cover and buttons fit under it */
internal fun nowPlayingHeaderFits(m: CardLayoutMetrics, media: MediaInfo?, game: GameInfo?, strings: com.example.i18n.AppStrings, hasArt: Boolean): Boolean {
    val p = nowPlayingParts(media, game, strings, System.currentTimeMillis())
    val l = nowPlayingLayout(m, p, hasArt, media?.duration ?: 0.0, 1f, 0f).copy(prog = false, app = false)
    val sz = webMediaSizes(m.scaledWDp, m.isCompact, 3)
    return nowPlayingHeight(l, 1f, sz.main) <= m.scaledHDp - m.headerHeightDp + 1f
}

private fun formatMmSs(sec: Long): String {
    val s = sec.coerceAtLeast(0L)
    return "%d:%02d".format(s / 60, s % 60)
}
