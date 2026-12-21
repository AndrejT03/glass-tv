package com.andrej.glasstv.screensaver

import android.content.Context
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.andrej.glasstv.GlassApp
import com.andrej.glasstv.data.Prefs
import com.andrej.glasstv.ui.TextFont
import com.andrej.glasstv.ui.DisplayFont
import com.andrej.glasstv.ui.LocalStrings
import com.andrej.glasstv.ui.Motion
import com.andrej.glasstv.ui.Strings
import com.andrej.glasstv.ui.formatDate
import com.andrej.glasstv.ui.formatTime
import com.andrej.glasstv.ui.rememberMinute
import com.andrej.glasstv.ui.stringsFor
import java.util.Calendar
import kotlin.math.sin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch

/** The screen savers, in the order the settings and the preview step through them. */
val SAVERS = listOf("aerial", "landscapes", "portraits", "dynamic", "liquid", "flow", "typograph", "nike", "reflections", "prism", "standby")

/** Savers that start cleanly on black and run their own entrance choreography. */
private val SELF_REVEALING_SAVERS = setOf("flow", "typograph", "nike", "reflections", "prism", "standby")

/** Centralized metadata & persistence for all screen savers that support selectable colorways. */
internal object SaverColors {
    fun ids(mode: String): List<String> = when (mode) {
        "prism" -> PrismFinish.IDS
        "reflections" -> ReflectionsFinish.IDS
        "flow" -> FlowPalette.IDS
        "typograph" -> TypographPalette.IDS
        "nike" -> NikePalette.IDS
        else -> emptyList()
    }

    fun hasColors(mode: String): Boolean = ids(mode).isNotEmpty()

    fun current(prefs: Prefs, mode: String): String = when (mode) {
        "prism" -> prefs.prismColor
        "reflections" -> prefs.reflectionsColor
        "flow" -> prefs.flowColor
        "typograph" -> prefs.typographColor
        "nike" -> prefs.nikeColor
        else -> ""
    }

    fun save(prefs: Prefs, mode: String, color: String) {
        when (mode) {
            "prism" -> prefs.prismColor = color
            "reflections" -> prefs.reflectionsColor = color
            "flow" -> prefs.flowColor = color
            "typograph" -> prefs.typographColor = color
            "nike" -> prefs.nikeColor = color
        }
    }

    fun title(s: Strings, mode: String): String = when (mode) {
        "prism" -> s.prismFinish
        "reflections" -> s.reflectionsFinish
        "flow" -> s.flowFinish
        "typograph" -> s.typographFinish
        "nike" -> s.nikeFinish
        else -> ""
    }

    fun label(s: Strings, mode: String, color: String): String = when (mode) {
        "prism" -> s.prismColors[color] ?: color
        "reflections" -> s.reflectionsColors[color] ?: color
        "flow" -> s.flowPalettes[color] ?: color
        "typograph" -> s.typographPalettes[color] ?: color
        "nike" -> s.nikePalettes[color] ?: color
        else -> color
    }

    fun swatch(mode: String, color: String): Color? {
        val rgb = when (mode) {
            "prism" -> PrismFinish.of(color).warm
            "reflections" -> ReflectionsFinish.of(color).warm
            "flow" -> FlowPalette.of(color).corona
            "typograph" -> TypographPalette.of(color).dial
            "nike" -> NikePalette.of(color).color
            else -> return null
        }
        return Color(0xFF000000.toInt() or rgb)
    }
}

/** Which screen saver is showing; the remote changes it in the preview. */
@Stable
class SaverState(context: Context, mode: String) {
    var mode by mutableStateOf(if (mode == "aerial" && !isOnline(context)) "landscapes" else mode)

    /** Left/Right on the remote: the next or previous aerial or photo, as on Apple TV. */
    val skips = MutableSharedFlow<Int>(extraBufferCapacity = 4)

    /** Debug: shots, photos and clock layouts change every few seconds, to check them quickly. */
    var fast = false

    /** Debug overrides for testing specific clock sizes/faces/colors straight from adb. */
    var clockOverride: String? = null
    var faceOverride: String? = null
    var materialOverride: String? = null
    var colorOverride: String? = null
    var textOverride: String? = null

    /** Live color shown in preview or color-picker mode (empty = read persisted pref). */
    var color by mutableStateOf("")

    /** Live clock face cycled during clock-preview mode (null = read persisted pref). */
    var liveFace by mutableStateOf<String?>(null)

    /** True when opened from Settings -> Choose Colour to preview & pick a saver's colorways live. */
    var colorPicker = false

    /** True when opened from Settings -> Clock -> Full-Screen Preview to compare clock faces live. */
    var clockPreview = false

    /** In the picker: OK has chosen the saver, color, or clock face on screen. */
    var chosen by mutableStateOf(false)
}

/**
 * The screen saver on screen, Glass's own or the system's, for the iPhone app's next, previous and
 * stop: the same as Left, Right and any other button on the remote.
 */
object ShowingSaver {
    var state by mutableStateOf<SaverState?>(null)
        private set
    private var stop: (() -> Unit)? = null

    fun shown(state: SaverState, stop: () -> Unit) {
        this.state = state
        this.stop = stop
    }

    fun gone(state: SaverState) {
        if (this.state !== state) return
        this.state = null
        stop = null
    }

    fun skip(step: Int): Boolean = state?.skips?.tryEmit(step) == true

    fun stop(): Boolean = stop?.let { it(); true } ?: false
}

/** Picks the screen saver from settings; shared by the in-launcher saver and the system DreamService. */
@Composable
fun ScreensaverHost(state: SaverState? = null, preview: Boolean = false) {
    val context = LocalContext.current
    val prefs = GlassApp.instance.prefs
    val saver = state ?: remember { SaverState(context, prefs.saver) }
    val clock = SaverClock.of(saver.clockOverride ?: prefs.saverClock)
    val face = SaverClockFace.of(saver.faceOverride ?: saver.liveFace ?: prefs.saverClockFace)
    val material = SaverClockMaterial.of(saver.materialOverride ?: prefs.saverClockMaterial)
    CompositionLocalProvider(
        LocalStrings provides stringsFor(prefs.language),
        LocalSaverClockFace provides face,
        LocalSaverClockMaterial provides material,
        LocalDebugRailsText provides saver.textOverride,
    ) {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            // Switching savers dips through black, except self-revealing savers that bloom in directly.
            val dip = remember { Animatable(if (saver.mode in SELF_REVEALING_SAVERS) 0f else 1f) }
            LaunchedEffect(saver.mode) {
                if (saver.mode in SELF_REVEALING_SAVERS) {
                    dip.snapTo(0f)
                } else {
                    dip.snapTo(1f)
                    dip.animateTo(0f, tween(240, easing = Motion.StrongEaseOut))
                }
            }
            val showCaption = !preview && !saver.colorPicker && !saver.clockPreview
            val activeColor = saver.color.ifEmpty { SaverColors.current(prefs, saver.mode) }
            key(saver.mode) {
                when (saver.mode) {
                    "aerial" -> AerialSaver(
                        uhd = prefs.aerialQuality == "uhd",
                        clock = clock,
                        skips = saver.skips,
                        fast = saver.fast,
                        onFail = { saver.mode = "landscapes" },
                    )
                    "landscapes" -> LandscapesSaver(clock, saver.skips, saver.fast, onEmpty = { saver.mode = "liquid" })
                    "portraits" -> PortraitsSaver(clock, saver.skips, saver.fast, onEmpty = { saver.mode = "liquid" })
                    "dynamic" -> DynamicSaver(prefs.dynamicWallpaper, clock, saver.skips, saver.fast, onEmpty = { saver.mode = "liquid" })
                    "liquid" -> LiquidSaver(WAVE_PALETTES[prefs.wallpaper] ?: WAVE_PALETTES.getValue("tahoe"), clock)
                    "flow" -> FlowSaver(activeColor, saver.skips, showCaption, onColorChange = { prefs.flowColor = it; saver.color = it })
                    "typograph" -> TypographSaver(activeColor, saver.skips, showCaption, onColorChange = { prefs.typographColor = it; saver.color = it })
                    "nike" -> NikeSaver(activeColor, saver.skips, showCaption, onColorChange = { prefs.nikeColor = it; saver.color = it })
                    "reflections" -> ReflectionsSaver(activeColor, saver.skips, showCaption, onColorChange = { prefs.reflectionsColor = it; saver.color = it })
                    "prism" -> PrismSaver(activeColor, clock, saver.skips, showCaption, onColorChange = { prefs.prismColor = it; saver.color = it })
                    else -> StandBySaver()
                }
            }
            Box(Modifier.fillMaxSize().drawBehind { if (dip.value > 0.002f) drawRect(Color.Black.copy(alpha = dip.value)) })
            if (preview || saver.colorPicker || saver.clockPreview) {
                PreviewHint(
                    mode = saver.mode,
                    color = activeColor,
                    face = face,
                    material = material,
                    colorPicker = saver.colorPicker,
                    clockPreview = saver.clockPreview,
                    chosen = saver.chosen,
                )
            }
        }
    }
}

/**
 * The picker's caption: which saver this is and how to step through them. It shows when the
 * picker opens and after each switch, then fades away so the saver can be judged on its own.
 * Once OK has chosen one, it comes back with a check mark until the picker closes.
 */
@Composable
private fun BoxScope.PreviewHint(
    mode: String,
    color: String,
    face: SaverClockFace,
    material: SaverClockMaterial,
    colorPicker: Boolean,
    clockPreview: Boolean,
    chosen: Boolean,
) {
    val strings = LocalStrings.current
    val shown = remember { Animatable(0f) }
    LaunchedEffect(mode, color, face, material, chosen) {
        shown.animateTo(1f, tween(if (chosen) 180 else 240, easing = Motion.StrongEaseOut))
        if (chosen) return@LaunchedEffect
        delay(3500)
        shown.animateTo(0f, tween(500, easing = Motion.StrongEaseOut))
    }
    val arrows = if (chosen) 0f else 1f
    val hasColors = !clockPreview && SaverColors.hasColors(mode)
    val ids = SaverColors.ids(mode)
    val colorIdx = ids.indexOf(color).coerceAtLeast(0)
    val colorLabel = if (hasColors) SaverColors.label(strings, mode, color) else ""
    val swatch = if (hasColors) SaverColors.swatch(mode, color) else null
    val faceLabel = strings.clockFaces[face.id] ?: face.id
    val materialLabel = if (material == SaverClockMaterial.Solid) strings.clockSolid else strings.clockGlass

    Row(
        Modifier
            .align(Alignment.BottomCenter)
            // Above the aerials' location line.
            .padding(bottom = 80.dp)
            .graphicsLayer {
                alpha = shown.value
                translationY = (1f - shown.value) * 12.dp.toPx()
                compositingStrategy = CompositingStrategy.ModulateAlpha
            }
            .background(Color(0xFF0B0B12).copy(alpha = 0.72f), CircleShape)
            .border(1.dp, Color.White.copy(alpha = 0.18f), CircleShape)
            .padding(horizontal = 26.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BasicText("‹", Modifier.graphicsLayer { alpha = arrows }, style = HintArrow)
        Column(Modifier.padding(horizontal = 22.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                when {
                    clockPreview -> {
                        BasicText(faceLabel, style = HintTitle)
                        BasicText("  ·  ", style = HintTitle.copy(color = Color.White.copy(alpha = 0.5f)))
                        BasicText(materialLabel, style = HintTitle.copy(color = Color.White.copy(alpha = 0.85f)))
                    }
                    colorPicker -> {
                        if (swatch != null) {
                            Box(
                                Modifier
                                    .padding(end = 8.dp)
                                    .size(10.dp)
                                    .background(swatch, CircleShape)
                                    .border(1.dp, Color.White.copy(alpha = 0.55f), CircleShape),
                            )
                        }
                        BasicText(colorLabel, style = HintTitle)
                    }
                    else -> {
                        BasicText(strings.savers[mode] ?: mode, style = HintTitle)
                        if (hasColors) {
                            BasicText("  ·  ", style = HintTitle.copy(color = Color.White.copy(alpha = 0.5f)))
                            if (swatch != null) {
                                Box(
                                    Modifier
                                        .padding(end = 6.dp)
                                        .size(9.dp)
                                        .background(swatch, CircleShape)
                                        .border(1.dp, Color.White.copy(alpha = 0.5f), CircleShape),
                                )
                            }
                            BasicText(colorLabel, style = HintTitle.copy(color = Color.White.copy(alpha = 0.85f)))
                        }
                    }
                }
            }
            if (chosen) {
                BasicText("✓  ${strings.chosen}", Modifier.padding(top = 2.dp), style = HintLine.copy(color = HintCheck))
            } else {
                val hint = when {
                    clockPreview -> strings.clockPreviewHint
                    colorPicker && ids.isNotEmpty() -> "${colorIdx + 1} / ${ids.size}  ·  ${strings.previewHint}"
                    hasColors -> "${strings.previewColorHint}  ·  ${strings.previewHint}"
                    else -> strings.previewHint
                }
                BasicText(hint, Modifier.padding(top = 2.dp), style = HintLine)
            }
        }
        BasicText("›", Modifier.graphicsLayer { alpha = arrows }, style = HintArrow)
    }
}

private val HintTitle = TextStyle(fontFamily = TextFont, fontWeight = FontWeight.SemiBold, fontSize = 17.sp, color = Color.White)
private val HintLine = TextStyle(fontFamily = TextFont, fontWeight = FontWeight.Medium, fontSize = 12.5.sp, color = Color.White.copy(alpha = 0.65f))
private val HintCheck = Color(0xFF5BE37D)
private val HintArrow = TextStyle(fontFamily = TextFont, fontWeight = FontWeight.Medium, fontSize = 30.sp, color = Color.White.copy(alpha = 0.85f))

/** macOS-style live wallpaper: the home wallpaper's glass waves, slowly moving. */
@Composable
fun LiquidSaver(palette: WavePalette, clock: SaverClock) {
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(factory = { LiquidGlView(it, palette) }, modifier = Modifier.fillMaxSize())
        when (clock) {
            SaverClock.Big -> FadingClock(ClockLayout.Center, entering = true, animateMount = true, mountDelayMs = 40L) { 1f }
            SaverClock.Small -> SmallClockOnTimer()
            SaverClock.Off -> Unit
        }
    }
}

/** iOS StandBy: a huge clock on black that turns red at night and drifts a little every minute. */
@Composable
fun StandBySaver() {
    val context = LocalContext.current
    val strings = LocalStrings.current
    val reduced = remember(context) { Motion.isReducedMotion(context) }
    val timeAnim = remember { Animatable(0f) }
    val dateAnim = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        if (reduced) {
            coroutineScope {
                launch { timeAnim.animateTo(1f, tween(180, easing = Motion.StrongEaseOut)) }
                launch { dateAnim.animateTo(1f, tween(180, easing = Motion.StrongEaseOut)) }
            }
        } else {
            coroutineScope {
                launch { timeAnim.animateTo(1f, tween(320, easing = Motion.StrongEaseOut)) }
                launch {
                    delay(55L)
                    dateAnim.animateTo(1f, tween(260, easing = Motion.StrongEaseOut))
                }
            }
        }
    }
    val now by rememberMinute()
    val cal = remember { Calendar.getInstance() }
    val hour = remember(now) { cal.apply { timeInMillis = now }.get(Calendar.HOUR_OF_DAY) }
    val night = hour >= 22 || hour < 7
    // Small per-minute drift against burn-in, eased so it never jumps.
    val minute = now / 60_000
    val dx by animateFloatAsState((sin(minute * 1.7) * 14).toFloat(), tween(4000), label = "dx")
    val dy by animateFloatAsState((sin(minute * 2.3 + 1) * 10).toFloat(), tween(4000), label = "dy")
    val fill = if (night) {
        Brush.verticalGradient(listOf(Color(0xFFFF5146), Color(0xFFB3261E)))
    } else {
        Brush.verticalGradient(listOf(Color.White, Color(0xFFDADCE6)))
    }
    Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
        Column(Modifier.offset(dx.dp, dy.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            BasicText(
                formatDate(strings, now),
                Modifier.graphicsLayer {
                    val p = dateAnim.value
                    alpha = p
                    if (!reduced) translationY = (1f - p) * 6.dp.toPx()
                    compositingStrategy = CompositingStrategy.ModulateAlpha
                },
                style = TextStyle(
                    fontFamily = TextFont,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 34.sp,
                    color = if (night) Color(0xFFB3261E) else Color.White.copy(alpha = 0.7f),
                ),
            )
            BasicText(
                formatTime(context, now),
                Modifier
                    .offset(y = (-14).dp)
                    .graphicsLayer {
                        val p = timeAnim.value
                        alpha = p
                        if (!reduced) {
                            val s = 0.94f + 0.06f * p
                            scaleX = s
                            scaleY = s
                            translationY = (1f - p) * 10.dp.toPx()
                        }
                        compositingStrategy = CompositingStrategy.ModulateAlpha
                    },
                style = TextStyle(
                    brush = fill,
                    fontFamily = DisplayFont,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 220.sp,
                    letterSpacing = (-5).sp,
                    fontFeatureSettings = "tnum",
                ),
            )
        }
    }
}
