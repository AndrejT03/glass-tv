package com.andrej.glasstv.screensaver

import android.text.format.DateFormat
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.LongState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.andrej.glasstv.ui.AppFonts
import com.andrej.glasstv.ui.Motion
import com.andrej.glasstv.ui.damageBounds
import com.andrej.glasstv.ui.rememberMinute
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.ceil
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal const val FLOW_CELL_ASPECT = 0.78f

private fun smallSlotLeftDp(slot: SmallClockSlot, widthDp: Float): Float = when (slot) {
    SmallClockSlot.Left -> 52f
    SmallClockSlot.Right -> 960f - 52f - widthDp
}

internal fun splitTimeDigits(is24: Boolean, millis: Long): Pair<String, String> {
    val date = Date(millis)
    val h = SimpleDateFormat(if (is24) "HH" else "h", Locale.getDefault()).format(date)
    val m = SimpleDateFormat("mm", Locale.getDefault()).format(date)
    return h to m
}

@Composable
internal fun rememberWatchMillis(stepMs: Long, active: () -> Boolean = { true }): LongState {
    val state = remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(stepMs) {
        var lastTick = 0L
        while (true) {
            withFrameMillis { frameMs ->
                if (active() && frameMs - lastTick >= stepMs) {
                    lastTick = frameMs
                    state.longValue = System.currentTimeMillis()
                }
            }
        }
    }
    return state
}

@Composable
private fun rememberRefractedBitmap(
    key: Any?,
    backdrop: SaverBackdrop?,
    widthDp: Float,
    heightDp: Float,
    screenOriginDp: Offset,
    bevelDp: Float,
    reachDp: Float,
    buildPathDp: () -> android.graphics.Path,
): ImageBitmap? {
    val state = produceState<ImageBitmap?>(initialValue = null, key1 = key, key2 = backdrop?.id, key3 = screenOriginDp) {
        if (backdrop == null) {
            value = null
            return@produceState
        }
        val rendered = withContext(Dispatchers.Default) {
            val w = ceil(widthDp).toInt().coerceAtLeast(2)
            val h = ceil(heightDp).toInt().coerceAtLeast(2)
            val path = buildPathDp()
            ClockGlass.renderRefractedGlass(
                path = path,
                widthDp = w,
                heightDp = h,
                screenOriginDp = screenOriginDp,
                backdrop = backdrop,
                bevelDp = bevelDp,
                reachDp = reachDp,
            )
        }
        value = rendered.asImageBitmap()
    }
    return state.value
}

// region Flow — Colorless Liquid Glass Overlay (0 fps at rest)

@Composable
fun FlowBigClock(layout: ClockLayout, modifier: Modifier = Modifier.fillMaxSize()) {
    val context = LocalContext.current
    val now by rememberMinute()
    val (hours, minutes) = remember(now) { splitTimeDigits(DateFormat.is24HourFormat(context), now) }
    val cellH = 110.dp
    val cellW = (110f * FLOW_CELL_ASPECT).dp
    val hGap = 6.5.dp
    val vGap = 10.5.dp
    val pad = 40.dp
    val blockW = cellW * 2 + hGap
    val blockH = cellH * 2 + vGap

    val alignment = when (layout) {
        ClockLayout.Center -> Alignment.TopCenter
        ClockLayout.StackRight -> Alignment.TopEnd
        ClockLayout.StackLeft -> Alignment.TopStart
    }
    val topDp = 540f * (if (layout == ClockLayout.Center) 0.47f else 0.46f) - blockH.value / 2f
    val sideDp = if (layout == ClockLayout.Center) 0f else 56f
    val blockLeftDp = when (layout) {
        ClockLayout.StackLeft -> sideDp
        ClockLayout.StackRight -> 960f - sideDp - blockW.value
        ClockLayout.Center -> (960f - blockW.value) / 2f
    }

    Box(modifier) {
        FlowGlassCanvas(
            hours = hours,
            minutes = minutes,
            cellW = cellW,
            cellH = cellH,
            hGap = hGap,
            vGap = vGap,
            pad = pad,
            screenOriginDp = Offset(blockLeftDp - pad.value, topDp - pad.value),
            bevelDp = 9.5f,
            reachDp = 11f,
            rimWidth = 1.05.dp,
            dispersionWidth = 1.3.dp,
            shadowBlur = 18.dp,
            modifier = Modifier
                .align(alignment)
                .offset(
                    x = when (layout) {
                        ClockLayout.StackLeft -> sideDp.dp - pad
                        ClockLayout.StackRight -> pad - sideDp.dp
                        ClockLayout.Center -> 0.dp
                    },
                    y = topDp.dp - pad,
                )
                .size(blockW + pad * 2, blockH + pad * 2),
        )
    }
}

@Composable
internal fun FlowSmallClockContent(slot: SmallClockSlot) {
    val context = LocalContext.current
    val now by rememberMinute()
    val (hours, minutes) = remember(now) { splitTimeDigits(DateFormat.is24HourFormat(context), now) }
    val cellH = 45.dp
    val cellW = (45f * FLOW_CELL_ASPECT).dp
    val hGap = 2.8.dp
    val vGap = 4.6.dp
    val pad = 20.dp
    val blockW = cellW * 2 + hGap
    val blockH = cellH * 2 + vGap
    val blockLeftDp = smallSlotLeftDp(slot, blockW.value)

    Box(Modifier.size(blockW, blockH), contentAlignment = Alignment.Center) {
        FlowGlassCanvas(
            hours = hours,
            minutes = minutes,
            cellW = cellW,
            cellH = cellH,
            hGap = hGap,
            vGap = vGap,
            pad = pad,
            screenOriginDp = Offset(blockLeftDp - pad.value, 36f - pad.value),
            bevelDp = 4.2f,
            reachDp = 5.5f,
            rimWidth = 0.85.dp,
            dispersionWidth = 0.9.dp,
            shadowBlur = 7.dp,
            modifier = Modifier.requiredSize(blockW + pad * 2, blockH + pad * 2),
        )
    }
}

private fun buildFlowPieces(
    hours: String,
    minutes: String,
    cw: Float,
    ch: Float,
    hg: Float,
    vg: Float,
    p: Float,
): List<FlowPiece> {
    val blockW = cw * 2f + hg
    val pieces = ArrayList<FlowPiece>(12)
    val topWidth = hours.length * cw + (hours.length - 1).coerceAtLeast(0) * hg
    val topX0 = p + (blockW - topWidth) / 2f
    hours.forEachIndexed { i, digit ->
        val x = topX0 + i * (cw + hg)
        pieces += flowDigitPieces(digit, Rect(x, p, x + cw, p + ch))
    }
    val botWidth = minutes.length * cw + (minutes.length - 1).coerceAtLeast(0) * hg
    val botX0 = p + (blockW - botWidth) / 2f
    val botY = p + ch + vg
    minutes.forEachIndexed { i, digit ->
        val x = botX0 + i * (cw + hg)
        pieces += flowDigitPieces(digit, Rect(x, botY, x + cw, botY + ch))
    }
    return pieces
}

@Composable
private fun FlowGlassCanvas(
    hours: String,
    minutes: String,
    cellW: Dp,
    cellH: Dp,
    hGap: Dp,
    vGap: Dp,
    pad: Dp,
    screenOriginDp: Offset,
    bevelDp: Float,
    reachDp: Float,
    rimWidth: Dp,
    dispersionWidth: Dp,
    shadowBlur: Dp,
    modifier: Modifier,
) {
    val glass = LocalSaverClockMaterial.current == SaverClockMaterial.Glass
    val staticPreview = LocalStaticClockPreview.current
    val backdrop = if (glass && !staticPreview) LocalSaverBackdrop.current else null
    val totalWDp = cellW.value * 2f + hGap.value + pad.value * 2f
    val totalHDp = cellH.value * 2f + vGap.value + pad.value * 2f
    val refracted = rememberRefractedBitmap(
        key = "flow:$hours:$minutes:$cellH:$glass",
        backdrop = backdrop,
        widthDp = totalWDp,
        heightDp = totalHDp,
        screenOriginDp = screenOriginDp,
        bevelDp = bevelDp,
        reachDp = reachDp,
    ) {
        combinePiecesPath(buildFlowPieces(hours, minutes, cellW.value, cellH.value, hGap.value, vGap.value, pad.value))
    }

    Spacer(
        modifier
            .then(if (staticPreview) Modifier else Modifier.graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen })
            .drawWithCache {
                val pieces = buildFlowPieces(hours, minutes, cellW.toPx(), cellH.toPx(), hGap.toPx(), vGap.toPx(), pad.toPx())
                val combinedAndroid = combinePiecesPath(pieces)
                val combinedCompose = combinedAndroid.asComposePath()
                val shadow = if (shadowBlur >= 12.dp) {
                    ClockGlass.buildBigClockShadow(
                        combinedAndroid,
                        density,
                        strong = glass,
                        rasterScale = if (staticPreview) 0.25f else 0.5f,
                        cacheKey = "flow:b:$hours:$minutes:$glass:$staticPreview:$density",
                    )
                } else {
                    ClockGlass.buildSmallClockShadow(
                        combinedAndroid,
                        density,
                        cacheKey = "flow:s:$hours:$minutes:$glass:$density",
                    )
                }
                val rim = rimWidth.toPx()
                val disp = dispersionWidth.toPx()
                onDrawBehind {
                    drawGlassShadow(combinedCompose, shadow)
                    for (piece in pieces) {
                        if (glass) {
                            drawColorlessLiquidGlass(piece.path, piece.bounds, refracted, shadow = null, rimWidth = rim, dispersionWidth = disp)
                        } else {
                            drawClassicSolidPath(piece.path, piece.bounds, shadow = null)
                        }
                    }
                }
            },
    )
}

// endregion

// region Typograph Classic — Real Didone Font in Colorless Liquid Glass

@Composable
fun TypographBigClock(
    layout: ClockLayout,
    modifier: Modifier = Modifier.fillMaxSize(),
    enter: () -> Float = { 1f },
) {
    val context = LocalContext.current
    val reduced = remember(context) { Motion.isReducedMotion(context) }
    val dialW = 236.dp
    val dialH = 278.dp
    val pad = 40.dp
    val alignment = when (layout) {
        ClockLayout.Center -> Alignment.TopCenter
        ClockLayout.StackRight -> Alignment.TopEnd
        ClockLayout.StackLeft -> Alignment.TopStart
    }
    val topDp = 540f * 0.48f - dialH.value / 2f
    val sideDp = if (layout == ClockLayout.Center) 0f else 52f
    val leftDp = when (layout) {
        ClockLayout.StackLeft -> sideDp
        ClockLayout.StackRight -> 960f - sideDp - dialW.value
        ClockLayout.Center -> (960f - dialW.value) / 2f
    }

    Box(modifier) {
        TypographGlassDial(
            dialW = dialW,
            dialH = dialH,
            pad = pad,
            screenOriginDp = Offset(leftDp - pad.value, topDp - pad.value),
            bevelDp = 8.0f,
            reachDp = 9.5f,
            rimWidth = 1.05.dp,
            dispersionWidth = 1.25.dp,
            handBorder = 1.6.dp,
            secondWidth = 1.25.dp,
            shadowBlur = 18.dp,
            active = { true },
            enter = enter,
            reducedMotion = reduced,
            modifier = Modifier
                .align(alignment)
                .offset(
                    x = when (layout) {
                        ClockLayout.StackLeft -> sideDp.dp - pad
                        ClockLayout.StackRight -> pad - sideDp.dp
                        ClockLayout.Center -> 0.dp
                    },
                    y = topDp.dp - pad,
                ),
        )
    }
}

@Composable
internal fun TypographSmallClockContent(slot: SmallClockSlot, active: () -> Boolean) {
    val context = LocalContext.current
    val reduced = remember(context) { Motion.isReducedMotion(context) }
    val dialW = 104.dp
    val dialH = 122.dp
    val pad = 20.dp
    val leftDp = smallSlotLeftDp(slot, dialW.value)

    Box(Modifier.size(dialW, dialH), contentAlignment = Alignment.Center) {
        TypographGlassDial(
            dialW = dialW,
            dialH = dialH,
            pad = pad,
            screenOriginDp = Offset(leftDp - pad.value, 36f - pad.value),
            bevelDp = 3.8f,
            reachDp = 4.8f,
            rimWidth = 0.85.dp,
            dispersionWidth = 0.9.dp,
            handBorder = 0.9.dp,
            secondWidth = 0.85.dp,
            shadowBlur = 7.dp,
            active = active,
            enter = { 1f },
            reducedMotion = reduced,
            modifier = Modifier.requiredSize(dialW + pad * 2, dialH + pad * 2),
        )
    }
}

@Composable
private fun TypographGlassDial(
    dialW: Dp,
    dialH: Dp,
    pad: Dp,
    screenOriginDp: Offset,
    bevelDp: Float,
    reachDp: Float,
    rimWidth: Dp,
    dispersionWidth: Dp,
    handBorder: Dp,
    secondWidth: Dp,
    shadowBlur: Dp,
    active: () -> Boolean,
    enter: () -> Float = { 1f },
    reducedMotion: Boolean = false,
    modifier: Modifier,
) {
    val context = LocalContext.current
    val staticPreview = LocalStaticClockPreview.current
    val typeface = remember(context) { AppFonts.typographTypeface(context) }
    val glass = LocalSaverClockMaterial.current == SaverClockMaterial.Glass
    val backdrop = if (glass && !staticPreview) LocalSaverBackdrop.current else null
    val minuteNow by rememberMinute()
    val secNow = rememberWatchMillis(stepMs = 33L, active = { !staticPreview && active() })
    val pivotFracY = 0.50f
    val totalWDp = dialW.value + pad.value * 2f
    val totalHDp = dialH.value + pad.value * 2f

    val refracted = rememberRefractedBitmap(
        key = "typo:${dialW.value}:${dialH.value}:$glass",
        backdrop = backdrop,
        widthDp = totalWDp,
        heightDp = totalHDp,
        screenOriginDp = screenOriginDp,
        bevelDp = bevelDp,
        reachDp = reachDp,
    ) {
        combinePiecesPath(typographDialNumerals(Rect(pad.value, pad.value, pad.value + dialW.value, pad.value + dialH.value), typeface))
    }

    Box(modifier.size(dialW + pad * 2, dialH + pad * 2)) {
        // 1) Real-font interlocking 12 / 9 / 6 / 3 Liquid Glass or classic solid numerals (0 fps).
        Spacer(
            Modifier
                .matchParentSize()
                .then(if (staticPreview) Modifier else Modifier.graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen })
                .drawWithCache {
                    val p = pad.toPx()
                    val dw = dialW.toPx()
                    val dh = dialH.toPx()
                    val pieces = typographDialNumerals(Rect(p, p, p + dw, p + dh), typeface)
                    val combinedAndroid = combinePiecesPath(pieces)
                    val combinedCompose = combinedAndroid.asComposePath()
                    val shadow = if (shadowBlur >= 12.dp) {
                        ClockGlass.buildBigClockShadow(
                            combinedAndroid,
                            density,
                            strong = glass,
                            rasterScale = if (staticPreview) 0.25f else 0.5f,
                            cacheKey = "typo:b:${dialW.value}:$glass:$staticPreview:$density",
                        )
                    } else {
                        ClockGlass.buildSmallClockShadow(
                            combinedAndroid,
                            density,
                            cacheKey = "typo:s:${dialW.value}:$glass:$density",
                        )
                    }
                    val rim = rimWidth.toPx()
                    val disp = dispersionWidth.toPx()
                    onDrawBehind {
                        drawGlassShadow(combinedCompose, shadow)
                        for (piece in pieces) {
                            if (glass) {
                                drawColorlessLiquidGlass(piece.path, piece.bounds, refracted, shadow = null, rimWidth = rim, dispersionWidth = disp)
                            } else {
                                drawClassicSolidPath(piece.path, piece.bounds, shadow = null)
                            }
                        }
                    }
                },
        )

        // 2) Crystal Liquid Glass or classic solid baton hour & minute hands (redrawn once per minute).
        val cal = remember { Calendar.getInstance() }
        val isSmallDial = dialW < 150.dp
        Spacer(
            Modifier
                .align(Alignment.Center)
                .requiredSize(dialW + pad * 2, dialH + pad * 2)
                .drawWithCache {
                    val p = pad.toPx()
                    val dw = dialW.toPx()
                    val dh = dialH.toPx()
                    val pivot = Offset(p + dw * 0.5f, p + dh * pivotFracY)
                    val hourTip = dw * 0.39f
                    val hourW = dw * 0.044f
                    val minTip = dw * 0.58f
                    val minW = dw * 0.038f
                    val hourPath = buildBatonHandAndroidPath(pivot, hourTip, hourW)
                    val minPath = buildBatonHandAndroidPath(pivot, minTip, minW)
                    val hourShadow = if (glass) ClockGlass.buildHandShadow(hourPath, density, isSmall = isSmallDial) else null
                    val minShadow = if (glass) ClockGlass.buildHandShadow(minPath, density, isSmall = isSmallDial) else null
                    val rotMatrix = android.graphics.Matrix()
                    val rotatedAndroid = android.graphics.Path()
                    val rotatedCompose = Path()
                    val worldDy = (if (isSmallDial) 1.6.dp else 3.5.dp).toPx()
                    val rim = rimWidth.toPx()
                    val border = handBorder.toPx()
                    onDrawBehind {
                        cal.timeInMillis = minuteNow
                        val minute = cal.get(Calendar.MINUTE)
                        val hour = cal.get(Calendar.HOUR)
                        val sweep = if (reducedMotion) 0f else 1f - enter().coerceIn(0f, 1f)
                        val hourDeg = (hour + minute / 60f) * 30f - 10f * sweep
                        val minuteDeg = minute * 6f - 18f * sweep
                        if (glass) {
                            drawTypographGlassBaton(
                                pivot = pivot,
                                degrees = hourDeg,
                                tip = hourTip,
                                width = hourW,
                                rim = rim,
                                handPath = hourPath,
                                handShadow = hourShadow,
                                rotMatrix = rotMatrix,
                                rotatedAndroid = rotatedAndroid,
                                rotatedCompose = rotatedCompose,
                                worldDy = worldDy,
                            )
                            drawTypographGlassBaton(
                                pivot = pivot,
                                degrees = minuteDeg,
                                tip = minTip,
                                width = minW,
                                rim = rim,
                                handPath = minPath,
                                handShadow = minShadow,
                                rotMatrix = rotMatrix,
                                rotatedAndroid = rotatedAndroid,
                                rotatedCompose = rotatedCompose,
                                worldDy = worldDy,
                            )
                        } else {
                            drawTypographBaton(
                                pivot = pivot,
                                degrees = hourDeg,
                                tip = hourTip,
                                width = hourW,
                                border = border,
                                fillColor = Color(0xFFF6F7FA),
                                outlineColor = Color.White,
                                haloColor = Color(0xFF0A0D14).copy(alpha = 0.52f),
                            )
                            drawTypographBaton(
                                pivot = pivot,
                                degrees = minuteDeg,
                                tip = minTip,
                                width = minW,
                                border = border,
                                fillColor = Color(0xFFF6F7FA),
                                outlineColor = Color.White,
                                haloColor = Color(0xFF0A0D14).copy(alpha = 0.52f),
                            )
                        }
                    }
                },
        )

        // 3) Sweeping Apple Watch Red seconds hand isolated in damageBounds (contained inside dial).
        TypographSecondsHand(
            dialW,
            dialH,
            pivotFracY,
            secondWidth,
            secNow,
            Modifier.align(Alignment.Center),
            tipFactor = 0.64f,
            enter = enter,
            reducedMotion = reducedMotion,
        )
    }
}

@Composable
internal fun TypographSecondsHand(
    dialW: Dp,
    dialH: Dp,
    pivotFracY: Float,
    secondWidth: Dp,
    secNow: LongState,
    modifier: Modifier = Modifier,
    tipFactor: Float = 0.68f,
    enter: () -> Float = { 1f },
    reducedMotion: Boolean = false,
) {
    val cal = remember { Calendar.getInstance() }
    Box(
        modifier
            .size(dialW, dialH)
            .damageBounds(0.dp, 0.dp, 0.dp, 0.dp),
    ) {
        Canvas(
            Modifier
                .matchParentSize()
                .graphicsLayer {
                    val p = enter().coerceIn(0f, 1f)
                    cal.timeInMillis = secNow.longValue
                    val s = cal.get(Calendar.SECOND) + cal.get(Calendar.MILLISECOND) / 1000f
                    rotationZ = s * 6f - (if (reducedMotion) 0f else 14f * (1f - p))
                    alpha = p
                    transformOrigin = TransformOrigin(0.5f, pivotFracY)
                    compositingStrategy = CompositingStrategy.ModulateAlpha
                },
        ) {
            val pivot = Offset(size.width * 0.5f, size.height * pivotFracY)
            val sw = secondWidth.toPx()
            val shDy = (if (dialW < 150.dp) 0.9.dp else 1.6.dp).toPx()
            val appleRed = Color(0xFFFF3B30)
            drawLine(
                color = Color.Black.copy(alpha = 0.48f),
                start = Offset(pivot.x, pivot.y + size.width * 0.11f + shDy),
                end = Offset(pivot.x, pivot.y - size.width * tipFactor + shDy),
                strokeWidth = sw * 1.9f,
                cap = StrokeCap.Round,
            )
            drawLine(
                color = appleRed,
                start = Offset(pivot.x, pivot.y + size.width * 0.11f),
                end = Offset(pivot.x, pivot.y - size.width * tipFactor),
                strokeWidth = sw,
                cap = StrokeCap.Round,
            )
            drawCircle(Color(0xFF0A0E12), radius = size.width * 0.022f, center = pivot)
            drawCircle(appleRed, radius = size.width * 0.015f, center = pivot)
            drawCircle(Color(0xFF0A0E12), radius = size.width * 0.006f, center = pivot)
        }
    }
}

private fun buildBatonHandAndroidPath(
    pivot: Offset,
    tip: Float,
    width: Float,
    neckWidthFrac: Float = 0.38f,
    neckLenFrac: Float = 0.22f,
    bladeBaseFrac: Float = 0.65f,
): android.graphics.Path {
    val neckWidth = width * neckWidthFrac
    val neckLen = tip * neckLenFrac
    val bladeTop = pivot.y - tip
    val bladeH = tip - neckLen * bladeBaseFrac
    return android.graphics.Path().apply {
        addRoundRect(
            pivot.x - neckWidth * 0.5f,
            pivot.y - neckLen - neckWidth * 0.5f,
            pivot.x + neckWidth * 0.5f,
            pivot.y + neckWidth * 0.5f,
            neckWidth * 0.5f,
            neckWidth * 0.5f,
            android.graphics.Path.Direction.CW,
        )
        addRoundRect(
            pivot.x - width * 0.5f,
            bladeTop,
            pivot.x + width * 0.5f,
            bladeTop + bladeH,
            width * 0.5f,
            width * 0.5f,
            android.graphics.Path.Direction.CW,
        )
    }
}

private fun DrawScope.drawTypographGlassBaton(
    pivot: Offset,
    degrees: Float,
    tip: Float,
    width: Float,
    rim: Float,
    handPath: android.graphics.Path,
    handShadow: GlassShadowLayer?,
    rotMatrix: android.graphics.Matrix,
    rotatedAndroid: android.graphics.Path,
    rotatedCompose: Path,
    worldDy: Float,
) {
    if (handShadow != null) {
        rotMatrix.setRotate(degrees, pivot.x, pivot.y)
        handPath.transform(rotMatrix, rotatedAndroid)
        rotatedCompose.asAndroidPath().set(rotatedAndroid)
        clipPath(rotatedCompose, ClipOp.Difference) {
            translate(0f, worldDy) {
                rotate(degrees, pivot) {
                    drawImage(
                        image = handShadow.image,
                        srcOffset = IntOffset.Zero,
                        srcSize = IntSize(handShadow.image.width, handShadow.image.height),
                        dstOffset = handShadow.dstOffset,
                        dstSize = handShadow.dstSize,
                        filterQuality = FilterQuality.Medium,
                    )
                }
            }
        }
    }
    val neckWidth = width * 0.38f
    val neckLen = tip * 0.22f
    rotate(degrees, pivot) {
        val bladeTop = pivot.y - tip
        val bladeH = tip - neckLen * 0.65f
        val tl = Offset(pivot.x - width / 2f, bladeTop)
        val sz = Size(width, bladeH)
        val rad = CornerRadius(width / 2f)
        // Bright translucent glass stem clearly joined to the center hub.
        drawLine(
            color = Color.White.copy(alpha = 0.90f),
            start = pivot,
            end = Offset(pivot.x, pivot.y - neckLen),
            strokeWidth = neckWidth,
            cap = StrokeCap.Round,
        )
        // Clear curved luminous glass dome (distinctly brighter than clear numerals for legibility).
        drawRoundRect(
            brush = Brush.verticalGradient(
                0.00f to Color.White.copy(alpha = 0.50f),
                0.36f to Color.White.copy(alpha = 0.18f),
                0.78f to Color.White.copy(alpha = 0.24f),
                1.00f to Color.White.copy(alpha = 0.38f),
                startY = bladeTop,
                endY = bladeTop + bladeH,
            ),
            topLeft = tl,
            size = sz,
            cornerRadius = rad,
        )
        // Inner caustic glow along blade edges.
        drawRoundRect(
            brush = Brush.linearGradient(
                0.00f to Color.White.copy(alpha = 0.48f),
                0.45f to Color.White.copy(alpha = 0.14f),
                1.00f to Color.White.copy(alpha = 0.34f),
                start = tl,
                end = Offset(tl.x + sz.width, tl.y + sz.height),
            ),
            topLeft = tl,
            size = sz,
            cornerRadius = rad,
            style = Stroke(rim * 1.4f),
        )
        // Razor-crisp bright Fresnel specular rim.
        drawRoundRect(
            brush = Brush.linearGradient(
                0.00f to Color.White.copy(alpha = 1.00f),
                0.45f to Color.White.copy(alpha = 0.62f),
                1.00f to Color.White.copy(alpha = 0.92f),
                start = tl,
                end = Offset(tl.x + sz.width, tl.y + sz.height),
            ),
            topLeft = tl,
            size = sz,
            cornerRadius = rad,
            style = Stroke(rim * 1.15f),
        )
    }
}

internal fun DrawScope.drawTypographBaton(
    pivot: Offset,
    degrees: Float,
    tip: Float,
    width: Float,
    border: Float,
    fillColor: Color,
    outlineColor: Color,
    haloColor: Color = Color.Transparent,
) {
    val neckWidth = width * 0.42f
    val neckLen = tip * 0.22f
    rotate(degrees, pivot) {
        val bladeTop = pivot.y - tip
        val bladeH = tip - neckLen * 0.65f
        val tl = Offset(pivot.x - width / 2f, bladeTop)
        val sz = Size(width, bladeH)
        val rad = CornerRadius(width / 2f)
        drawRoundRect(
            color = Color.Black.copy(alpha = 0.26f),
            topLeft = Offset(tl.x, tl.y + border * 1.4f),
            size = sz,
            cornerRadius = rad,
        )
        if (haloColor.alpha > 0f) {
            drawLine(
                color = haloColor,
                start = pivot,
                end = Offset(pivot.x, pivot.y - neckLen),
                strokeWidth = neckWidth + border * 1.8f,
                cap = StrokeCap.Round,
            )
            drawRoundRect(
                color = haloColor,
                topLeft = tl,
                size = sz,
                cornerRadius = rad,
                style = Stroke(border * 2.2f),
            )
        }
        drawLine(
            color = outlineColor,
            start = pivot,
            end = Offset(pivot.x, pivot.y - neckLen),
            strokeWidth = neckWidth,
            cap = StrokeCap.Round,
        )
        drawRoundRect(color = fillColor, topLeft = tl, size = sz, cornerRadius = rad)
        drawRoundRect(
            brush = Brush.verticalGradient(
                0f to Color.White.copy(alpha = 0.28f),
                0.45f to Color.Transparent,
                startY = bladeTop,
                endY = bladeTop + bladeH,
            ),
            topLeft = tl,
            size = sz,
            cornerRadius = rad,
        )
        drawRoundRect(color = outlineColor, topLeft = tl, size = sz, cornerRadius = rad, style = Stroke(border))
    }
}

// endregion

// region Nike Digital — Real Futura Condensed ExtraBold Oblique in Colorless Liquid Glass

@Composable
fun NikeBigClock(layout: ClockLayout, modifier: Modifier = Modifier.fillMaxSize()) {
    val context = LocalContext.current
    val now by rememberMinute()
    val (hours, minutes) = remember(now) { splitTimeDigits(DateFormat.is24HourFormat(context), now) }
    val digitH = 122.dp
    val vGap = 11.dp
    val blockW = 196.dp
    val blockH = digitH * 2 + vGap
    val pad = 40.dp

    val alignment = when (layout) {
        ClockLayout.Center -> Alignment.TopCenter
        ClockLayout.StackRight -> Alignment.TopEnd
        ClockLayout.StackLeft -> Alignment.TopStart
    }
    val topDp = 540f * 0.47f - blockH.value / 2f
    val sideDp = if (layout == ClockLayout.Center) 0f else 56f
    val leftDp = when (layout) {
        ClockLayout.StackLeft -> sideDp
        ClockLayout.StackRight -> 960f - sideDp - blockW.value
        ClockLayout.Center -> (960f - blockW.value) / 2f
    }

    Box(modifier) {
        NikeGlassCanvas(
            hours = hours,
            minutes = minutes,
            digitH = digitH,
            vGap = vGap,
            blockW = blockW,
            pad = pad,
            rightAlign = layout != ClockLayout.StackLeft,
            screenOriginDp = Offset(leftDp - pad.value, topDp - pad.value),
            bevelDp = 9.5f,
            reachDp = 11f,
            rimWidth = 1.05.dp,
            dispersionWidth = 1.3.dp,
            shadowBlur = 18.dp,
            modifier = Modifier
                .align(alignment)
                .offset(
                    x = when (layout) {
                        ClockLayout.StackLeft -> sideDp.dp - pad
                        ClockLayout.StackRight -> pad - sideDp.dp
                        ClockLayout.Center -> 0.dp
                    },
                    y = topDp.dp - pad,
                )
                .size(blockW + pad * 2, blockH + pad * 2),
        )
    }
}

@Composable
internal fun NikeSmallClockContent(slot: SmallClockSlot) {
    val context = LocalContext.current
    val now by rememberMinute()
    val (hours, minutes) = remember(now) { splitTimeDigits(DateFormat.is24HourFormat(context), now) }
    val digitH = 48.dp
    val vGap = 3.dp
    val blockW = 78.dp
    val blockH = digitH * 2 + vGap
    val pad = 20.dp
    val leftDp = smallSlotLeftDp(slot, blockW.value)

    Box(Modifier.size(blockW, blockH), contentAlignment = Alignment.Center) {
        NikeGlassCanvas(
            hours = hours,
            minutes = minutes,
            digitH = digitH,
            vGap = vGap,
            blockW = blockW,
            pad = pad,
            rightAlign = slot == SmallClockSlot.Right,
            screenOriginDp = Offset(leftDp - pad.value, 36f - pad.value),
            bevelDp = 4.2f,
            reachDp = 5.5f,
            rimWidth = 0.85.dp,
            dispersionWidth = 0.9.dp,
            shadowBlur = 7.dp,
            modifier = Modifier.requiredSize(blockW + pad * 2, blockH + pad * 2),
        )
    }
}

@Composable
private fun NikeGlassCanvas(
    hours: String,
    minutes: String,
    digitH: Dp,
    vGap: Dp,
    blockW: Dp,
    pad: Dp,
    rightAlign: Boolean,
    screenOriginDp: Offset,
    bevelDp: Float,
    reachDp: Float,
    rimWidth: Dp,
    dispersionWidth: Dp,
    shadowBlur: Dp,
    modifier: Modifier,
) {
    val context = LocalContext.current
    val typeface = remember(context) { AppFonts.nikeTypeface(context) }
    val glass = LocalSaverClockMaterial.current == SaverClockMaterial.Glass
    val staticPreview = LocalStaticClockPreview.current
    val backdrop = if (glass && !staticPreview) LocalSaverBackdrop.current else null
    val totalWDp = blockW.value + pad.value * 2f
    val totalHDp = digitH.value * 2f + vGap.value + pad.value * 2f
    val refracted = rememberRefractedBitmap(
        key = "nike:$hours:$minutes:${digitH.value}:$rightAlign:$glass",
        backdrop = backdrop,
        widthDp = totalWDp,
        heightDp = totalHDp,
        screenOriginDp = screenOriginDp,
        bevelDp = bevelDp,
        reachDp = reachDp,
    ) {
        combinePiecesPath(
            nikeTimePieces(
                hours = hours,
                minutes = minutes,
                typeface = typeface,
                digitHeightPx = digitH.value,
                vGapPx = vGap.value,
                blockWidthPx = blockW.value,
                originX = pad.value,
                originY = pad.value,
                rightAlign = rightAlign,
            ),
        )
    }

    Spacer(
        modifier
            .then(if (staticPreview) Modifier else Modifier.graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen })
            .drawWithCache {
                val pieces = nikeTimePieces(
                    hours = hours,
                    minutes = minutes,
                    typeface = typeface,
                    digitHeightPx = digitH.toPx(),
                    vGapPx = vGap.toPx(),
                    blockWidthPx = blockW.toPx(),
                    originX = pad.toPx(),
                    originY = pad.toPx(),
                    rightAlign = rightAlign,
                )
                val combinedAndroid = combinePiecesPath(pieces)
                val combinedCompose = combinedAndroid.asComposePath()
                val shadow = if (shadowBlur >= 12.dp) {
                    ClockGlass.buildBigClockShadow(
                        combinedAndroid,
                        density,
                        strong = glass,
                        rasterScale = if (staticPreview) 0.25f else 0.5f,
                        cacheKey = "nike:b:$hours:$minutes:$rightAlign:$glass:$staticPreview:$density",
                    )
                } else {
                    ClockGlass.buildSmallClockShadow(
                        combinedAndroid,
                        density,
                        cacheKey = "nike:s:$hours:$minutes:$rightAlign:$glass:$density",
                    )
                }
                val rim = rimWidth.toPx()
                val disp = dispersionWidth.toPx()
                onDrawBehind {
                    drawGlassShadow(combinedCompose, shadow)
                    for (piece in pieces) {
                        if (glass) {
                            drawColorlessLiquidGlass(piece.path, piece.bounds, refracted, shadow = null, rimWidth = rim, dispersionWidth = disp)
                        } else {
                            drawClassicSolidPath(piece.path, piece.bounds, shadow = null)
                        }
                    }
                }
            },
    )
}

// endregion

// region Rails — Apple iPhone Lock Screen / StandBy double-rail numerals (0 fps)

@Composable
fun RailsBigClock(layout: ClockLayout, modifier: Modifier = Modifier.fillMaxSize()) {
    val context = LocalContext.current
    val debugText = LocalDebugRailsText.current
    val now by rememberMinute()
    val (hours, minutes) = remember(now) { splitTimeDigits(DateFormat.is24HourFormat(context), now) }
    val pad = 40.dp
    val isCenter = layout == ClockLayout.Center || debugText != null
    val digitH = if (debugText != null) 112.dp else if (isCenter) 116.dp else 104.dp
    val hGap = 10.dp
    val vGap = 18.dp
    val singleText = debugText ?: "$hours:$minutes"
    val blockW = if (isCenter) {
        railsLineWidth(singleText, digitH.value, hGap.value).dp
    } else {
        maxOf(
            railsLineWidth(hours, digitH.value, hGap.value),
            railsLineWidth(minutes, digitH.value, hGap.value),
        ).dp
    }
    val blockH = if (isCenter) digitH else digitH * 2 + vGap
    val alignment = when {
        debugText != null -> Alignment.TopCenter
        layout == ClockLayout.Center -> Alignment.TopCenter
        layout == ClockLayout.StackRight -> Alignment.TopEnd
        else -> Alignment.TopStart
    }
    val topDp = 540f * (if (isCenter) 0.47f else 0.46f) - blockH.value / 2f
    val sideDp = if (isCenter) 0f else 56f
    val blockLeftDp = when {
        debugText != null -> (960f - blockW.value) / 2f
        layout == ClockLayout.StackLeft -> sideDp
        layout == ClockLayout.StackRight -> 960f - sideDp - blockW.value
        else -> (960f - blockW.value) / 2f
    }

    Box(modifier) {
        RailsGlassCanvas(
            hours = hours,
            minutes = minutes,
            singleLineText = if (isCenter) singleText else null,
            digitH = digitH,
            hGap = hGap,
            vGap = vGap,
            blockW = blockW,
            pad = pad,
            rightAlign = layout == ClockLayout.StackRight,
            screenOriginDp = Offset(blockLeftDp - pad.value, topDp - pad.value),
            strokeFrac = 0.043f,
            gapFrac = 0.042f,
            bevelDp = 2.6f,
            reachDp = 4.2f,
            rimWidth = 0.55.dp,
            dryGlossAlpha = 0.68f,
            isSmall = false,
            modifier = Modifier
                .align(alignment)
                .offset(
                    x = when {
                        isCenter -> 0.dp
                        layout == ClockLayout.StackLeft -> sideDp.dp - pad
                        else -> pad - sideDp.dp
                    },
                    y = topDp.dp - pad,
                )
                .size(blockW + pad * 2, blockH + pad * 2),
        )
    }
}

@Composable
internal fun RailsSmallClockContent(slot: SmallClockSlot) {
    val context = LocalContext.current
    val now by rememberMinute()
    val (hours, minutes) = remember(now) { splitTimeDigits(DateFormat.is24HourFormat(context), now) }
    val digitH = 38.dp
    val hGap = 3.6.dp
    val pad = 18.dp
    val singleText = "$hours:$minutes"
    val blockW = railsLineWidth(singleText, digitH.value, hGap.value).dp
    val blockH = digitH
    val blockLeftDp = smallSlotLeftDp(slot, blockW.value)

    Box(Modifier.size(blockW, blockH), contentAlignment = Alignment.Center) {
        RailsGlassCanvas(
            hours = hours,
            minutes = minutes,
            singleLineText = singleText,
            digitH = digitH,
            hGap = hGap,
            vGap = 0.dp,
            blockW = blockW,
            pad = pad,
            rightAlign = slot == SmallClockSlot.Right,
            screenOriginDp = Offset(blockLeftDp - pad.value, 36f - pad.value),
            strokeFrac = 0.052f,
            gapFrac = 0.046f,
            bevelDp = 1.4f,
            reachDp = 2.2f,
            rimWidth = 0.42.dp,
            dryGlossAlpha = 0.74f,
            isSmall = true,
            modifier = Modifier.requiredSize(blockW + pad * 2, blockH + pad * 2),
        )
    }
}

@Composable
private fun RailsGlassCanvas(
    hours: String,
    minutes: String,
    singleLineText: String?,
    digitH: Dp,
    hGap: Dp,
    vGap: Dp,
    blockW: Dp,
    pad: Dp,
    rightAlign: Boolean,
    screenOriginDp: Offset,
    strokeFrac: Float,
    gapFrac: Float,
    bevelDp: Float,
    reachDp: Float,
    rimWidth: Dp,
    dryGlossAlpha: Float = 0.64f,
    isSmall: Boolean,
    modifier: Modifier,
) {
    val glass = LocalSaverClockMaterial.current == SaverClockMaterial.Glass
    val staticPreview = LocalStaticClockPreview.current
    val backdrop = if (glass && !staticPreview) LocalSaverBackdrop.current else null
    val singleLine = singleLineText != null
    val blockHValue = if (singleLine) digitH.value else digitH.value * 2f + vGap.value
    val totalWDp = blockW.value + pad.value * 2f
    val totalHDp = blockHValue + pad.value * 2f
    val refracted = rememberRefractedBitmap(
        key = "rails:${singleLineText ?: "$hours/$minutes"}:${digitH.value}:$rightAlign:$glass",
        backdrop = backdrop,
        widthDp = totalWDp,
        heightDp = totalHDp,
        screenOriginDp = screenOriginDp,
        bevelDp = bevelDp,
        reachDp = reachDp,
    ) {
        combinePiecesPath(
            if (singleLineText != null) {
                railsTimePieces(
                    text = singleLineText,
                    digitHeightPx = digitH.value,
                    letterGapPx = hGap.value,
                    originX = pad.value,
                    originY = pad.value,
                    strokeFrac = strokeFrac,
                    gapFrac = gapFrac,
                )
            } else {
                railsStackedPieces(
                    hours = hours,
                    minutes = minutes,
                    digitHeightPx = digitH.value,
                    hGapPx = hGap.value,
                    vGapPx = vGap.value,
                    blockWidthPx = blockW.value,
                    originX = pad.value,
                    originY = pad.value,
                    rightAlign = rightAlign,
                    strokeFrac = strokeFrac,
                    gapFrac = gapFrac,
                )
            },
        )
    }

    Spacer(
        modifier
            .then(if (staticPreview) Modifier else Modifier.graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen })
            .drawWithCache {
                val pieces = if (singleLineText != null) {
                    railsTimePieces(
                        text = singleLineText,
                        digitHeightPx = digitH.toPx(),
                        letterGapPx = hGap.toPx(),
                        originX = pad.toPx(),
                        originY = pad.toPx(),
                        strokeFrac = strokeFrac,
                        gapFrac = gapFrac,
                    )
                } else {
                    railsStackedPieces(
                        hours = hours,
                        minutes = minutes,
                        digitHeightPx = digitH.toPx(),
                        hGapPx = hGap.toPx(),
                        vGapPx = vGap.toPx(),
                        blockWidthPx = blockW.toPx(),
                        originX = pad.toPx(),
                        originY = pad.toPx(),
                        rightAlign = rightAlign,
                        strokeFrac = strokeFrac,
                        gapFrac = gapFrac,
                    )
                }
                val combinedAndroid = combinePiecesPath(pieces)
                val combinedCompose = combinedAndroid.asComposePath()
                val shadowKey = "rails:${if (isSmall) "s" else "b"}:${singleLineText ?: "$hours/$minutes"}:$rightAlign:$glass:$staticPreview:$density"
                val shadow = if (isSmall) {
                    ClockGlass.buildSmallClockShadow(combinedAndroid, density, cacheKey = shadowKey)
                } else {
                    ClockGlass.buildBigClockShadow(
                        combinedAndroid,
                        density,
                        strong = glass,
                        rasterScale = if (staticPreview) 0.25f else 0.5f,
                        cacheKey = shadowKey,
                    )
                }
                val rim = rimWidth.toPx()
                onDrawBehind {
                    drawGlassShadow(combinedCompose, shadow)
                    for (piece in pieces) {
                        if (glass) {
                            drawRailsLiquidGlass(
                                path = piece.path,
                                bounds = piece.bounds,
                                refracted = refracted,
                                shadow = null,
                                rimWidth = rim,
                                dryGlossAlpha = dryGlossAlpha,
                            )
                        } else {
                            drawClassicSolidPath(piece.path, piece.bounds, shadow = null)
                        }
                    }
                }
            },
    )
}

// endregion
