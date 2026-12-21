package com.andrej.glasstv.screensaver

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.PixelFormat
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.util.Log
import android.view.Choreographer
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.andrej.glasstv.BuildConfig
import com.andrej.glasstv.ui.LocalStrings
import com.andrej.glasstv.ui.Motion
import com.andrej.glasstv.ui.damageBounds
import com.andrej.glasstv.ui.rememberMinute
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.util.Calendar
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** Official Apple Watch metallic & anodized finishes for the Reflections dial; default is [Iridescent]. */
enum class ReflectionsFinish(
    val id: String,
    val cool: Int,
    val warm: Int,
    val mint: Int,
    val deep: Int,
    val handTint: Int,
) {
    Iridescent("iridescent", cool = 0x5C78CE, warm = 0xD2AC7E, mint = 0x3FD6A0, deep = 0x020305, handTint = 0xB8E0D4),
    Silver("silver", cool = 0x9CA9BC, warm = 0xE6ECF5, mint = 0xCBD5E2, deep = 0x06080C, handTint = 0xECEFF4),
    Natural("natural", cool = 0x8F8A82, warm = 0xD7CEBE, mint = 0xB8B0A2, deep = 0x090806, handTint = 0xE4DDD0),
    Gold("gold", cool = 0xAA8036, warm = 0xF5DF9E, mint = 0xD8AE58, deep = 0x0B0702, handTint = 0xF5E3B6),
    Rose("rose", cool = 0xAF706B, warm = 0xF4CBC0, mint = 0xD6948A, deep = 0x0D0606, handTint = 0xF4D0C5),
    Slate("slate", cool = 0x4E5766, warm = 0x9CA6B5, mint = 0x6D788A, deep = 0x040508, handTint = 0xCFD6E0),
    JetBlack("jet_black", cool = 0x181B22, warm = 0xDCE5F0, mint = 0x566070, deep = 0x000000, handTint = 0xE2E8F0),
    Starlight("starlight", cool = 0xAEA79C, warm = 0xF3ECE0, mint = 0xD4CCC0, deep = 0x090807, handTint = 0xF2ECE2),
    LakeGreen("lake_green", cool = 0x1D5C54, warm = 0x76B8A8, mint = 0x2E8C7D, deep = 0x020908, handTint = 0xA8DDD2),
    Emerald("emerald", cool = 0x1F805E, warm = 0x88E5BE, mint = 0x34B888, deep = 0x020B07, handTint = 0xADE5CD),
    Denim("denim", cool = 0x3D5578, warm = 0x9BB4D4, mint = 0x5A78A4, deep = 0x04070D, handTint = 0xC2D4EC),
    Cobalt("cobalt", cool = 0x2D56C8, warm = 0x8EB8FF, mint = 0x467CF0, deep = 0x030714, handTint = 0xB2CEFF),
    Plum("plum", cool = 0x5A2E5E, warm = 0xCE95C8, mint = 0x8A4E92, deep = 0x09040B, handTint = 0xDFBEE0),
    Crimson("crimson", cool = 0x8E1E2C, warm = 0xF0888E, mint = 0xC83848, deep = 0x0D0304, handTint = 0xF4B8BC),
    Tangerine("tangerine", cool = 0xA84B20, warm = 0xF8B878, mint = 0xE07238, deep = 0x0D0502, handTint = 0xF8D2AE),
    Chartreuse("chartreuse", cool = 0x6E8E26, warm = 0xDDF27E, mint = 0xA6C83A, deep = 0x070A02, handTint = 0xDFF0A6);

    companion object {
        val IDS = entries.map { it.id }
        fun of(pref: String) = entries.firstOrNull { it.id == pref } ?: Iridescent
    }
}

/**
 * watchOS 11 "Reflections" screen saver at native 1080p: 104 sculpted 3D machined-metal radial
 * prism bars shimmering under a 3-light virtual studio reflection dome with adaptive 4x center
 * supersampling (zero moiré), topped with sculpted chamfered metallic baton hands and a razor-thin
 * sweeping white seconds hand. Left/Right step smoothly through all 16 Apple Watch finishes.
 */
@Composable
fun ReflectionsSaver(color: String, skips: Flow<Int>, showCaption: Boolean = true, onColorChange: (String) -> Unit) {
    val context = LocalContext.current
    val strings = LocalStrings.current
    val reduced = remember(context) { Motion.isReducedMotion(context) }
    val dialReady = remember { mutableStateOf(false) }
    var finishIndex by remember { mutableIntStateOf(ReflectionsFinish.of(color).ordinal) }
    var caption by remember { mutableStateOf<String?>(null) }
    var changeCount by remember { mutableIntStateOf(0) }
    LaunchedEffect(color) { finishIndex = ReflectionsFinish.of(color).ordinal }
    val finish = ReflectionsFinish.entries[finishIndex]
    val handTint by animateColorAsState(Color(0xFF000000.toInt() or finish.handTint), tween(420, easing = Motion.StrongEaseOut), label = "reflHandTint")

    LaunchedEffect(skips) {
        skips.collect { step ->
            val next = (finishIndex + step).mod(ReflectionsFinish.entries.size)
            finishIndex = next
            val selected = ReflectionsFinish.entries[next]
            onColorChange(selected.id)
            changeCount++
        }
    }
    LaunchedEffect(changeCount) {
        if (changeCount == 0) return@LaunchedEffect
        caption = strings.reflectionsColors[finish.id] ?: finish.id
        delay(3_500)
        caption = null
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(
            factory = { ReflectionsGlView(it, finish, reducedMotion = reduced, onFirstFrame = { dialReady.value = true }) },
            update = { it.setFinish(finish) },
            modifier = Modifier.fillMaxSize(),
        )
        ReflectionsHands(handTint, dialReady, reduced)
        if (showCaption) {
            Crossfade(
                caption,
                modifier = Modifier.align(Alignment.BottomStart).padding(start = 48.dp, bottom = 36.dp),
                animationSpec = tween(260, easing = Motion.StrongEaseOut),
                label = "reflectionsCaption",
            ) { text ->
                if (text != null) BasicText(text, style = PoiStyle, maxLines = 1)
            }
        }
    }
}

/**
 * Luxury sculpted chamfered metallic analog hands + multi-ring machined center pinion.
 * Split into a 0 fps minute layer (hour/minute batons + pinion) and a GPU-rotated seconds needle
 * inside a tight [damageBounds] square so HWUI avoids re-recording the blades every frame.
 */
@Composable
internal fun ReflectionsHands(handTint: Color, dialReady: State<Boolean>, reduced: Boolean) {
    val glass = LocalSaverClockMaterial.current == SaverClockMaterial.Glass
    val minuteNow by rememberMinute()
    val secNow = rememberWatchMillis(stepMs = 33L)
    val handsProg = remember { Animatable(0f) }
    val secProg = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        withTimeoutOrNull(140L) { snapshotFlow { dialReady.value }.first { it } }
        if (reduced) {
            coroutineScope {
                launch { handsProg.animateTo(1f, tween(180, easing = Motion.StrongEaseOut)) }
                launch { secProg.animateTo(1f, tween(180, easing = Motion.StrongEaseOut)) }
            }
        } else {
            coroutineScope {
                launch {
                    delay(45L)
                    handsProg.animateTo(1f, tween(360, easing = Motion.StrongEaseOut))
                }
                launch {
                    delay(105L)
                    secProg.animateTo(1f, tween(300, easing = Motion.StrongEaseOut))
                }
            }
        }
    }
    val cal = remember { Calendar.getInstance() }
    val secCal = remember { Calendar.getInstance() }
    val bladePath = remember { Path() }
    Box(Modifier.fillMaxSize()) {
        // 1) Sculpted hour & minute batons + machined center pinion (redrawn once per minute).
        Spacer(
            Modifier
                .fillMaxSize()
                .drawWithCache {
                    val center = Offset(size.width / 2f, size.height / 2f)
                    val r = min(size.width, size.height) * 0.448f
                    val hourTip = r * 0.50f
                    val hourBladeW = r * 0.048f
                    val hourNeckW = r * 0.017f
                    val minTip = r * 0.785f
                    val minBladeW = r * 0.040f
                    val minNeckW = r * 0.015f
                    val hourPath = if (glass) Path().also { buildReflectionsBladePath(center, hourTip, hourBladeW, hourNeckW, it) } else null
                    val minPath = if (glass) Path().also { buildReflectionsBladePath(center, minTip, minBladeW, minNeckW, it) } else null
                    val hourShadow = hourPath?.let { ClockGlass.buildHandShadow(it.asAndroidPath(), density, isSmall = false) }
                    val minShadow = minPath?.let { ClockGlass.buildHandShadow(it.asAndroidPath(), density, isSmall = false) }
                    val rotMatrix = android.graphics.Matrix()
                    val rotatedAndroid = android.graphics.Path()
                    val rotatedCompose = Path()
                    val worldDy = 3.8.dp.toPx()
                    onDrawBehind {
                        val hp = handsProg.value.coerceIn(0f, 1f)
                        if (hp <= 0.001f) return@onDrawBehind

                        cal.timeInMillis = minuteNow
                        val hour = cal.get(Calendar.HOUR)
                        val minute = cal.get(Calendar.MINUTE)

                        val handAlpha = if (reduced) hp else (hp * 1.65f).coerceIn(0f, 1f)
                        val handScale = if (reduced) 1f else 0.93f + 0.07f * hp
                        val handSweep = if (reduced) 0f else 1f - hp

                        val hourDeg = (hour + minute / 60f) * 30f - 14f * handSweep
                        val minuteDeg = minute * 6f - 26f * handSweep

                        val hubOuter = r * 0.024f
                        val hubChamfer = r * 0.017f
                        val hubInner = r * 0.0095f

                        scale(handScale, handScale, center) {
                            drawReflectionsBaton(
                                center = center,
                                degrees = hourDeg,
                                tip = hourTip,
                                bladeW = hourBladeW,
                                neckW = hourNeckW,
                                tint = handTint,
                                alpha = handAlpha,
                                path = bladePath,
                                glass = glass,
                                handPath = hourPath,
                                handShadow = hourShadow,
                                rotMatrix = rotMatrix,
                                rotatedAndroid = rotatedAndroid,
                                rotatedCompose = rotatedCompose,
                                worldDy = worldDy,
                            )
                            drawReflectionsBaton(
                                center = center,
                                degrees = minuteDeg,
                                tip = minTip,
                                bladeW = minBladeW,
                                neckW = minNeckW,
                                tint = handTint,
                                alpha = handAlpha,
                                path = bladePath,
                                glass = glass,
                                handPath = minPath,
                                handShadow = minShadow,
                                rotMatrix = rotMatrix,
                                rotatedAndroid = rotatedAndroid,
                                rotatedCompose = rotatedCompose,
                                worldDy = worldDy,
                            )

                            // Multi-ring machined center pinion: soft shadow -> brushed white ring -> steel chamfer -> dark jewel pinhole.
                            val shadowShift = Offset(0.9.dp.toPx(), 1.8.dp.toPx())
                            drawCircle(Color.Black.copy(alpha = 0.40f * handAlpha), radius = hubOuter * 1.18f, center = center + shadowShift)
                            drawCircle(Color(0xFFF5F7F7).copy(alpha = handAlpha), radius = hubOuter, center = center)
                            drawCircle(Color(0xFFB4BDC4).copy(alpha = handAlpha), radius = hubChamfer, center = center, style = Stroke(0.7.dp.toPx()))
                            drawCircle(Color(0xFF090C10).copy(alpha = handAlpha), radius = hubInner, center = center)
                        }
                    }
                },
        )

        // 2) Sweeping pure white seconds needle rotated purely on the GPU inside tight damageBounds.
        Box(
            Modifier
                .align(Alignment.Center)
                .fillMaxHeight()
                .aspectRatio(1f)
                .damageBounds(0.dp, 0.dp, 0.dp, 0.dp),
        ) {
            Canvas(
                Modifier
                    .matchParentSize()
                    .graphicsLayer {
                        val sp = secProg.value.coerceIn(0f, 1f)
                        secCal.timeInMillis = secNow.longValue
                        val s = secCal.get(Calendar.SECOND) + secCal.get(Calendar.MILLISECOND) / 1000f
                        rotationZ = s * 6f - (if (reduced) 0f else 18f * (1f - sp))
                        alpha = sp
                        val secScale = if (reduced) 1f else 0.96f + 0.04f * sp
                        scaleX = secScale
                        scaleY = secScale
                        transformOrigin = TransformOrigin.Center
                        compositingStrategy = CompositingStrategy.ModulateAlpha
                    },
            ) {
                val center = Offset(size.width * 0.5f, size.height * 0.5f)
                val r = min(size.width, size.height) * 0.448f
                val hubOuter = r * 0.024f
                val hubInner = r * 0.0095f
                val sw = 1.15.dp.toPx()
                drawLine(
                    color = Color.Black.copy(alpha = 0.46f),
                    start = Offset(center.x + 0.8.dp.toPx(), center.y + r * 0.105f + 1.5.dp.toPx()),
                    end = Offset(center.x + 0.8.dp.toPx(), center.y - r * 0.81f + 1.5.dp.toPx()),
                    strokeWidth = sw * 1.9f,
                    cap = StrokeCap.Round,
                )
                drawLine(
                    color = Color.White,
                    start = Offset(center.x, center.y + r * 0.105f),
                    end = Offset(center.x, center.y - r * 0.81f),
                    strokeWidth = sw,
                    cap = StrokeCap.Round,
                )
                drawCircle(Color.White, radius = hubOuter * 0.56f, center = center, style = Stroke(0.6.dp.toPx()))
                drawCircle(Color(0xFF080B0F), radius = hubInner * 0.84f, center = center)
            }
        }
    }
}

/** Sculpted Reflections-style analog clock usable on any screen saver as a [SaverClockFace]. */
@Composable
internal fun AnalogBigClock(
    layout: ClockLayout,
    modifier: Modifier = Modifier.fillMaxSize(),
    handTint: Color = Color(0xFFECEFF4),
    enter: () -> Float = { 1f },
) {
    val context = LocalContext.current
    val staticPreview = LocalStaticClockPreview.current
    val glass = LocalSaverClockMaterial.current == SaverClockMaterial.Glass
    val reduced = remember(context) { Motion.isReducedMotion(context) }
    val minuteNow by rememberMinute()
    val secNow = rememberWatchMillis(stepMs = 33L, active = { !staticPreview })
    val cal = remember { Calendar.getInstance() }
    val secCal = remember { Calendar.getInstance() }
    val bladePath = remember { Path() }
    val rFrac = when (layout) {
        ClockLayout.Center -> 0.380f
        ClockLayout.StackLeft, ClockLayout.StackRight -> 155.52f / 290f
    }
    Box(modifier) {
        // 1) Hour & minute batons + machined center pinion (redrawn once per minute).
        Spacer(
            Modifier
                .fillMaxSize()
                .drawWithCache {
                    val minDim = min(size.width, size.height)
                    val center = when (layout) {
                        ClockLayout.Center -> Offset(size.width * 0.5f, size.height * 0.5f)
                        ClockLayout.StackLeft -> Offset(size.width * 0.25f, size.height * 0.47f)
                        ClockLayout.StackRight -> Offset(size.width * 0.75f, size.height * 0.47f)
                    }
                    val r = when (layout) {
                        ClockLayout.Center -> minDim * 0.380f
                        ClockLayout.StackLeft, ClockLayout.StackRight -> minDim * 0.288f
                    }
                    val hourTip = r * 0.50f
                    val hourBladeW = r * 0.048f
                    val hourNeckW = r * 0.017f
                    val minTip = r * 0.785f
                    val minBladeW = r * 0.040f
                    val minNeckW = r * 0.015f
                    val hourPath = if (glass) Path().also { buildReflectionsBladePath(center, hourTip, hourBladeW, hourNeckW, it) } else null
                    val minPath = if (glass) Path().also { buildReflectionsBladePath(center, minTip, minBladeW, minNeckW, it) } else null
                    val hourShadow = hourPath?.let { ClockGlass.buildHandShadow(it.asAndroidPath(), density, isSmall = false) }
                    val minShadow = minPath?.let { ClockGlass.buildHandShadow(it.asAndroidPath(), density, isSmall = false) }
                    val rotMatrix = android.graphics.Matrix()
                    val rotatedAndroid = android.graphics.Path()
                    val rotatedCompose = Path()
                    val worldDy = 3.8.dp.toPx()
                    onDrawBehind {
                        val p = enter().coerceIn(0f, 1f)
                        val sweep = if (reduced) 0f else 1f - p

                        cal.timeInMillis = minuteNow
                        val hour = cal.get(Calendar.HOUR)
                        val minute = cal.get(Calendar.MINUTE)

                        val hourDeg = (hour + minute / 60f) * 30f - 12f * sweep
                        val minuteDeg = minute * 6f - 22f * sweep

                        val hubOuter = r * 0.024f
                        val hubChamfer = r * 0.017f
                        val hubInner = r * 0.0095f

                        drawReflectionsBaton(
                            center = center,
                            degrees = hourDeg,
                            tip = hourTip,
                            bladeW = hourBladeW,
                            neckW = hourNeckW,
                            tint = handTint,
                            alpha = 1f,
                            path = bladePath,
                            glass = glass,
                            handPath = hourPath,
                            handShadow = hourShadow,
                            rotMatrix = rotMatrix,
                            rotatedAndroid = rotatedAndroid,
                            rotatedCompose = rotatedCompose,
                            worldDy = worldDy,
                        )
                        drawReflectionsBaton(
                            center = center,
                            degrees = minuteDeg,
                            tip = minTip,
                            bladeW = minBladeW,
                            neckW = minNeckW,
                            tint = handTint,
                            alpha = 1f,
                            path = bladePath,
                            glass = glass,
                            handPath = minPath,
                            handShadow = minShadow,
                            rotMatrix = rotMatrix,
                            rotatedAndroid = rotatedAndroid,
                            rotatedCompose = rotatedCompose,
                            worldDy = worldDy,
                        )

                        val shadowShift = Offset(0.9.dp.toPx(), 1.8.dp.toPx())
                        drawCircle(Color.Black.copy(alpha = 0.40f), radius = hubOuter * 1.18f, center = center + shadowShift)
                        drawCircle(Color(0xFFF5F7F7), radius = hubOuter, center = center)
                        drawCircle(Color(0xFFB4BDC4), radius = hubChamfer, center = center, style = Stroke(0.7.dp.toPx()))
                        drawCircle(Color(0xFF090C10), radius = hubInner, center = center)
                    }
                },
        )

        // 2) Sweeping white seconds needle rotated purely on the GPU inside tight damageBounds.
        val secBoxMod = when (layout) {
            ClockLayout.Center -> Modifier.align(Alignment.Center).fillMaxHeight().aspectRatio(1f)
            ClockLayout.StackLeft -> Modifier.align(Alignment.TopStart).offset(95.dp, 108.8.dp).size(290.dp)
            ClockLayout.StackRight -> Modifier.align(Alignment.TopEnd).offset((-95).dp, 108.8.dp).size(290.dp)
        }
        Box(secBoxMod.damageBounds(0.dp, 0.dp, 0.dp, 0.dp)) {
            Canvas(
                Modifier
                    .matchParentSize()
                    .graphicsLayer {
                        val p = enter().coerceIn(0f, 1f)
                        secCal.timeInMillis = secNow.longValue
                        val s = secCal.get(Calendar.SECOND) + secCal.get(Calendar.MILLISECOND) / 1000f
                        rotationZ = s * 6f - (if (reduced) 0f else 16f * (1f - p))
                        transformOrigin = TransformOrigin.Center
                    },
            ) {
                val center = Offset(size.width * 0.5f, size.height * 0.5f)
                val r = min(size.width, size.height) * rFrac
                val hubOuter = r * 0.024f
                val hubInner = r * 0.0095f
                val sw = 1.45.dp.toPx()
                drawLine(
                    color = Color.Black.copy(alpha = 0.66f),
                    start = Offset(center.x + 0.8.dp.toPx(), center.y + r * 0.105f + 1.5.dp.toPx()),
                    end = Offset(center.x + 0.8.dp.toPx(), center.y - r * 0.81f + 1.5.dp.toPx()),
                    strokeWidth = sw * 2.1f,
                    cap = StrokeCap.Round,
                )
                drawLine(
                    color = Color.White,
                    start = Offset(center.x, center.y + r * 0.105f),
                    end = Offset(center.x, center.y - r * 0.81f),
                    strokeWidth = sw,
                    cap = StrokeCap.Round,
                )
                drawCircle(Color.White, radius = hubOuter * 0.56f, center = center, style = Stroke(0.6.dp.toPx()))
                drawCircle(Color(0xFF080B0F), radius = hubInner * 0.84f, center = center)
            }
        }
    }
}

/** Compact Reflections-style analog dial for the gliding small corner clock mode. */
@Composable
internal fun AnalogSmallClockContent(active: () -> Boolean) {
    val glass = LocalSaverClockMaterial.current == SaverClockMaterial.Glass
    val now by rememberMinute()
    val secNow = rememberWatchMillis(stepMs = 33L, active = active)
    val cal = remember { Calendar.getInstance() }
    val secCal = remember { Calendar.getInstance() }
    val bladePath = remember { Path() }
    val dialPath = remember { Path() }

    val smallPad = 20.dp
    Box(Modifier.size(104.dp), contentAlignment = Alignment.Center) {
        // 1) Crystal Liquid Glass or classic solid dial bezel, 12 ticks, hour/minute batons, and hub (0 fps).
        Spacer(
            Modifier
                .requiredSize(104.dp + smallPad * 2)
                .drawWithCache {
                    val center = Offset(size.width * 0.5f, size.height * 0.5f)
                    val r = 104.dp.toPx() * 0.48f
                    val dialRect = Rect(center.x - r, center.y - r, center.x + r, center.y + r)
                    dialPath.reset()
                    dialPath.addOval(dialRect)
                    val dialShadow = if (glass) ClockGlass.buildSmallClockShadow(dialPath.asAndroidPath(), density) else null
                    val hourTip = r * 0.52f
                    val hourBladeW = r * 0.088f
                    val hourNeckW = r * 0.032f
                    val minTip = r * 0.78f
                    val minBladeW = r * 0.072f
                    val minNeckW = r * 0.028f
                    val hourPath = if (glass) Path().also { buildReflectionsBladePath(center, hourTip, hourBladeW, hourNeckW, it) } else null
                    val minPath = if (glass) Path().also { buildReflectionsBladePath(center, minTip, minBladeW, minNeckW, it) } else null
                    val hourShadow = hourPath?.let { ClockGlass.buildHandShadow(it.asAndroidPath(), density, isSmall = true) }
                    val minShadow = minPath?.let { ClockGlass.buildHandShadow(it.asAndroidPath(), density, isSmall = true) }
                    val rotMatrix = android.graphics.Matrix()
                    val rotatedAndroid = android.graphics.Path()
                    val rotatedCompose = Path()
                    val worldDy = 1.6.dp.toPx()
                    val tickShadowDy = 0.5.dp.toPx()
                    onDrawBehind {
                        if (glass) {
                            drawGlassShadow(dialPath, dialShadow)
                            clipPath(dialPath) {
                                drawCircle(
                                    Brush.verticalGradient(
                                        0.00f to Color.White.copy(alpha = 0.24f),
                                        0.36f to Color.White.copy(alpha = 0.04f),
                                        0.72f to Color.Transparent,
                                        1.00f to Color.White.copy(alpha = 0.16f),
                                        startY = center.y - r,
                                        endY = center.y + r,
                                    ),
                                    radius = r,
                                    center = center,
                                )
                                drawCircle(
                                    Brush.linearGradient(
                                        0.00f to Color.White.copy(alpha = 0.42f),
                                        0.45f to Color.White.copy(alpha = 0.10f),
                                        1.00f to Color.White.copy(alpha = 0.28f),
                                        start = dialRect.topLeft,
                                        end = dialRect.bottomRight,
                                    ),
                                    radius = r,
                                    center = center,
                                    style = Stroke(2.6.dp.toPx()),
                                )
                                drawCircle(
                                    Brush.linearGradient(
                                        0.00f to Color(0xFFB4F0FF).copy(alpha = 0.34f),
                                        0.38f to Color.Transparent,
                                        0.66f to Color.Transparent,
                                        1.00f to Color(0xFFFFEBC8).copy(alpha = 0.28f),
                                        start = dialRect.topLeft,
                                        end = dialRect.bottomRight,
                                    ),
                                    radius = r,
                                    center = center,
                                    style = Stroke(1.4.dp.toPx()),
                                )
                            }
                            clipPath(dialPath, ClipOp.Difference) {
                                drawCircle(
                                    Color(0xFF080D16).copy(alpha = 0.22f),
                                    radius = r,
                                    center = center,
                                    style = Stroke(1.5.dp.toPx()),
                                )
                            }
                            drawCircle(
                                Brush.linearGradient(
                                    0.00f to Color.White.copy(alpha = 0.96f),
                                    0.45f to Color.White.copy(alpha = 0.44f),
                                    1.00f to Color.White.copy(alpha = 0.86f),
                                    start = dialRect.topLeft,
                                    end = dialRect.bottomRight,
                                ),
                                radius = r,
                                center = center,
                                style = Stroke(1.0.dp.toPx()),
                            )
                        } else {
                            drawCircle(Color(0xFF080A0F).copy(alpha = 0.68f), radius = r, center = center)
                            drawCircle(
                                Brush.linearGradient(
                                    0f to Color.White.copy(alpha = 0.48f),
                                    0.45f to Color.White.copy(alpha = 0.14f),
                                    1f to Color.White.copy(alpha = 0.30f),
                                    start = dialRect.topLeft,
                                    end = dialRect.bottomRight,
                                ),
                                radius = r,
                                center = center,
                                style = Stroke(1.dp.toPx()),
                            )
                        }

                        if (glass) {
                            for (i in 0 until 12) {
                                val cardinal = i % 3 == 0
                                val rad = (i * 30.0 - 90.0) * PI / 180.0
                                val dx = cos(rad).toFloat()
                                val dy = sin(rad).toFloat()
                                val outerR = r * 0.90f
                                val innerR = r * if (cardinal) 0.77f else 0.82f
                                drawLine(
                                    color = Color(0xFF04070E).copy(alpha = 0.46f),
                                    start = Offset(center.x + dx * innerR, center.y + dy * innerR + tickShadowDy),
                                    end = Offset(center.x + dx * outerR, center.y + dy * outerR + tickShadowDy),
                                    strokeWidth = (if (cardinal) 2.2.dp else 1.6.dp).toPx(),
                                    cap = StrokeCap.Round,
                                )
                            }
                        }
                        for (i in 0 until 12) {
                            val cardinal = i % 3 == 0
                            val rad = (i * 30.0 - 90.0) * PI / 180.0
                            val dx = cos(rad).toFloat()
                            val dy = sin(rad).toFloat()
                            val outerR = r * 0.90f
                            val innerR = r * if (cardinal) 0.77f else 0.82f
                            val alphaTick = if (glass) {
                                if (cardinal) 0.90f else 0.52f
                            } else {
                                if (cardinal) 0.92f else 0.46f
                            }
                            drawLine(
                                color = Color.White.copy(alpha = alphaTick),
                                start = Offset(center.x + dx * innerR, center.y + dy * innerR),
                                end = Offset(center.x + dx * outerR, center.y + dy * outerR),
                                strokeWidth = (if (cardinal) 1.4.dp else 0.9.dp).toPx(),
                                cap = StrokeCap.Round,
                            )
                        }

                        cal.timeInMillis = now
                        val hour = cal.get(Calendar.HOUR)
                        val minute = cal.get(Calendar.MINUTE)

                        val hourDeg = (hour + minute / 60f) * 30f
                        val minuteDeg = minute * 6f
                        val tint = Color(0xFFECEFF4)

                        drawReflectionsBaton(
                            center = center,
                            degrees = hourDeg,
                            tip = hourTip,
                            bladeW = hourBladeW,
                            neckW = hourNeckW,
                            tint = tint,
                            alpha = 1f,
                            path = bladePath,
                            glass = glass,
                            handPath = hourPath,
                            handShadow = hourShadow,
                            rotMatrix = rotMatrix,
                            rotatedAndroid = rotatedAndroid,
                            rotatedCompose = rotatedCompose,
                            worldDy = worldDy,
                        )
                        drawReflectionsBaton(
                            center = center,
                            degrees = minuteDeg,
                            tip = minTip,
                            bladeW = minBladeW,
                            neckW = minNeckW,
                            tint = tint,
                            alpha = 1f,
                            path = bladePath,
                            glass = glass,
                            handPath = minPath,
                            handShadow = minShadow,
                            rotMatrix = rotMatrix,
                            rotatedAndroid = rotatedAndroid,
                            rotatedCompose = rotatedCompose,
                            worldDy = worldDy,
                        )

                        val hubOuter = r * 0.055f
                        val hubChamfer = r * 0.038f
                        val hubInner = r * 0.022f
                        drawCircle(Color.Black.copy(alpha = 0.40f), radius = hubOuter * 1.18f, center = center + Offset(0.5.dp.toPx(), 1.dp.toPx()))
                        drawCircle(Color(0xFFF5F7F7), radius = hubOuter, center = center)
                        drawCircle(Color(0xFFB4BDC4), radius = hubChamfer, center = center, style = Stroke(0.5.dp.toPx()))
                        drawCircle(Color(0xFF090C10), radius = hubInner, center = center)
                    }
                },
        )

        // 2) Sweeping white seconds needle rotated purely on the GPU inside tight damageBounds.
        Box(Modifier.matchParentSize().damageBounds(0.dp, 0.dp, 0.dp, 0.dp)) {
            Canvas(
                Modifier
                    .matchParentSize()
                    .graphicsLayer {
                        secCal.timeInMillis = secNow.longValue
                        val s = secCal.get(Calendar.SECOND) + secCal.get(Calendar.MILLISECOND) / 1000f
                        rotationZ = s * 6f
                        transformOrigin = TransformOrigin.Center
                    },
            ) {
                val center = Offset(size.width * 0.5f, size.height * 0.5f)
                val r = min(size.width, size.height) * 0.48f
                val hubOuter = r * 0.055f
                val hubInner = r * 0.022f
                val sw = 0.9.dp.toPx()
                drawLine(
                    color = Color.Black.copy(alpha = 0.46f),
                    start = Offset(center.x + 0.4.dp.toPx(), center.y + r * 0.14f + 0.9.dp.toPx()),
                    end = Offset(center.x + 0.4.dp.toPx(), center.y - r * 0.82f + 0.9.dp.toPx()),
                    strokeWidth = sw * 1.9f,
                    cap = StrokeCap.Round,
                )
                drawLine(
                    color = Color.White,
                    start = Offset(center.x, center.y + r * 0.14f),
                    end = Offset(center.x, center.y - r * 0.82f),
                    strokeWidth = sw,
                    cap = StrokeCap.Round,
                )
                drawCircle(Color.White, radius = hubOuter * 0.56f, center = center, style = Stroke(0.45.dp.toPx()))
                drawCircle(Color(0xFF080B0F), radius = hubInner * 0.84f, center = center)
            }
        }
    }
}

private fun buildReflectionsBladePath(
    center: Offset,
    tip: Float,
    bladeW: Float,
    neckW: Float,
    path: Path,
) {
    val halfNeck = neckW * 0.5f
    val halfBlade = bladeW * 0.5f
    val neckEnd = tip * 0.145f
    val shoulderEnd = tip * 0.195f
    val tipArcY = tip - halfBlade
    val cx = center.x
    val cy = center.y

    // Single seamless sculpted silhouette: slender neck -> graceful tapered shoulder -> parallel baton -> rounded tip.
    path.reset()
    path.moveTo(cx - halfNeck, cy)
    path.lineTo(cx - halfNeck, cy - neckEnd)
    path.cubicTo(
        cx - halfNeck, cy - (neckEnd + shoulderEnd) * 0.5f,
        cx - halfBlade, cy - shoulderEnd + (shoulderEnd - neckEnd) * 0.25f,
        cx - halfBlade, cy - shoulderEnd,
    )
    path.lineTo(cx - halfBlade, cy - tipArcY)
    path.cubicTo(
        cx - halfBlade, cy - tip + halfBlade * 0.44f,
        cx - halfBlade * 0.44f, cy - tip,
        cx, cy - tip,
    )
    path.cubicTo(
        cx + halfBlade * 0.44f, cy - tip,
        cx + halfBlade, cy - tip + halfBlade * 0.44f,
        cx + halfBlade, cy - tipArcY,
    )
    path.lineTo(cx + halfBlade, cy - shoulderEnd)
    path.cubicTo(
        cx + halfBlade, cy - shoulderEnd + (shoulderEnd - neckEnd) * 0.25f,
        cx + halfNeck, cy - (neckEnd + shoulderEnd) * 0.5f,
        cx + halfNeck, cy - neckEnd,
    )
    path.lineTo(cx + halfNeck, cy)
    path.close()
}

private fun DrawScope.drawReflectionsBaton(
    center: Offset,
    degrees: Float,
    tip: Float,
    bladeW: Float,
    neckW: Float,
    tint: Color,
    alpha: Float,
    path: Path,
    glass: Boolean = false,
    handPath: Path? = null,
    handShadow: GlassShadowLayer? = null,
    rotMatrix: android.graphics.Matrix? = null,
    rotatedAndroid: android.graphics.Path? = null,
    rotatedCompose: Path? = null,
    worldDy: Float = 0f,
) {
    val halfBlade = bladeW * 0.5f
    val cx = center.x
    buildReflectionsBladePath(center, tip, bladeW, neckW, path)

    val leftBevel = lerp(tint, Color.White, 0.42f).copy(alpha = alpha)
    val crest = lerp(tint, Color.White, 0.26f).copy(alpha = alpha)
    val bodyTint = tint.copy(alpha = alpha)
    val rightBevel = lerp(tint, Color.Black, 0.14f).copy(alpha = alpha)
    val softEdge = lerp(tint, Color.Black, 0.22f).copy(alpha = alpha)
    val shX = 1.2.dp.toPx()
    val shY = 2.2.dp.toPx()

    if (glass && handPath != null && handShadow != null && rotMatrix != null && rotatedAndroid != null && rotatedCompose != null) {
        rotMatrix.setRotate(degrees, center.x, center.y)
        handPath.asAndroidPath().transform(rotMatrix, rotatedAndroid)
        rotatedCompose.asAndroidPath().set(rotatedAndroid)
        clipPath(rotatedCompose, ClipOp.Difference) {
            translate(0f, worldDy) {
                rotate(degrees, center) {
                    drawImage(
                        image = handShadow.image,
                        srcOffset = IntOffset.Zero,
                        srcSize = IntSize(handShadow.image.width, handShadow.image.height),
                        dstOffset = handShadow.dstOffset,
                        dstSize = handShadow.dstSize,
                        alpha = alpha,
                        filterQuality = FilterQuality.Medium,
                    )
                }
            }
        }
    }

    rotate(degrees, center) {
        if (glass) {
            if (handShadow == null) {
                clipPath(path, ClipOp.Difference) {
                    translate(shX, shY) {
                        drawPath(path, Color.Black.copy(alpha = 0.28f * alpha))
                    }
                }
            }
            drawPath(
                path,
                Brush.horizontalGradient(
                    0.00f to Color.White.copy(alpha = 0.42f * alpha),
                    0.24f to Color.White.copy(alpha = 0.58f * alpha),
                    0.50f to Color.White.copy(alpha = 0.18f * alpha),
                    0.78f to Color.White.copy(alpha = 0.28f * alpha),
                    1.00f to Color.White.copy(alpha = 0.44f * alpha),
                    startX = cx - halfBlade,
                    endX = cx + halfBlade,
                ),
            )
            clipPath(path) {
                drawPath(
                    path,
                    Color.White.copy(alpha = 0.36f * alpha),
                    style = Stroke(1.8.dp.toPx(), join = StrokeJoin.Round),
                )
            }
            clipPath(path, ClipOp.Difference) {
                drawPath(
                    path,
                    Color(0xFF080D16).copy(alpha = 0.20f * alpha),
                    style = Stroke(1.3.dp.toPx(), join = StrokeJoin.Round),
                )
            }
            drawPath(
                path,
                Color.White.copy(alpha = 0.96f * alpha),
                style = Stroke(0.85.dp.toPx(), join = StrokeJoin.Round),
            )
        } else {
            // Soft parallax elevation shadow beneath neck and chamfered blade.
            translate(shX, shY) {
                drawPath(path, Color.Black.copy(alpha = 0.32f * alpha))
            }
            // Faceted 3D brushed-metal ridge shading across the blade width.
            drawPath(
                path,
                Brush.horizontalGradient(
                    0.00f to softEdge,
                    0.18f to leftBevel,
                    0.48f to crest,
                    0.56f to bodyTint,
                    0.86f to rightBevel,
                    1.00f to softEdge,
                    startX = cx - halfBlade,
                    endX = cx + halfBlade,
                ),
            )
            // Whisper-thin specular bevel rim wrapping the sculpted hand cleanly.
            drawPath(
                path,
                Color.White.copy(alpha = 0.45f * alpha),
                style = Stroke(0.65.dp.toPx(), join = StrokeJoin.Round),
            )
        }
    }
}

/** Native 1080p Reflections 3D machined-metal sunburst rendered at 30 fps in OpenGL ES 2.0. */
@SuppressLint("ViewConstructor")
class ReflectionsGlView(
    context: Context,
    initialFinish: ReflectionsFinish,
    reducedMotion: Boolean = false,
    onFirstFrame: (() -> Unit)? = null,
) : GLSurfaceView(context), Choreographer.FrameCallback {
    private val renderer = ReflectionsRenderer(
        initialFinish = initialFinish,
        reducedMotion = reducedMotion,
        firstFrameCallback = onFirstFrame?.let { cb -> { post { cb() } } },
    )
    private var frame = 0
    private var running = false

    init {
        setEGLContextClientVersion(2)
        setEGLConfigChooser(8, 8, 8, 8, 0, 0)
        holder.setFormat(PixelFormat.RGBX_8888)
        val dm = context.resources.displayMetrics
        val w = maxOf(dm.widthPixels, dm.heightPixels).coerceIn(1280, 1920)
        val h = minOf(dm.widthPixels, dm.heightPixels).coerceIn(720, 1080)
        holder.setFixedSize(w, h)
        setRenderer(renderer)
        renderMode = RENDERMODE_WHEN_DIRTY
    }

    fun setFinish(finish: ReflectionsFinish) {
        renderer.targetIndex = finish.ordinal
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        running = true
        Choreographer.getInstance().postFrameCallback(this)
    }

    override fun onDetachedFromWindow() {
        running = false
        Choreographer.getInstance().removeFrameCallback(this)
        super.onDetachedFromWindow()
    }

    override fun doFrame(frameTimeNanos: Long) {
        if (!running) return
        if (frame++ % 2 == 0) requestRender()
        Choreographer.getInstance().postFrameCallback(this)
    }
}

private class ReflectionsRenderer(
    initialFinish: ReflectionsFinish,
    private val reducedMotion: Boolean,
    private var firstFrameCallback: (() -> Unit)?,
) : GLSurfaceView.Renderer {
    @Volatile var targetIndex: Int = initialFinish.ordinal

    private val quad: FloatBuffer = ByteBuffer.allocateDirect(8 * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
        .apply { put(floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f)); position(0) }

    private val cal = Calendar.getInstance()
    private val startNs = System.nanoTime()
    private var lastNs = startNs
    private var started = false
    private var revealElapsed = 0f
    private var finishPulse = 0f
    private var lastTargetIndex = initialFinish.ordinal
    private var program = 0
    private var width = 1920f
    private var height = 1080f

    private val curCool = FloatArray(3)
    private val curWarm = FloatArray(3)
    private val curMint = FloatArray(3)
    private val curDeep = FloatArray(3)

    private var uResLoc = -1
    private var uTimeLoc = -1
    private var uSecAngleLoc = -1
    private var uCoolLoc = -1
    private var uWarmLoc = -1
    private var uMintLoc = -1
    private var uDeepLoc = -1
    private var uRevealLoc = -1
    private var uFadeLoc = -1
    private var uGlintLoc = -1
    private var uH1Loc = -1
    private var uH2Loc = -1
    private var uH3Loc = -1
    private var aPosLoc = -1

    init {
        writeLinear(initialFinish.cool, curCool)
        writeLinear(initialFinish.warm, curWarm)
        writeLinear(initialFinish.mint, curMint)
        writeLinear(initialFinish.deep, curDeep)
    }

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        GLES20.glDisable(GLES20.GL_DEPTH_TEST)
        GLES20.glDisable(GLES20.GL_BLEND)
        GLES20.glDisable(GLES20.GL_DITHER)
        GLES20.glDisable(GLES20.GL_CULL_FACE)
        val vert = compile(GLES20.GL_VERTEX_SHADER, VERTEX)
        val frag = compile(GLES20.GL_FRAGMENT_SHADER, FRAGMENT)
        program = GLES20.glCreateProgram().also {
            GLES20.glAttachShader(it, vert)
            GLES20.glAttachShader(it, frag)
            GLES20.glLinkProgram(it)
            if (BuildConfig.DEBUG) {
                val status = IntArray(1)
                GLES20.glGetProgramiv(it, GLES20.GL_LINK_STATUS, status, 0)
                if (status[0] == 0) Log.e(TAG, "Program link failed: ${GLES20.glGetProgramInfoLog(it)}")
            }
        }
        uResLoc = GLES20.glGetUniformLocation(program, "uRes")
        uTimeLoc = GLES20.glGetUniformLocation(program, "uTime")
        uSecAngleLoc = GLES20.glGetUniformLocation(program, "uSecAngle")
        uCoolLoc = GLES20.glGetUniformLocation(program, "uCool")
        uWarmLoc = GLES20.glGetUniformLocation(program, "uWarm")
        uMintLoc = GLES20.glGetUniformLocation(program, "uMint")
        uDeepLoc = GLES20.glGetUniformLocation(program, "uDeep")
        uRevealLoc = GLES20.glGetUniformLocation(program, "uReveal")
        uFadeLoc = GLES20.glGetUniformLocation(program, "uFade")
        uGlintLoc = GLES20.glGetUniformLocation(program, "uGlint")
        uH1Loc = GLES20.glGetUniformLocation(program, "uH1")
        uH2Loc = GLES20.glGetUniformLocation(program, "uH2")
        uH3Loc = GLES20.glGetUniformLocation(program, "uH3")
        aPosLoc = GLES20.glGetAttribLocation(program, "aPos")
    }

    override fun onSurfaceChanged(gl: GL10?, w: Int, h: Int) {
        GLES20.glViewport(0, 0, w, h)
        width = w.toFloat()
        height = h.toFloat()
    }

    override fun onDrawFrame(gl: GL10?) {
        val nowNs = System.nanoTime()
        val dt: Float
        if (!started) {
            started = true
            lastNs = nowNs
            revealElapsed = 0f
            dt = 0f
            firstFrameCallback?.also {
                firstFrameCallback = null
                it()
            }
        } else {
            dt = ((nowNs - lastNs) / 1e9f).coerceIn(0f, 0.1f)
            lastNs = nowNs
            revealElapsed = (revealElapsed + dt).coerceAtMost(REVEAL_SEC)
        }

        val clampedTarget = targetIndex.coerceIn(0, ReflectionsFinish.entries.lastIndex)
        if (clampedTarget != lastTargetIndex) {
            lastTargetIndex = clampedTarget
            if (!reducedMotion && revealElapsed >= REVEAL_SEC * 0.5f) finishPulse = 1f
        } else if (finishPulse > 0f) {
            finishPulse = (finishPulse - dt / 0.38f).coerceAtLeast(0f)
        }
        val target = ReflectionsFinish.entries[clampedTarget]
        val k = (1f - exp(-dt * 4.4f)).coerceIn(0f, 1f)
        lerpLinear(curCool, target.cool, k)
        lerpLinear(curWarm, target.warm, k)
        lerpLinear(curMint, target.mint, k)
        lerpLinear(curDeep, target.deep, k)

        val uReveal: Float
        val uFade: Float
        val uGlint: Float
        if (reducedMotion) {
            uReveal = 1f
            uFade = Motion.StrongEaseOut.transform((revealElapsed / 0.18f).coerceIn(0f, 1f))
            uGlint = 0f
        } else {
            val raw = (revealElapsed / REVEAL_SEC).coerceIn(0f, 1f)
            val eased = Motion.StrongEaseOut.transform(raw)
            uReveal = eased
            uFade = (eased * 3.8f).coerceIn(0f, 1f)
            uGlint = (sin(raw * PI).toFloat().coerceAtLeast(0f) * (1f - raw * 0.35f) + finishPulse * 0.45f).coerceIn(0f, 1.2f)
        }

        cal.timeInMillis = System.currentTimeMillis()
        val sec = cal.get(Calendar.SECOND) + cal.get(Calendar.MILLISECOND) / 1000f
        val secAngle = (sec / 60f * 2.0 * PI).toFloat()
        val t = ((nowNs - startNs) / 1e9).toFloat() % 3600f

        val tD = t.toDouble()
        val tx = 0.64 * sin(tD * 0.20) + 0.28 * sin(tD * 0.44 + 1.1) + (1.0 - uReveal) * 0.65 + uGlint * 0.18
        val ty = 0.58 * kotlin.math.cos(tD * 0.17 + 0.4) + 0.24 * sin(tD * 0.38) - (1.0 - uReveal) * 0.45

        GLES20.glUseProgram(program)
        GLES20.glUniform2f(uResLoc, width, height)
        GLES20.glUniform1f(uTimeLoc, t)
        GLES20.glUniform1f(uSecAngleLoc, secAngle)
        GLES20.glUniform3fv(uCoolLoc, 1, curCool, 0)
        GLES20.glUniform3fv(uWarmLoc, 1, curWarm, 0)
        GLES20.glUniform3fv(uMintLoc, 1, curMint, 0)
        GLES20.glUniform3fv(uDeepLoc, 1, curDeep, 0)
        GLES20.glUniform1f(uRevealLoc, uReveal)
        GLES20.glUniform1f(uFadeLoc, uFade)
        GLES20.glUniform1f(uGlintLoc, uGlint)
        uploadHalfVec(uH1Loc, tx * 0.88 - 0.36, ty * 0.74 + 0.46, 0.74)
        uploadHalfVec(uH2Loc, -tx * 0.72 + 0.56, -ty * 0.62 - 0.34, 0.68)
        uploadHalfVec(uH3Loc, 0.18 * sin(tD * 0.15), -0.82, 0.54)
        GLES20.glEnableVertexAttribArray(aPosLoc)
        GLES20.glVertexAttribPointer(aPosLoc, 2, GLES20.GL_FLOAT, false, 0, quad)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
    }

    private fun uploadHalfVec(loc: Int, lx: Double, ly: Double, lz: Double) {
        val lLen = sqrt(lx * lx + ly * ly + lz * lz).coerceAtLeast(1e-6)
        val hx = lx / lLen
        val hy = ly / lLen
        val hz = lz / lLen + 1.0
        val hLen = sqrt(hx * hx + hy * hy + hz * hz).coerceAtLeast(1e-6)
        GLES20.glUniform3f(loc, (hx / hLen).toFloat(), (hy / hLen).toFloat(), (hz / hLen).toFloat())
    }

    private fun compile(type: Int, source: String): Int = GLES20.glCreateShader(type).also {
        GLES20.glShaderSource(it, source)
        GLES20.glCompileShader(it)
        if (BuildConfig.DEBUG) {
            val status = IntArray(1)
            GLES20.glGetShaderiv(it, GLES20.GL_COMPILE_STATUS, status, 0)
            if (status[0] == 0) Log.e(TAG, "Shader compile failed ($type): ${GLES20.glGetShaderInfoLog(it)}")
        }
    }

    private fun writeLinear(rgb: Int, out: FloatArray) {
        out[0] = linear((rgb shr 16) and 0xFF)
        out[1] = linear((rgb shr 8) and 0xFF)
        out[2] = linear(rgb and 0xFF)
    }

    private fun lerpLinear(cur: FloatArray, targetRgb: Int, k: Float) {
        cur[0] += (linear((targetRgb shr 16) and 0xFF) - cur[0]) * k
        cur[1] += (linear((targetRgb shr 8) and 0xFF) - cur[1]) * k
        cur[2] += (linear(targetRgb and 0xFF) - cur[2]) * k
    }

    private fun linear(c: Int): Float {
        val v = c / 255f
        return if (v <= 0.04045f) v / 12.92f else ((v + 0.055f) / 1.055f).pow(2.4f)
    }

    private companion object {
        const val TAG = "ReflectionsGlView"
        const val REVEAL_SEC = 0.44f

        const val VERTEX = """
            attribute vec2 aPos;
            void main() { gl_Position = vec4(aPos, 0.0, 1.0); }
        """

        // Native 1080p watchOS 11 Reflections shader: 104 sculpted 3D machined-metal radial prism
        // bars with organic variable widths, per-blade facet tilt, 3-light virtual studio reflection
        // dome, deep V-groove contrast, and adaptive 4x angular supersampling near the hub for zero
        // moiré and razor-clean radial convergence. All pow() bases guarded for PowerVR ES 2.0.
        const val FRAGMENT = """
            precision mediump float;

            uniform highp vec2 uRes;
            uniform highp float uTime;
            uniform highp float uSecAngle;
            uniform mediump vec3 uCool;
            uniform mediump vec3 uWarm;
            uniform mediump vec3 uMint;
            uniform mediump vec3 uDeep;
            uniform mediump float uReveal;
            uniform mediump float uFade;
            uniform mediump float uGlint;
            uniform mediump vec3 uH1;
            uniform mediump vec3 uH2;
            uniform mediump vec3 uH3;

            const highp float TAU = 6.2831853;
            const highp float PI = 3.14159265;
            const highp float RAYS = 104.0;

            mediump vec3 evalBlade(highp float a, highp float r, highp float du, highp float t, mediump vec2 radDir, mediump vec2 tanDir) {
                highp float angW = a
                    + 0.012 * sin(a * 7.0 + 0.4)
                    + 0.008 * cos(a * 13.0 - 1.1)
                    + 0.004 * sin(a * 23.0 + 2.0);
                highp float sector = (angW / TAU) * RAYS;
                highp float idx = mod(floor(sector) + RAYS * 4.0, RAYS);
                highp float u = fract(sector) * 2.0 - 1.0;

                float h1 = fract(sin(idx * 127.1 + 311.7) * 43758.5453);
                float h2 = fract(sin(idx * 269.5 + 183.3) * 43758.5453);

                highp float trail = mod(uSecAngle - a + TAU, TAU);
                float leadSoft = smoothstep(0.0, 0.022, trail) * (1.0 - smoothstep(TAU - 0.022, TAU, trail));
                float radialReach = smoothstep(0.018, 0.065, r);
                float colorWake = exp(-trail * 1.95) * leadSoft * radialReach;
                float edgeFlash = exp(-trail * 10.5) * leadSoft * radialReach;

                float twist = 0.22 * sin(t * 0.34 + idx * 0.71 + r * 1.25)
                            + 0.14 * cos(t * 0.21 - idx * 0.43 + h2 * TAU)
                            + edgeFlash * 0.58 - colorWake * 0.22
                            + (1.0 - uReveal) * 0.48 * sin(idx * 0.55 + r * 2.2);
                float phi = clamp(float(u) * 1.18 + twist * 0.55, -1.48, 1.48);
                float radialTilt = 0.12 * sin(r * 2.8 - t * 0.25 + h1 * TAU);
                vec3 N = normalize(vec3(
                    tanDir * sin(phi) + radDir * radialTilt,
                    max(cos(phi), 0.14)
                ));

                float edgeDist = max(1.0 - abs(float(u)), 0.0);
                float bladeAA = smoothstep(0.0, max(float(du) * 1.15, 0.035), edgeDist);
                float resolve = 1.0 - smoothstep(0.32, 1.10, float(du));
                float grooveRaw = pow(max(edgeDist, 0.0001), 0.50) * bladeAA;
                float groove = mix(0.46, grooveRaw, resolve);
                float crest = mix(0.28, pow(max(edgeDist, 0.0001), 3.4), resolve);

                vec3 V = vec3(0.0, 0.0, 1.0);
                vec3 R = reflect(-V, N);

                float ndoth1 = clamp(dot(N, uH1), 0.0, 1.0);
                float ndoth2 = clamp(dot(N, uH2), 0.0, 1.0);
                float ndoth3 = clamp(dot(N, uH3), 0.0, 1.0);

                float sheen1 = pow(max(ndoth1, 0.0001), 9.0) * 0.72 + pow(max(ndoth1, 0.0001), 68.0) * 1.18;
                float sheen2 = pow(max(ndoth2, 0.0001), 11.0) * 0.56 + pow(max(ndoth2, 0.0001), 72.0) * 0.90;
                float sheen3 = pow(max(ndoth3, 0.0001), 6.0) * 0.28;

                float macroA = 0.5 + 0.5 * cos(a * 2.0 + t * 0.12 - 0.82);
                float macroB = 0.5 + 0.5 * sin(a * 3.0 - t * 0.09 + r * 0.78);
                float macroGain = 0.54 + 0.50 * mix(macroA, macroB, 0.46);
                float bladeGain = 0.64 + 0.42 * sin(idx * 1.7 + h1 * TAU + t * 0.18);

                float warmArc = smoothstep(0.30, 0.88, 0.5 + 0.5 * sin(a * 2.0 - 0.65 + R.y * 0.95 + h2 * 1.4));
                float microHue = smoothstep(0.20, 0.82, 0.5 + 0.5 * sin(idx * 1.3 + h1 * 4.0 + t * 0.14));
                float sweepZone = clamp(colorWake * 1.15, 0.0, 1.0);
                float baseBalance = smoothstep(-0.55, 0.65, sin(a - 0.14 + R.x * 0.30));
                vec3 restingMetal = mix(uCool, uMint, baseBalance * 0.42);
                vec3 sweptMetal = mix(uMint, uWarm, clamp(edgeFlash * 0.62 + warmArc * 0.35, 0.0, 0.88));

                vec3 metal = mix(restingMetal, sweptMetal, sweepZone);
                metal = mix(metal, uWarm, clamp(warmArc * 0.24 + microHue * 0.12, 0.0, 0.45) * (1.0 - sweepZone * 0.5));
                metal = mix(metal, mix(uCool, uMint, h2), 0.14 * resolve);

                float wakeBoost = colorWake * 0.42 + edgeFlash * 0.52;
                float baseLight = (0.08 + sheen1 * 0.78 + sheen2 * 0.58 + sheen3) * macroGain * bladeGain;
                float lit = (baseLight + wakeBoost) * groove;

                vec3 spec = mix(vec3(0.96, 0.98, 1.0), uWarm, 0.22)
                    * (pow(max(ndoth1, 0.0001), 44.0) * 0.48 + pow(max(ndoth2, 0.0001), 52.0) * 0.34)
                    * crest;
                vec3 c = mix(uDeep, metal, clamp(lit, 0.0, 1.0)) + spec * macroGain;
                c += mix(sweptMetal, vec3(1.0), 0.35) * (edgeFlash * 0.48 + colorWake * 0.20) * crest;
                return c;
            }

            void main() {
                highp float minDim = 0.5 * min(uRes.x, uRes.y);
                highp float dialScale = mix(0.96, 1.0, uReveal);
                highp vec2 p = ((gl_FragCoord.xy - 0.5 * uRes) / minDim) / dialScale;
                highp float r = length(p);
                highp float ang = mod(atan(p.x, p.y) + TAU, TAU);
                highp float t = uTime;

                mediump vec2 radDir = p / max(r, 0.0005);
                mediump vec2 tanDir = vec2(-radDir.y, radDir.x);

                highp float pxAng = 1.0 / max(r * minDim, 1.0);
                highp float du = (RAYS / PI) * pxAng;

                vec3 col;
                if (r < 0.36) {
                    col = (
                        evalBlade(mod(ang - 0.375 * pxAng + TAU, TAU), r, du * 0.5, t, radDir, tanDir) +
                        evalBlade(mod(ang - 0.125 * pxAng + TAU, TAU), r, du * 0.5, t, radDir, tanDir) +
                        evalBlade(mod(ang + 0.125 * pxAng + TAU, TAU), r, du * 0.5, t, radDir, tanDir) +
                        evalBlade(mod(ang + 0.375 * pxAng + TAU, TAU), r, du * 0.5, t, radDir, tanDir)
                    ) * 0.25;
                } else {
                    col = evalBlade(ang, r, du, t, radDir, tanDir);
                }

                float centerMask = mix(0.18, 1.0, smoothstep(0.012, 0.042, r));
                float vignette = clamp(1.0 - 0.16 * smoothstep(1.10, 2.15, r), 0.76, 1.0);
                col *= centerMask * vignette;

                float front = mix(0.04, 3.05, uReveal);
                float iris = mix(1.0 - smoothstep(front - 0.52, front + 0.06, r), 1.0, smoothstep(0.92, 1.0, uReveal));
                float waveD = (r - front + 0.18) / 0.24;
                float waveCrest = exp(-(waveD * waveD)) * uGlint * (1.0 - smoothstep(0.88, 1.0, uReveal)) * 0.24;
                col = col * iris * uFade + mix(uMint, uWarm, 0.5) * waveCrest * uFade;

                vec3 srgb = max(vec3(0.0), pow(clamp(col, 0.0, 1.0) + vec3(0.0001), vec3(0.454545)) - vec3(0.01518)) * 1.0154;
                highp float ign = fract(52.9829189 * fract(dot(gl_FragCoord.xy + vec2(t * 13.7, 0.0), vec2(0.06711056, 0.00583715))));
                gl_FragColor = vec4(srgb + (ign - 0.5) / 180.0, 1.0);
            }
        """
    }
}
