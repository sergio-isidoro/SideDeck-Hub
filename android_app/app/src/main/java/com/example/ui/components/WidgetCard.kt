package com.example.ui.components

import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.border
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.model.WidgetType
import com.example.ui.theme.LocalDashColors
import com.example.util.clampTo
import kotlin.math.max
import kotlin.math.min

/**
 * Unified inner sizing & scale metrics for a dashboard card (matching the web dashboard's
 * CSS zoom & container thresholds):
 * - compact when inner h <= 170 dp
 * - narrow when inner w <= 200 dp
 * - extra-small when inner h <= 88 dp
 * - scale factor k = max(0.55, min(1, w / 120, h / 64))
 *
 * At default grids (2 cols portrait, 4x3 landscape), k == 1.0 and padding == 15 dp,
 * preserving the exact default look.
 */
@Immutable
data class CardLayoutMetrics(
    val padHDp: Float,
    val padVDp: Float,
    val padBottomDp: Float,
    val cornerRadiusDp: Float,
    val innerWDp: Float,
    val innerHDp: Float,
    val scaleK: Float,
    val scaledWDp: Float,
    val scaledHDp: Float,
    val isCompact: Boolean,
    val isNarrow: Boolean,
    val isExtraSmall: Boolean
) {
    val headerHeightDp: Float get() = if (isCompact) 26f else 38f

    companion object {
        /**
         * The web card: a 1 dp border and padding min(15, 9 % of the card's width) on every side. Its
         * content box (inner w × h) sets the size classes and k; the content may also take 80 % of the
         * bottom padding (the web's "slack"), so the room the body really gets is h + 0.8 × padding.
         */
        fun compute(widthDp: Dp, heightDp: Dp): CardLayoutMetrics {
            val rawW = widthDp.value.coerceAtLeast(16f)
            val rawH = heightDp.value.coerceAtLeast(16f)
            // (a very low card: at most 22 % of its height too, as the web, so the padding doesn't fill it)
            val pad = min(min(15f, rawW * 0.09f), max(2f, rawH * 0.22f))
            val corner = 20f
            val w = (rawW - pad * 2f - 2f).coerceAtLeast(4f)
            val h = (rawH - pad * 2f - 2f).coerceAtLeast(4f)
            val k = max(0.55f, min(1f, min(w / 120f, h / 64f)))
            val room = h + pad * 0.8f
            return CardLayoutMetrics(
                padHDp = pad + 1f,
                padVDp = pad + 1f,
                padBottomDp = pad * 0.2f + 1f,
                cornerRadiusDp = corner,
                innerWDp = w,
                innerHDp = h,
                scaleK = k,
                scaledWDp = w / k,
                scaledHDp = room / k,
                isCompact = h <= 170f,
                isNarrow = w <= 200f,
                isExtraSmall = h <= 88f
            )
        }
    }
}

/**
 * Determines whether a card header fits above the widget's essential body content.
 * When space is too small, the header yields first so primary values / charts / gauges /
 * at least one list line stay visible and unclipped.
 */
fun shouldShowWidgetHeader(
    type: WidgetType,
    hasCustomTitle: Boolean,
    metrics: CardLayoutMetrics,
    extraBottomReserveDp: Float = 0f
): Boolean {
    if (type == WidgetType.BUTTON) return false
    if (type == WidgetType.IMAGE && !hasCustomTitle) return false
    if (metrics.scaledWDp < 36f) return false
    // a gauge or a chart needs 44 / 36 dp drawn (at the card's scale, in its content box): else the header leaves
    // (a chart with its line of legend reserved; one in a very low card needs only 26 dp, as the web's cq-xs)
    if (type == WidgetType.GAUGE || type == WidgetType.CHART) {
        val need = if (type == WidgetType.GAUGE) 44f else if (metrics.innerHDp <= 88f) 26f else 36f
        return metrics.innerHDp - metrics.headerHeightDp * metrics.scaleK - extraBottomReserveDp >= need
    }

    val bodyUnderHeader = metrics.scaledHDp - extraBottomReserveDp - metrics.headerHeightDp
    val minBodyDp = when (type) {
        WidgetType.VALUE -> webBigSp(metrics) * 1.1f   // the subtitle leaves first (web: .sub, then .wh)
        WidgetType.CLOCK -> 20f   // the date leaves first
        WidgetType.GAUGE -> 44f
        WidgetType.SLIDER -> webBigSp(metrics) * 1.1f + 28f   // the value and the 28 dp slider
        WidgetType.BAR -> 34f
        WidgetType.CHART -> 36f
        WidgetType.HARDWARE -> 24f
        WidgetType.NETWORK -> 24f
        WidgetType.STORAGE -> 32f
        WidgetType.PROCESSES -> 24f
        WidgetType.MEDIA -> webMediaSizes(metrics.scaledWDp, metrics.isCompact, 4).main   // the buttons (the slider leaves first)
        WidgetType.NOWPLAYING -> 44f
        WidgetType.WEATHER -> if (metrics.isCompact) 33f else 42f   // the temperature (and the emoji) without "condition · place"
        WidgetType.CALENDAR -> 40f
        WidgetType.AI -> 34f
        WidgetType.STATUS -> 24f
        WidgetType.POMODORO -> if (metrics.isCompact) 59f else 110f   // the time and the buttons under the header (web: label, header, buttons)
        WidgetType.CHECKLIST -> 30f
        WidgetType.REMINDER -> 24f   // a line of the list (the + leaves first)
        WidgetType.IMAGE -> 30f
        WidgetType.EMPTY -> 22f
        WidgetType.MONTH -> if (metrics.isCompact) 56f else 90f   // the days (the month's name leaves first)
        WidgetType.TIMER -> if (metrics.isCompact) 50f else 96f
        WidgetType.QUEUE -> 44f
        WidgetType.CLIPBOARD -> 24f
        WidgetType.RECENT -> 24f
        WidgetType.SWITCHER -> if (metrics.isCompact) 48f else 90f
        WidgetType.FOOTBALL -> 60f
        WidgetType.MIXER -> 48f
        WidgetType.FPS -> 44f
        WidgetType.OBS -> 56f
        WidgetType.BATTERIES -> 36f
        WidgetType.PRIVACY -> 44f
        WidgetType.HA -> 44f
        WidgetType.DEV -> 36f
        WidgetType.NOTES -> 36f
        WidgetType.WORLDCLOCK -> 36f
        WidgetType.FEED -> 36f
        WidgetType.TICKER -> 36f
        WidgetType.POWER -> 44f
        WidgetType.BUTTON -> 0f
    }
    return bodyUnderHeader >= minBodyDp
}

/** the web's .big size (a value, a slider's value): clamp(14, min(h × .26, w × .17), 76) of the card's content box */
fun webBigSp(m: CardLayoutMetrics): Float = min(m.innerHDp * 0.26f, m.innerWDp * 0.17f).clampTo(14f, 76f)

/**
 * Measures [text] using the current (possibly density-scaled) [LocalDensity] and returns
 * the largest font size in `[minSp, targetSp]` that fits inside [maxWidthDp] × [maxHeightDp]
 * on a single line without clipping.
 */
@Composable
fun rememberFittedFontSize(
    text: String,
    targetSp: Float,
    minSp: Float = 10f,
    maxWidthDp: Dp,
    maxHeightDp: Dp,
    fontWeight: FontWeight = FontWeight.Bold,
    letterSpacingSp: Float = -0.8f
): Float {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val availWPx = with(density) { maxWidthDp.toPx() }.coerceAtLeast(1f)
    val availHPx = with(density) { maxHeightDp.toPx() }.coerceAtLeast(1f)
    val hi = max(targetSp, minSp)
    return remember(text, hi, minSp, availWPx, availHPx, fontWeight, letterSpacingSp, density) {
        if (text.isEmpty()) return@remember hi
        val sample = measurer.measure(
            text = text,
            style = TextStyle(
                fontSize = hi.sp,
                fontWeight = fontWeight,
                fontFamily = FontFamily.Default,
                letterSpacing = letterSpacingSp.sp,
                fontFeatureSettings = "tnum"
            ),
            maxLines = 1,
            softWrap = false
        )
        val wRatio = if (sample.size.width > 0) (availWPx * 0.96f) / sample.size.width else 1f
        val hRatio = if (sample.size.height > 0) (availHPx * 0.94f) / sample.size.height else 1f
        val ratio = min(1f, min(wRatio, hRatio))
        (hi * ratio).clampTo(minSp, hi)
    }
}

/**
 * Helper to draw a CSS-like box shadow with offset, blur radius, and spread.
 */
internal fun DrawScope.drawBoxShadow(
    color: Color,
    offsetY: Dp,
    blur: Dp,
    spread: Dp,
    cornerRadius: Dp,
    offsetX: Dp = 0.dp
) {
    val spreadPx = spread.toPx()
    val blurPx = (blur.toPx() * 0.55f).coerceAtLeast(1f)
    val ox = offsetX.toPx()
    val oy = offsetY.toPx()
    val left = -spreadPx + ox
    val top = -spreadPx + oy
    val right = size.width + spreadPx + ox
    val bottom = size.height + spreadPx + oy
    if (right <= left || bottom <= top) return
    val r = (cornerRadius.toPx() + spreadPx).coerceAtLeast(0f)

    // the blur as a few rounded rects, each a little larger and fainter (a blur filter is redrawn, and can
    // flicker, every time the card is drawn again: a value changing, an alert pulsing)
    val steps = 5
    val layer = color.copy(alpha = (color.alpha * 0.32f).coerceAtMost(1f))
    for (i in steps downTo 1) {
        val e = blurPx * (i - 1) / steps
        drawRoundRect(
            color = layer,
            topLeft = Offset(left - e + blurPx * 0.3f, top - e + blurPx * 0.3f),
            size = Size(((right - left) + 2 * e - blurPx * 0.6f).coerceAtLeast(0f), ((bottom - top) + 2 * e - blurPx * 0.6f).coerceAtLeast(0f)),
            cornerRadius = CornerRadius(r + e, r + e)
        )
    }
}

/**
 * Web dashboard card (1:1 port + universal scaling for dense grids):
 * - Unscaled background, border, corner radius (20 dp, clamped on ultra-thin rows), and padding
 * - Header and content wrapped in Density(density * k, fontScale) so every dp/sp inside
 *   scales smoothly like CSS zoom on small cards while staying k = 1.0 at default grids.
 */
@Composable
fun DashboardCard(
    accentColor: Color,
    modifier: Modifier = Modifier,
    widthDp: Dp = 180.dp,
    heightDp: Dp = 180.dp,
    alertLevel: AlertLevel = AlertLevel.NONE,
    showHeader: Boolean = true,
    headerTitle: String = "",
    headerIcon: ImageVector? = null,
    compactRow: Boolean = heightDp <= 170.dp,
    reduceMotion: Boolean = false,
    headerTrailing: (@Composable () -> Unit)? = null,
    floatHeader: Boolean = false,
    content: @Composable ColumnScope.() -> Unit
) {
    val colors = LocalDashColors.current
    val metrics = remember(widthDp, heightDp) { CardLayoutMetrics.compute(widthDp, heightDp) }
    val cornerRadius = metrics.cornerRadiusDp.dp
    val shape = RoundedCornerShape(cornerRadius)
    val isCompact = compactRow || metrics.isCompact

    val critRingWidthDp: Float = if (alertLevel == AlertLevel.CRIT && !reduceMotion) {
        val infinite = rememberInfiniteTransition(label = "crit_ring_pulse")
        val w by infinite.animateFloat(
            initialValue = 1f,
            targetValue = 3f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 700),
                repeatMode = RepeatMode.Reverse
            ),
            label = "crit_ring_dp"
        )
        w
    } else {
        1f
    }

    val borderColor = when (alertLevel) {
        AlertLevel.CRIT -> colors.crit
        AlertLevel.WARN -> colors.warn
        AlertLevel.NONE -> lerp(colors.line, accentColor, 0.16f)
    }

    val baseDensity = LocalDensity.current
    // the card's content at the card's scale (k), and with the web's text sizes whatever the phone's font size:
    // the cards keep their size, so a smaller or larger system font would fit other lines than the web does
    // (the dashboard's own text size is the PC's zoom, textScale)
    val scaledDensity = remember(baseDensity, metrics.scaleK) {
        Density(density = baseDensity.density * metrics.scaleK, fontScale = 1f)
    }

    Box(
        modifier = modifier
            .drawBehind {
                if (colors.isDark) {
                    drawBoxShadow(
                        color = Color.Black.copy(alpha = 0.60f),
                        offsetY = 10.dp,
                        blur = 30.dp,
                        spread = (-12).dp,
                        cornerRadius = cornerRadius
                    )
                } else {
                    drawBoxShadow(
                        color = Color(20, 30, 50, 15),
                        offsetY = 1.dp,
                        blur = 2.dp,
                        spread = 0.dp,
                        cornerRadius = cornerRadius
                    )
                    drawBoxShadow(
                        color = Color(20, 30, 50, 64),
                        offsetY = 10.dp,
                        blur = 30.dp,
                        spread = (-14).dp,
                        cornerRadius = cornerRadius
                    )
                }
            }
            .clip(shape)
            .background(colors.card)
            .drawBehind {
                val rx = (size.width * 1.20f).coerceAtLeast(1f)
                val ry = (size.height * 0.90f).coerceAtLeast(1f)
                val sy = (ry / rx).coerceAtLeast(0.01f)
                withTransform({
                    scale(scaleX = 1f, scaleY = sy, pivot = Offset.Zero)
                }) {
                    drawRect(
                        brush = Brush.radialGradient(
                            0.0f to accentColor.copy(alpha = 0.13f),
                            0.55f to Color.Transparent,
                            1.0f to Color.Transparent,
                            center = Offset.Zero,
                            radius = rx
                        ),
                        size = Size(size.width, (size.height / sy).coerceAtLeast(size.height))
                    )
                }
            }
            .drawWithContent {
                drawContent()
                val crPx = cornerRadius.toPx()
                val borderPx = 1.dp.toPx()
                if (colors.isDark) {
                    drawLine(
                        color = Color.White.copy(alpha = 0.04f),
                        start = Offset(crPx * 0.65f, borderPx),
                        end = Offset(size.width - crPx * 0.65f, borderPx),
                        strokeWidth = 1.dp.toPx()
                    )
                }
                drawRoundRect(
                    color = borderColor,
                    topLeft = Offset(borderPx / 2f, borderPx / 2f),
                    size = Size(
                        (size.width - borderPx).coerceAtLeast(1f),
                        (size.height - borderPx).coerceAtLeast(1f)
                    ),
                    cornerRadius = CornerRadius(crPx, crPx),
                    style = Stroke(width = borderPx)
                )
                if (alertLevel != AlertLevel.NONE) {
                    val ringPx = (if (alertLevel == AlertLevel.CRIT) critRingWidthDp else 1f).dp.toPx()
                    val inset = borderPx + ringPx / 2f
                    val ringColor = if (alertLevel == AlertLevel.CRIT) colors.crit else colors.warn
                    drawRoundRect(
                        color = ringColor,
                        topLeft = Offset(inset, inset),
                        size = Size(
                            (size.width - inset * 2f).coerceAtLeast(1f),
                            (size.height - inset * 2f).coerceAtLeast(1f)
                        ),
                        cornerRadius = CornerRadius((crPx - inset).coerceAtLeast(2f)),
                        style = Stroke(width = ringPx)
                    )
                }
            }
            .padding(start = metrics.padHDp.dp, end = metrics.padHDp.dp, top = metrics.padVDp.dp, bottom = metrics.padBottomDp.dp)
    ) {
        CompositionLocalProvider(LocalDensity provides scaledDensity, LocalCardSlack provides ((metrics.padVDp - metrics.padBottomDp) / metrics.scaleK).dp) {
            val header = @Composable {
                if (showHeader && (headerTitle.isNotEmpty() || headerIcon != null)) {
                    val badgeSize = if (isCompact) 22.dp else 28.dp
                    val badgeRadius = if (isCompact) 7.dp else 9.dp
                    val iconSize = if (isCompact) 13.dp else 16.dp
                    val showTitleText = headerTitle.isNotEmpty() && (headerIcon == null || metrics.scaledWDp >= 56f)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = if (isCompact) 4.dp else 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = if (showTitleText) Arrangement.Start else Arrangement.Center
                    ) {
                        if (headerIcon != null) {
                            // black on the dark theme / white on the light one: an outline (else the icon vanishes)
                            val dashDark = LocalDashColors.current.isDark
                            val ink: Color? = when {
                                dashDark && accentColor == Color.Black -> Color.White.copy(alpha = 0.9f)
                                !dashDark && accentColor == Color.White -> Color.Black.copy(alpha = 0.85f)
                                else -> null
                            }
                            Box(
                                modifier = Modifier
                                    .size(badgeSize)
                                    .clip(RoundedCornerShape(badgeRadius))
                                    .background(accentColor.copy(alpha = 0.17f))
                                    .then(if (ink != null) Modifier.border(1.5.dp, ink, RoundedCornerShape(badgeRadius)) else Modifier),
                                contentAlignment = Alignment.Center
                            ) {
                                if (ink != null) {
                                    // the glyph's outline: the icon in the outline's colour, a little to each side, under it
                                    val o = 0.8.dp
                                    listOf(-o to 0.dp, o to 0.dp, 0.dp to -o, 0.dp to o).forEach { (dx, dy) ->
                                        Icon(imageVector = headerIcon, contentDescription = null, tint = ink,
                                            modifier = Modifier.size(iconSize).offset(dx, dy))
                                    }
                                }
                                Icon(
                                    imageVector = headerIcon,
                                    contentDescription = null,
                                    tint = accentColor,
                                    modifier = Modifier.size(iconSize)
                                )
                            }
                            if (showTitleText) {
                                Spacer(Modifier.width(if (metrics.scaledWDp < 90f) 5.dp else 9.dp))
                            }
                        }
                        if (showTitleText) {
                            Text(
                                text = headerTitle,
                                color = colors.muted,
                                fontSize = if (isCompact) 12.5.sp else 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                letterSpacing = 0.15.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        headerTrailing?.invoke()
                    }
                }
            }
            // a floating header (web: g-float) takes no room: it sits in the corner, over the content's empty side
            Box(modifier = Modifier.fillMaxSize()) {
                Column(modifier = Modifier.fillMaxSize()) {
                    if (!floatHeader) header()
                    content()
                }
                if (floatHeader) header()
            }
        }
    }
}

/** The web's CSS `ease` (cubic-bezier(.25, .1, .25, 1)). */
val WebEase = CubicBezierEasing(0.25f, 0.1f, 0.25f, 1f)

/**
 * A value moving as the web's CSS transition moves it (a bar's width: 0.4 s, a gauge's arc: 0.5 s, `ease`):
 * from 0 when the widget first shows, then from where it is to each new value.
 */
@Composable
fun webTransition(target: Float, durationMs: Int): Float {
    val anim = remember { Animatable(0f) }
    LaunchedEffect(target) { anim.animateTo(target, tween(durationMs, easing = WebEase)) }
    return anim.value
}

/**
 * 9 dp (or 6 dp inside lists) fully rounded bar, as the web's .bar:
 * - Track = text at 8%
 * - Fill = horizontal gradient from widget color 55% to 100%, its width moving as the web's (0.4 s, ease)
 * - The web's glow (box-shadow 0 0 12px -2px, widget color 70%) is clipped by the track (overflow: hidden):
 *   only a soft fade just past the end of the fill shows. Drawn as a gradient, not a blur, so it doesn't
 *   flicker as the bar moves.
 */
@Composable
fun GradientProgressBar(
    fraction: Float,
    accentColor: Color,
    modifier: Modifier = Modifier,
    height: Dp = 9.dp
) {
    val colors = LocalDashColors.current
    val shown = webTransition(fraction.clampTo(0f, 1f), 400)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .clip(RoundedCornerShape(50))
            .drawBehind {
                val r = size.height / 2f
                val corner = CornerRadius(r, r)
                drawRoundRect(color = colors.text.copy(alpha = 0.08f), cornerRadius = corner)
                if (shown > 0.002f && size.width > 1f) {
                    val fillW = size.width * shown
                    val glow = 10.dp.toPx()
                    drawRect(
                        brush = Brush.horizontalGradient(
                            colors = listOf(accentColor.copy(alpha = 0.30f), Color.Transparent),
                            startX = fillW - r, endX = fillW + glow
                        ),
                        topLeft = Offset((fillW - r).coerceAtLeast(0f), 0f),
                        size = Size((glow + r).coerceAtMost(size.width), size.height)
                    )
                    drawRoundRect(
                        brush = Brush.horizontalGradient(
                            colors = listOf(accentColor.copy(alpha = 0.55f), accentColor),
                            startX = 0f,
                            endX = fillW.coerceAtLeast(1f)
                        ),
                        size = Size(fillW, size.height),
                        cornerRadius = corner
                    )
                }
            }
    )
}

/** The web's text sizes for list lines (app.css): 15 sp, 13.5 sp in a low card (h ≤ 170), small 12.5 sp. */
object WebText {
    fun row(compact: Boolean, textScale: Float): Float = (if (compact) 13.5f else 15f) * textScale
    fun small(textScale: Float): Float = 12.5f * textScale
}

/**
 * A list as the web draws it (.rows): the lines that fit whole, the rest left out (never cut in half).
 * [spread] = the web's spacing in a low card (the lines share the free room evenly, above, between and
 * below them) or, for a plain list, around each line; else the lines sit at the top, [gap] apart.
 * The lines keep their natural height and get the full width.
 */
@Composable
fun WholeLines(
    modifier: Modifier = Modifier,
    gap: Dp = 6.dp,
    spread: Spread = Spread.NONE,
    tailFrom: Int = -1,
    tailMin: Int = 0,
    heads: Set<Int> = emptySet(),
    content: @Composable () -> Unit
) {
    // [heads]: lines that only show with the next one under them (a calendar's day label)
    // [tailFrom]: the lines from there on (a second table) show only when [tailMin] of them fit, else none
    val slack = LocalCardSlack.current
    Layout(content = content, modifier = modifier) { measurables, c ->
        val gapPx = gap.roundToPx()
        val slackPx = slack.roundToPx()
        val w = c.maxWidth
        // the web fits a list's lines in the card's content box: not in the part of the bottom padding it lends
        val maxH = if (c.hasBoundedHeight) (c.maxHeight - slackPx).coerceAtLeast(0) else Int.MAX_VALUE
        val placed = ArrayList<androidx.compose.ui.layout.Placeable>()
        var used = 0
        for (m in measurables) {
            val p = m.measure(Constraints(minWidth = w, maxWidth = w))
            val need = used + (if (placed.isEmpty()) 0 else gapPx) + p.height
            if (need.toLong() > maxH.toLong() + 1L) break   // (no overflow when the height is unbounded)
            placed += p; used = need
        }
        while (placed.size > 1 && (placed.size - 1) in heads) {
            placed.removeAt(placed.lastIndex)
            used = placed.sumOf { it.height } + gapPx * (placed.size - 1).coerceAtLeast(0)
        }
        if (tailFrom >= 0 && placed.size > tailFrom && placed.size - tailFrom < tailMin) {
            while (placed.size > tailFrom) placed.removeAt(placed.lastIndex)
            used = placed.sumOf { it.height } + gapPx * (placed.size - 1).coerceAtLeast(0)
        }
        val h = if (c.hasBoundedHeight) c.maxHeight else used
        val room = if (c.hasBoundedHeight) maxH else used
        layout(w, h) {
            val n = placed.size
            if (n == 0) return@layout
            val sum = placed.sumOf { it.height }
            val free = (room - sum - gapPx * (n - 1)).coerceAtLeast(0)
            var y: Float
            val step: Float
            when (spread) {
                Spread.EVENLY -> { step = free / (n + 1f); y = step }
                Spread.AROUND -> { step = free / n.toFloat(); y = step / 2f }
                Spread.NONE -> { step = 0f; y = 0f }
            }
            for (p in placed) {
                p.place(0, y.toInt())
                y += p.height + gapPx + step
            }
        }
    }
}

enum class Spread { NONE, EVENLY, AROUND }

/** One line of web text: one line, "…" at the end when too long, the web's line height (1.35, 1.25 in low cards). */
@Composable
fun WebLineText(
    text: String,
    sp: Float,
    color: Color,
    modifier: Modifier = Modifier,
    weight: FontWeight = FontWeight.Normal,
    lineHeight: Float = 1.35f,
    align: androidx.compose.ui.text.style.TextAlign? = null,
    numeric: Boolean = false
) {
    Text(
        text = text,
        style = TextStyle(
            color = color,
            fontSize = sp.sp,
            fontWeight = weight,
            lineHeight = (sp * lineHeight).sp, lineHeightStyle = WEB_LINE,
            fontFeatureSettings = if (numeric) "tnum" else null,
            textAlign = align ?: androidx.compose.ui.text.style.TextAlign.Unspecified
        ),
        maxLines = 1,
        softWrap = false,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier
    )
}

/** width of [text] at [sp] in the current (card-scaled) dp */
@Composable
fun rememberTextWidthDp(text: String, sp: Float, weight: FontWeight = FontWeight.Normal): Float {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    return remember(text, sp, weight, density) {
        if (text.isEmpty()) 0f else with(density) {
            measurer.measure(text, TextStyle(fontSize = sp.sp, fontWeight = weight, fontFeatureSettings = "tnum"), maxLines = 1, softWrap = false)
                .size.width.toDp().value
        }
    }
}

/** the part of a card's bottom padding its content may take (web: the fit's "slack"), in the card's scaled dp */
val LocalCardSlack = androidx.compose.runtime.compositionLocalOf { 0.dp }

/** the web's line box: the whole line height, the text centred in it (Compose would trim the first and last line) */
val WEB_LINE = androidx.compose.ui.text.style.LineHeightStyle(
    alignment = androidx.compose.ui.text.style.LineHeightStyle.Alignment.Center,
    trim = androidx.compose.ui.text.style.LineHeightStyle.Trim.None
)
