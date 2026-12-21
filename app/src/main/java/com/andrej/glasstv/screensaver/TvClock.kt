package com.andrej.glasstv.screensaver

import android.graphics.Typeface
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFontFamilyResolver
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.andrej.glasstv.ui.AppFonts
import com.andrej.glasstv.ui.DisplayFont
import com.andrej.glasstv.ui.LocalStrings
import com.andrej.glasstv.ui.Motion
import com.andrej.glasstv.ui.formatShortDate
import com.andrej.glasstv.ui.formatTime
import com.andrej.glasstv.ui.rememberMinute
import com.andrej.glasstv.ui.textOutline
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sign
import kotlin.math.sin
import kotlinx.coroutines.delay

/** Where the tvOS 26 screen saver puts its clock; it moves between shots to stay off the subject. */
enum class ClockLayout { Center, StackRight, StackLeft }

/** The "Clock on Screen Saver" setting: the big tvOS 26 numerals, a small clock in the corner, or none. */
enum class SaverClock {
    Big, Small, Off;

    companion object {
        fun of(pref: String) = when (pref) {
            "small" -> Small
            "off" -> Off
            else -> Big
        }
    }
}

/** The "Clock Face" setting: tvOS 26 rounded numerals or 1:1 Apple Watch faces in Liquid Glass. */
enum class SaverClockFace(val id: String) {
    TvOs("tvos"),
    Rails("rails"),
    Flow("flow"),
    Typograph("typograph"),
    Nike("nike"),
    Analog("analog"),
    Utility("utility");

    companion object {
        val IDS = entries.map { it.id }
        fun of(pref: String) = entries.firstOrNull { it.id == pref } ?: TvOs
    }
}

/** Screen saver clock material: crystal Liquid Glass (`glass`) or opaque classic white/obsidian (`solid`). */
enum class SaverClockMaterial(val id: String) {
    Glass("glass"),
    Solid("solid");

    companion object {
        val IDS = entries.map { it.id }
        fun of(pref: String) = entries.firstOrNull { it.id == pref } ?: Glass
    }
}

/** Positions visited by the gliding small corner clock: strictly Left <-> Right. */
internal enum class SmallClockSlot(val fraction: Float) {
    Left(0f),
    Right(1f),
}

val LocalSaverClockFace = compositionLocalOf { SaverClockFace.TvOs }
val LocalSaverClockMaterial = compositionLocalOf { SaverClockMaterial.Glass }
internal val LocalStaticClockPreview = compositionLocalOf { false }
internal val LocalDebugRailsText = compositionLocalOf<String?> { null }

/**
 * The tvOS 26 screen saver clock: huge rounded numerals in milky, translucent white, either on one
 * line across the middle or as two stacked lines at one side — or one of the Apple Watch faces
 * ([SaverClockFace]) rendered in Liquid Glass.
 *
 * The numerals are drawn from their merged outlines ([textOutline]).
 */
@Composable
fun TvClock(
    layout: ClockLayout,
    modifier: Modifier = Modifier.fillMaxSize(),
    scale: Float = 1f,
    face: SaverClockFace = LocalSaverClockFace.current,
    enter: () -> Float = { 1f },
) {
    when (face) {
        SaverClockFace.Rails -> return RailsBigClock(layout, modifier)
        SaverClockFace.Flow -> return FlowBigClock(layout, modifier)
        SaverClockFace.Typograph -> return TypographBigClock(layout, modifier, enter)
        SaverClockFace.Nike -> return NikeBigClock(layout, modifier)
        SaverClockFace.Analog -> return AnalogBigClock(layout, modifier, enter = enter)
        SaverClockFace.Utility -> return UtilityBigClock(layout, modifier, enter = enter)
        SaverClockFace.TvOs -> Unit
    }
    val context = LocalContext.current
    val glass = LocalSaverClockMaterial.current == SaverClockMaterial.Glass
    val staticPreview = LocalStaticClockPreview.current
    val family = remember { AppFonts.clock(context) }
    val resolver = LocalFontFamilyResolver.current
    val typeface = remember(family) { resolver.resolve(family, FontWeight.Medium).value as? Typeface }
    val now by rememberMinute()
    val is24 = android.text.format.DateFormat.is24HourFormat(context)
    val hours = SimpleDateFormat(if (is24) "HH" else "h", Locale.getDefault()).format(Date(now))
    val minutes = SimpleDateFormat("mm", Locale.getDefault()).format(Date(now))
    // Rendered into its own layer once a minute: photos and video move underneath for free.
    Spacer(
        modifier
            .then(if (staticPreview) Modifier else Modifier.graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen })
            .drawWithCache {
                val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                    this.typeface = typeface
                    letterSpacing = -0.01f
                    fontFeatureSettings = "ss01, tnum"
                }
                val lines = ArrayList<Pair<Path, Rect>>(2)
                when (layout) {
                    ClockLayout.Center -> {
                        paint.textSize = (262 * BIG * scale).sp.toPx()
                        val digit = paint.textSize * DIGIT_EM
                        val (path, width) = textOutline(paint, "$hours:$minutes")
                        val baseline = size.height * 0.47f + digit / 2f
                        path.translate(Offset((size.width - width) / 2f, baseline))
                        lines += path to path.getBounds()
                    }
                    ClockLayout.StackRight, ClockLayout.StackLeft -> {
                        // Two lines take up about 75% of the height, centred a little high, so the minutes
                        // end well above the location caption in the bottom corner. SF Pro Rounded's flat
                        // tops and bottoms (2, 7) need a clear gap between the lines.
                        paint.textSize = (264 * BIG * scale).sp.toPx()
                        val digit = paint.textSize * DIGIT_EM
                        val (top, topWidth) = textOutline(paint, hours)
                        val (bottom, bottomWidth) = textOutline(paint, minutes)
                        val gap = digit * 0.18f
                        val margin = 52.dp.toPx() * scale
                        val blockTop = size.height * 0.46f - (digit * 2 + gap) / 2f
                        val width = maxOf(topWidth, bottomWidth)
                        val x0 = if (layout == ClockLayout.StackRight) size.width - margin - width else margin
                        // Lines share one edge, like the tvOS layout: right-aligned on the right, left on the left.
                        val right = layout == ClockLayout.StackRight
                        top.translate(Offset(if (right) x0 + width - topWidth else x0, blockTop + digit))
                        bottom.translate(Offset(if (right) x0 + width - bottomWidth else x0, blockTop + digit * 2 + gap))
                        lines += top to top.getBounds()
                        lines += bottom to bottom.getBounds()
                    }
                }
                val combined = Path()
                val combinedAndroid = android.graphics.Path()
                val needsEvenOdd = lines.any { (p, _) -> p.asAndroidPath().fillType == android.graphics.Path.FillType.EVEN_ODD }
                if (needsEvenOdd) {
                    combined.fillType = androidx.compose.ui.graphics.PathFillType.EvenOdd
                    combinedAndroid.fillType = android.graphics.Path.FillType.EVEN_ODD
                }
                for ((path, _) in lines) {
                    combined.addPath(path)
                    combinedAndroid.addPath(path.asAndroidPath())
                }
                val shadow = ClockGlass.buildBigClockShadow(
                    combinedAndroid,
                    density,
                    strong = glass,
                    rasterScale = if (staticPreview) 0.25f else 0.5f,
                    cacheKey = "tvos:$layout:$hours:$minutes:$glass:$staticPreview:$density",
                )
                val rim = 1.30.dp.toPx()
                val disp = 1.60.dp.toPx()
                onDrawBehind {
                    drawGlassShadow(combined, shadow)
                    for ((path, bounds) in lines) {
                        if (glass) {
                            drawColorlessLiquidGlass(
                                path = path,
                                bounds = bounds,
                                refracted = null,
                                shadow = null,
                                rimWidth = rim,
                                dispersionWidth = disp,
                                dryGlossAlpha = 0.26f,
                            )
                        } else {
                            drawClassicSolidPath(path, bounds, shadow = null, alpha = 0.95f)
                        }
                    }
                }
            },
    )
}

private fun clockTransformOrigin(layout: ClockLayout) = when (layout) {
    ClockLayout.Center -> TransformOrigin(0.5f, 0.47f)
    ClockLayout.StackLeft -> TransformOrigin(0.22f, 0.46f)
    ClockLayout.StackRight -> TransformOrigin(0.78f, 0.46f)
}

/** The big clock, faded and softly glided without a layer of its own on top of the one it already has. */
@Composable
internal fun FadingClock(
    layout: ClockLayout,
    entering: Boolean = true,
    animateMount: Boolean = false,
    mountDelayMs: Long = 0L,
    travelX: Dp = 0.dp,
    alpha: () -> Float,
) {
    val context = LocalContext.current
    val face = LocalSaverClockFace.current
    val reduced = remember(context) { Motion.isReducedMotion(context) }
    val mountAnim = remember { Animatable(if (animateMount) 0f else 1f) }
    LaunchedEffect(face, animateMount) {
        if (!animateMount) {
            mountAnim.snapTo(1f)
            return@LaunchedEffect
        }
        mountAnim.snapTo(0f)
        if (!reduced && mountDelayMs > 0L) delay(mountDelayMs)
        mountAnim.animateTo(1f, tween(if (reduced) 180 else 340, easing = Motion.StrongEaseOut))
    }
    val progress = { (if (animateMount) mountAnim.value * alpha() else alpha()).coerceIn(0f, 1f) }
    Box(
        Modifier
            .fillMaxSize()
            .graphicsLayer {
                val p = progress()
                this.alpha = p
                if (!reduced) {
                    val s = if (entering) 0.95f + 0.05f * p else 0.97f + 0.03f * p
                    scaleX = s
                    scaleY = s
                    translationX = travelX.toPx() * (1f - p)
                    translationY = if (entering) (1f - p) * 10.dp.toPx() else (1f - p) * -6.dp.toPx()
                    transformOrigin = clockTransformOrigin(layout)
                }
                compositingStrategy = CompositingStrategy.ModulateAlpha
            },
    ) {
        TvClock(layout, enter = if (entering) progress else { { 1f } })
    }
}

private fun layoutOrder(layout: ClockLayout) = when (layout) {
    ClockLayout.StackLeft -> -1
    ClockLayout.Center -> 0
    ClockLayout.StackRight -> 1
}

private val ClockGlideEasing = CubicBezierEasing(0.28f, 0f, 0.18f, 1f)
private val SmallClockGlideEasing = CubicBezierEasing(0.32f, 0f, 0.16f, 1f)

/**
 * The big clock moving to [layout] with each shot: a directional glide + dissolve between two
 * places at most, however fast Left/Right change the shots.
 */
@Composable
fun MovingClock(layout: ClockLayout, durationMs: Int) {
    val context = LocalContext.current
    val reduced = remember(context) { Motion.isReducedMotion(context) }
    var from by remember { mutableStateOf<ClockLayout?>(null) }
    var to by remember { mutableStateOf(layout) }
    val fade = remember { Animatable(1f) }
    LaunchedEffect(layout) {
        if (layout == to) return@LaunchedEffect
        // Moving again mid-dissolve: whichever place is more on screen is the one it leaves.
        from = if (fade.value < 0.5f && from != null) from else to
        to = layout
        fade.snapTo(0f)
        fade.animateTo(
            1f,
            tween(
                durationMillis = if (reduced) 220 else durationMs,
                easing = if (reduced) Motion.StrongEaseOut else ClockGlideEasing,
            ),
        )
        from = null
    }
    val leaving = from
    val dir = if (leaving != null && leaving != to) {
        (layoutOrder(to) - layoutOrder(leaving)).sign.let { if (it == 0) 1 else it }
    } else {
        0
    }
    if (leaving != null && leaving != to) {
        FadingClock(leaving, entering = false, animateMount = false, travelX = (dir * 52).dp) { 1f - fade.value }
    }
    FadingClock(to, entering = true, animateMount = true, mountDelayMs = 40L, travelX = (-dir * 68).dp) {
        if (leaving == null || leaving == to) 1f else fade.value
    }
}

/** The big clock scaled down cleanly: still legible across the room, less of the picture under it. */
private const val BIG = 0.54f

/** Height of a lining digit (about 0.705 em in Nunito, 0.71 in SF Pro Rounded). */
private const val DIGIT_EM = 0.705f

/**
 * The small screen saver clock: one unified clock + short 3-letter date gliding smoothly between
 * Left and Right on each [change] (Center is reserved for big clocks only).
 */
@Composable
fun SmallClock(change: Int) {
    val context = LocalContext.current
    val strings = LocalStrings.current
    val face = LocalSaverClockFace.current
    val glass = LocalSaverClockMaterial.current == SaverClockMaterial.Glass
    val reduced = remember(context) { Motion.isReducedMotion(context) }
    val now by rememberMinute()
    val slot = SmallClockSlot.entries[change.mod(2)]
    val mountAnim = remember { Animatable(0f) }
    val posAnim = remember { Animatable(slot.fraction) }
    val reducedAlpha = remember { Animatable(1f) }
    var glideStart by remember { mutableFloatStateOf(slot.fraction) }
    var glideEnd by remember { mutableFloatStateOf(slot.fraction) }
    var parentW by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(face) {
        mountAnim.snapTo(0f)
        if (!reduced) delay(40L)
        mountAnim.animateTo(1f, tween(if (reduced) 180 else 280, easing = Motion.StrongEaseOut))
    }
    LaunchedEffect(slot) {
        if (slot.fraction == posAnim.value && glideEnd == slot.fraction) return@LaunchedEffect
        if (reduced) {
            reducedAlpha.animateTo(0f, tween(160, easing = Motion.StrongEaseOut))
            glideStart = slot.fraction
            glideEnd = slot.fraction
            posAnim.snapTo(slot.fraction)
            reducedAlpha.animateTo(1f, tween(200, easing = Motion.StrongEaseOut))
        } else {
            val dist = abs(slot.fraction - posAnim.value)
            val duration = (680 + (440 * dist)).toInt()
            glideStart = posAnim.value
            glideEnd = slot.fraction
            posAnim.animateTo(slot.fraction, tween(duration, easing = SmallClockGlideEasing))
            glideStart = slot.fraction
        }
    }

    val clockFamily = remember(context) { AppFonts.clock(context) }
    val shortDate = remember(strings, now) { formatShortDate(strings, now) }
    Box(
        Modifier
            .fillMaxSize()
            .onSizeChanged { parentW = it.width.toFloat() },
    ) {
        Column(
            Modifier
                .align(Alignment.TopStart)
                .padding(top = 36.dp)
                .graphicsLayer {
                    val margin = 52.dp.toPx()
                    val containerW = if (parentW > 0f) parentW else 960.dp.toPx()
                    val avail = (containerW - margin * 2f - size.width).coerceAtLeast(0f)
                    translationX = margin + avail * posAnim.value
                    val mount = mountAnim.value.coerceIn(0f, 1f)
                    if (reduced) {
                        alpha = mount * reducedAlpha.value.coerceIn(0f, 1f)
                    } else {
                        val span = glideEnd - glideStart
                        val u = if (abs(span) > 0.001f) ((posAnim.value - glideStart) / span).coerceIn(0f, 1f) else 1f
                        val arc = sin(u * PI).toFloat()
                        val s = (0.94f + 0.06f * mount) * (1f - 0.045f * arc)
                        scaleX = s
                        scaleY = s
                        alpha = mount * (1f - 0.14f * arc)
                        translationY = (1f - mount) * -6.dp.toPx() + (-4.dp.toPx()) * arc
                    }
                    compositingStrategy = CompositingStrategy.ModulateAlpha
                },
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            when (face) {
                SaverClockFace.TvOs -> if (glass) {
                    LiquidGlassText(
                        text = formatTime(context, now),
                        fontFamily = clockFamily,
                        fontWeight = FontWeight.Medium,
                        fontSize = 46.sp,
                        letterSpacing = -0.01f,
                        fontFeatureSettings = "ss01, tnum",
                        pad = 22.dp,
                        rimWidth = 0.85.dp,
                        dispersionWidth = 0.95.dp,
                        shadowBlur = 7.dp,
                        dryGlossAlpha = 0.26f,
                    )
                } else {
                    BasicText(
                        text = formatTime(context, now),
                        style = TextStyle(
                            fontFamily = clockFamily,
                            fontWeight = FontWeight.Medium,
                            fontSize = 46.sp,
                            letterSpacing = (-0.5).sp,
                            fontFeatureSettings = "ss01, tnum",
                            color = Color.White.copy(alpha = 0.95f),
                            shadow = Shadow(Color.Black.copy(alpha = 0.6f), Offset(0f, 2f), 26f),
                        ),
                    )
                }
                SaverClockFace.Rails -> RailsSmallClockContent(slot)
                SaverClockFace.Flow -> FlowSmallClockContent(slot)
                SaverClockFace.Typograph -> TypographSmallClockContent(slot, active = { mountAnim.value > 0.01f })
                SaverClockFace.Nike -> NikeSmallClockContent(slot)
                SaverClockFace.Analog -> AnalogSmallClockContent(active = { mountAnim.value > 0.01f })
                SaverClockFace.Utility -> UtilitySmallClockContent(active = { mountAnim.value > 0.01f })
            }
            Spacer(Modifier.height(8.dp))
            if (glass) {
                LiquidGlassDate(shortDate)
            } else {
                BasicText(
                    text = shortDate,
                    style = TextStyle(
                        fontFamily = DisplayFont,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 18.sp,
                        letterSpacing = 0.25.sp,
                        color = Color.White.copy(alpha = 0.90f),
                        shadow = Shadow(Color.Black.copy(alpha = 0.65f), Offset(0f, 1.5f), 18f),
                    ),
                )
            }
        }
    }
}

/** For savers without shots of their own: the small clock changes place every few minutes. */
@Composable
fun SmallClockOnTimer() {
    val now by rememberMinute()
    SmallClock((now / 180_000L).toInt())
}
