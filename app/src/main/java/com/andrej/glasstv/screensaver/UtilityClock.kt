package com.andrej.glasstv.screensaver

import android.graphics.Color as AndroidColor
import android.graphics.Paint
import android.graphics.Rect as AndroidRect
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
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
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.andrej.glasstv.ui.AppFonts
import com.andrej.glasstv.ui.Motion
import com.andrej.glasstv.ui.damageBounds
import com.andrej.glasstv.ui.rememberMinute
import java.util.Calendar
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Classic Apple Watch Utility analog clock face with a smoked Liquid Glass dial, 60-tick chapter
 * ring, rounded Arabic numerals 1–12, subtle day-of-month indicator at 3 o'clock, white baton
 * hands with slender necks, and a GPU-rotated sweeping seconds needle.
 */
@Composable
fun UtilityBigClock(
    layout: ClockLayout,
    modifier: Modifier = Modifier.fillMaxSize(),
    enter: () -> Float = { 1f },
) {
    val context = LocalContext.current
    val reduced = remember(context) { Motion.isReducedMotion(context) }
    val dialDp = if (layout == ClockLayout.Center) 296f else 244f
    val dialSize = dialDp.dp
    val alignment = when (layout) {
        ClockLayout.Center -> Alignment.TopCenter
        ClockLayout.StackLeft -> Alignment.TopStart
        ClockLayout.StackRight -> Alignment.TopEnd
    }
    val offsetX = when (layout) {
        ClockLayout.Center -> 0.dp
        ClockLayout.StackLeft -> 56.dp
        ClockLayout.StackRight -> (-56).dp
    }
    val offsetY = when (layout) {
        ClockLayout.Center -> (540f * 0.485f - dialDp * 0.5f).dp
        ClockLayout.StackLeft, ClockLayout.StackRight -> ((540f - dialDp) * 0.47f).dp
    }
    Box(modifier) {
        UtilityWatchDial(
            dialSize = dialSize,
            active = { true },
            enter = enter,
            reducedMotion = reduced,
            isSmall = false,
            modifier = Modifier.align(alignment).offset(x = offsetX, y = offsetY),
        )
    }
}

/** Compact Utility dial for the gliding small corner clock (paired with [LiquidGlassDate]). */
@Composable
internal fun UtilitySmallClockContent(active: () -> Boolean) {
    val context = LocalContext.current
    val reduced = remember(context) { Motion.isReducedMotion(context) }
    UtilityWatchDial(
        dialSize = 108.dp,
        active = active,
        enter = { 1f },
        reducedMotion = reduced,
        isSmall = true,
    )
}

@Composable
private fun UtilityWatchDial(
    dialSize: Dp,
    active: () -> Boolean,
    enter: () -> Float,
    reducedMotion: Boolean,
    isSmall: Boolean,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val staticPreview = LocalStaticClockPreview.current
    val glass = LocalSaverClockMaterial.current == SaverClockMaterial.Glass
    val typeface = remember(context) { AppFonts.utilityTypeface(context) }
    val minuteNow by rememberMinute()
    val secNow = rememberWatchMillis(stepMs = 33L, active = { !staticPreview && active() })
    val cal = remember { Calendar.getInstance() }
    val secCal = remember { Calendar.getInstance() }
    val dayOfMonth = remember(minuteNow) {
        cal.timeInMillis = minuteNow
        cal.get(Calendar.DAY_OF_MONTH)
    }
    val pad = if (isSmall) 20.dp else 42.dp

    Box(modifier.size(dialSize), contentAlignment = Alignment.Center) {
        // 1) Static 0-fps dial face: crystal Liquid Glass lens or classic obsidian dial, 60 ticks, 1–12, day-of-month.
        key(dayOfMonth, dialSize, isSmall, glass) {
            Spacer(
                Modifier
                    .requiredSize(dialSize + pad * 2)
                    .then(if (staticPreview) Modifier else Modifier.graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen })
                    .drawWithCache {
                        val center = Offset(size.width * 0.5f, size.height * 0.5f)
                        val dialR = dialSize.toPx() * 0.5f
                        val dialRect = Rect(center.x - dialR, center.y - dialR, center.x + dialR, center.y + dialR)
                        val dialPath = Path().apply { addOval(dialRect) }
                        val outerTickR = dialR * 0.935f
                        val hourInnerR = dialR * 0.842f
                        val minInnerR = dialR * 0.858f
                        val hourStroke = dialR * 0.029f
                        val minStroke = dialR * 0.012f
                        val rimStroke = (if (isSmall) 0.95.dp else 1.25.dp).toPx()
                        val dialShadow = if (isSmall) {
                            ClockGlass.buildSmallClockShadow(
                                dialPath.asAndroidPath(),
                                density,
                                cacheKey = "util:s:${dialSize.value}:$glass:$density",
                            )
                        } else {
                            ClockGlass.buildBigClockShadow(
                                dialPath.asAndroidPath(),
                                density,
                                strong = glass,
                                rasterScale = if (staticPreview) 0.25f else 0.5f,
                                cacheKey = "util:b:${dialSize.value}:$glass:$staticPreview:$density",
                            )
                        }

                        val numPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            this.typeface = typeface
                            textSize = dialR * (if (isSmall) 0.245f else 0.235f)
                            color = AndroidColor.argb(if (glass) 252 else 250, 255, 255, 255)
                            textAlign = Paint.Align.LEFT
                            setShadowLayer(
                                (if (isSmall) 3.4.dp else 6.8.dp).toPx(),
                                0f,
                                (if (isSmall) 0.9.dp else 1.8.dp).toPx(),
                                AndroidColor.argb(if (glass) 210 else 115, 0, 0, 0),
                            )
                        }
                        val datePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            this.typeface = typeface
                            textSize = dialR * 0.175f
                            color = AndroidColor.argb(if (glass) 244 else 145, 255, 255, 255)
                            textAlign = Paint.Align.LEFT
                            if (glass) {
                                setShadowLayer(
                                    (if (isSmall) 3.0.dp else 6.2.dp).toPx(),
                                    0f,
                                    (if (isSmall) 0.8.dp else 1.6.dp).toPx(),
                                    AndroidColor.argb(225, 0, 0, 0),
                                )
                            }
                        }
                        val textBounds = AndroidRect()
                        val numR = dialR * 0.675f
                        val numeralPositions = (1..12).map { n ->
                            val label = n.toString()
                            numPaint.getTextBounds(label, 0, label.length, textBounds)
                            val rad = (n * 30.0 - 90.0) * PI / 180.0
                            val nudgeX = when (n) {
                                10 -> 0.022f * dialR
                                11 -> 0.010f * dialR
                                else -> 0f
                            }
                            val nudgeY = if (n == 11) 0.008f * dialR else 0f
                            val cx = center.x + (cos(rad) * numR).toFloat() + nudgeX
                            val cy = center.y + (sin(rad) * numR).toFloat() + nudgeY
                            Triple(label, cx - textBounds.exactCenterX(), cy - textBounds.exactCenterY())
                        }
                        val dayLabel = dayOfMonth.toString()
                        datePaint.getTextBounds(dayLabel, 0, dayLabel.length, textBounds)
                        val dayX = center.x + dialR * 0.365f - textBounds.exactCenterX()
                        val dayY = center.y - textBounds.exactCenterY()

                        val glassSheenBrush = Brush.verticalGradient(
                            0.00f to Color.White.copy(alpha = 0.24f),
                            0.36f to Color.White.copy(alpha = 0.05f),
                            0.72f to Color.Transparent,
                            1.00f to Color.White.copy(alpha = 0.16f),
                            startY = center.y - dialR,
                            endY = center.y + dialR,
                        )
                        val glassInnerBevel = Brush.linearGradient(
                            0.00f to Color.White.copy(alpha = 0.44f),
                            0.42f to Color.White.copy(alpha = 0.10f),
                            0.72f to Color.White.copy(alpha = 0.12f),
                            1.00f to Color.White.copy(alpha = 0.30f),
                            start = dialRect.topLeft,
                            end = dialRect.bottomRight,
                        )
                        val glassDispersion = Brush.linearGradient(
                            0.00f to Color(0xFFB4F0FF).copy(alpha = 0.36f),
                            0.38f to Color.Transparent,
                            0.66f to Color.Transparent,
                            1.00f to Color(0xFFFFEBC8).copy(alpha = 0.30f),
                            start = dialRect.topLeft,
                            end = dialRect.bottomRight,
                        )
                        val glassRimBrush = Brush.linearGradient(
                            0.00f to Color.White.copy(alpha = 0.96f),
                            0.44f to Color.White.copy(alpha = 0.44f),
                            1.00f to Color.White.copy(alpha = 0.86f),
                            start = dialRect.topLeft,
                            end = dialRect.bottomRight,
                        )
                        val glassCatchlight = Brush.linearGradient(
                            0.00f to Color.White.copy(alpha = 0.94f),
                            0.34f to Color.Transparent,
                            0.78f to Color.Transparent,
                            1.00f to Color.White.copy(alpha = 0.52f),
                            start = dialRect.topLeft,
                            end = dialRect.bottomRight,
                        )
                        val solidSheenBrush = Brush.verticalGradient(
                            0.00f to Color.White.copy(alpha = 0.08f),
                            0.45f to Color.Transparent,
                            startY = center.y - dialR,
                            endY = center.y + dialR,
                        )
                        val solidRimBrush = Brush.linearGradient(
                            0.00f to Color.White.copy(alpha = 0.38f),
                            0.45f to Color.White.copy(alpha = 0.12f),
                            1.00f to Color.White.copy(alpha = 0.24f),
                            start = dialRect.topLeft,
                            end = dialRect.bottomRight,
                        )

                        val tickStarts = FloatArray(120)
                        val tickEnds = FloatArray(120)
                        for (i in 0 until 60) {
                            val rad = (i * 6.0 - 90.0) * PI / 180.0
                            val dx = cos(rad).toFloat()
                            val dy = sin(rad).toFloat()
                            val inn = if (i % 5 == 0) hourInnerR else minInnerR
                            tickStarts[i * 2] = center.x + dx * inn
                            tickStarts[i * 2 + 1] = center.y + dy * inn
                            tickEnds[i * 2] = center.x + dx * outerTickR
                            tickEnds[i * 2 + 1] = center.y + dy * outerTickR
                        }

                        val innerBevelW = (if (isSmall) 3.2.dp else 6.5.dp).toPx()
                        val dispW = (if (isSmall) 1.5.dp else 2.8.dp).toPx()
                        val contrastRimW = (if (isSmall) 1.4.dp else 2.0.dp).toPx()
                        val catchlightW = (if (isSmall) 0.55.dp else 0.75.dp).toPx()

                        val tickShadowDy = (if (isSmall) 0.4.dp else 0.9.dp).toPx()
                        val tickShadowExtra = (if (isSmall) 0.9.dp else 1.9.dp).toPx()
                        onDrawBehind {
                            if (glass) {
                                drawGlassShadow(dialPath, dialShadow)
                                clipPath(dialPath) {
                                    drawCircle(glassSheenBrush, radius = dialR, center = center)
                                    drawCircle(glassInnerBevel, radius = dialR, center = center, style = Stroke(innerBevelW))
                                    drawCircle(glassDispersion, radius = dialR, center = center, style = Stroke(dispW))
                                }
                                clipPath(dialPath, ClipOp.Difference) {
                                    drawCircle(Color(0xFF080D16).copy(alpha = 0.22f), radius = dialR, center = center, style = Stroke(contrastRimW))
                                }
                                drawCircle(glassRimBrush, radius = dialR, center = center, style = Stroke(rimStroke))
                                drawCircle(glassCatchlight, radius = dialR, center = center, style = Stroke(catchlightW))
                            } else {
                                drawGlassShadow(dialPath, dialShadow)
                                drawCircle(Color(0xFF06080D).copy(alpha = 0.78f), radius = dialR, center = center)
                                drawCircle(solidSheenBrush, radius = dialR, center = center)
                                drawCircle(solidRimBrush, radius = dialR, center = center, style = Stroke(rimStroke))
                            }

                            if (glass) {
                                for (i in 0 until 60) {
                                    val isHour = i % 5 == 0
                                    drawLine(
                                        color = Color(0xFF04070E).copy(alpha = 0.62f),
                                        start = Offset(tickStarts[i * 2], tickStarts[i * 2 + 1] + tickShadowDy),
                                        end = Offset(tickEnds[i * 2], tickEnds[i * 2 + 1] + tickShadowDy),
                                        strokeWidth = (if (isHour) hourStroke else minStroke) + tickShadowExtra,
                                        cap = StrokeCap.Round,
                                    )
                                }
                            }
                            for (i in 0 until 60) {
                                val isHour = i % 5 == 0
                                val tickAlpha = if (glass) {
                                    if (isHour) 0.96f else 0.56f
                                } else {
                                    if (isHour) 0.98f else 0.46f
                                }
                                drawLine(
                                    color = Color.White.copy(alpha = tickAlpha),
                                    start = Offset(tickStarts[i * 2], tickStarts[i * 2 + 1]),
                                    end = Offset(tickEnds[i * 2], tickEnds[i * 2 + 1]),
                                    strokeWidth = if (isHour) hourStroke else minStroke,
                                    cap = StrokeCap.Butt,
                                )
                            }

                            drawIntoCanvas { canvas ->
                                val nc = canvas.nativeCanvas
                                for ((label, x, y) in numeralPositions) {
                                    nc.drawText(label, x, y, numPaint)
                                }
                                nc.drawText(dayLabel, dayX, dayY, datePaint)
                            }
                        }
                    },
            )
        }

        // 2) Crystal Liquid Glass or classic white capsule-ended baton hands + hub (redrawn once/min).
        Spacer(
            Modifier
                .requiredSize(dialSize + pad * 2)
                .drawWithCache {
                    val center = Offset(size.width * 0.5f, size.height * 0.5f)
                    val dialR = dialSize.toPx() * 0.5f
                    val shadowShift = (if (isSmall) 0.9.dp else 1.8.dp).toPx()
                    val worldDy = (if (isSmall) 1.6.dp else 3.5.dp).toPx()
                    val rim = (if (isSmall) 0.85.dp else 1.25.dp).toPx()
                    val bladeColor = Color(0xFFF7F8FA)
                    val hourTip = dialR * 0.515f
                    val hourBladeW = dialR * 0.066f
                    val hourNeckW = dialR * 0.022f
                    val hourNeckEnd = hourTip * 0.24f
                    val minTip = dialR * 0.775f
                    val minBladeW = dialR * 0.058f
                    val minNeckW = dialR * 0.020f
                    val minNeckEnd = minTip * 0.20f
                    val hourPath = if (glass) buildUtilityHandAndroidPath(center, hourTip, hourBladeW, hourNeckW, hourNeckEnd) else null
                    val minPath = if (glass) buildUtilityHandAndroidPath(center, minTip, minBladeW, minNeckW, minNeckEnd) else null
                    val hourShadow = hourPath?.let { ClockGlass.buildHandShadow(it, density, isSmall = isSmall) }
                    val minShadow = minPath?.let { ClockGlass.buildHandShadow(it, density, isSmall = isSmall) }
                    val rotMatrix = android.graphics.Matrix()
                    val rotatedAndroid = android.graphics.Path()
                    val rotatedCompose = Path()
                    onDrawBehind {
                        val p = enter().coerceIn(0f, 1f)
                        val sweep = if (reducedMotion) 0f else 1f - p
                        cal.timeInMillis = minuteNow
                        val hour = cal.get(Calendar.HOUR)
                        val minute = cal.get(Calendar.MINUTE)
                        val hourDeg = (hour + minute / 60f) * 30f - 10f * sweep
                        val minuteDeg = minute * 6f - 18f * sweep

                        drawUtilityBaton(
                            pivot = center,
                            degrees = hourDeg,
                            tip = hourTip,
                            bladeW = hourBladeW,
                            neckW = hourNeckW,
                            neckEnd = hourNeckEnd,
                            color = bladeColor,
                            shadowShift = shadowShift,
                            rim = rim,
                            glass = glass,
                            handPath = hourPath,
                            handShadow = hourShadow,
                            rotMatrix = rotMatrix,
                            rotatedAndroid = rotatedAndroid,
                            rotatedCompose = rotatedCompose,
                            worldDy = worldDy,
                        )
                        drawUtilityBaton(
                            pivot = center,
                            degrees = minuteDeg,
                            tip = minTip,
                            bladeW = minBladeW,
                            neckW = minNeckW,
                            neckEnd = minNeckEnd,
                            color = bladeColor,
                            shadowShift = shadowShift,
                            rim = rim,
                            glass = glass,
                            handPath = minPath,
                            handShadow = minShadow,
                            rotMatrix = rotMatrix,
                            rotatedAndroid = rotatedAndroid,
                            rotatedCompose = rotatedCompose,
                            worldDy = worldDy,
                        )

                        val hubR = dialR * 0.044f
                        drawCircle(
                            Color.Black.copy(alpha = if (glass) 0.36f else 0.34f),
                            radius = hubR * 1.18f,
                            center = center + Offset(shadowShift * 0.4f, shadowShift * 0.75f),
                        )
                        if (glass) {
                            drawCircle(Color.White.copy(alpha = 0.82f), radius = hubR, center = center)
                            drawCircle(Color.White, radius = hubR, center = center, style = Stroke(rim * 0.65f))
                            drawCircle(Color(0xFF1A222E).copy(alpha = 0.65f), radius = dialR * 0.020f, center = center)
                        } else {
                            drawCircle(Color(0xFFC4C8CE), radius = hubR, center = center)
                            drawCircle(Color(0xFF121418), radius = dialR * 0.020f, center = center)
                        }
                    }
                },
        )

        // 3) Sweeping silver-gray seconds needle rotated purely on GPU inside tight damageBounds.
        Box(Modifier.matchParentSize().damageBounds(0.dp, 0.dp, 0.dp, 0.dp)) {
            Canvas(
                Modifier
                    .matchParentSize()
                    .graphicsLayer {
                        val p = enter().coerceIn(0f, 1f)
                        secCal.timeInMillis = secNow.longValue
                        val s = secCal.get(Calendar.SECOND) + secCal.get(Calendar.MILLISECOND) / 1000f
                        rotationZ = s * 6f - (if (reducedMotion) 0f else 14f * (1f - p))
                        alpha = p
                        transformOrigin = TransformOrigin.Center
                        compositingStrategy = CompositingStrategy.ModulateAlpha
                    },
            ) {
                val center = Offset(size.width * 0.5f, size.height * 0.5f)
                val dialR = size.minDimension * 0.5f
                val sw = (if (isSmall) 0.75.dp else 1.25.dp).toPx()
                val shadowOffset = (if (isSmall) 0.8.dp else 1.5.dp).toPx()
                val needleColor = Color(0xFFD2D6DC)
                drawLine(
                    color = Color.Black.copy(alpha = 0.62f),
                    start = Offset(center.x, center.y + dialR * 0.145f + shadowOffset),
                    end = Offset(center.x, center.y - dialR * 0.865f + shadowOffset),
                    strokeWidth = sw * 2.1f,
                    cap = StrokeCap.Round,
                )
                drawLine(
                    color = needleColor,
                    start = Offset(center.x, center.y + dialR * 0.145f),
                    end = Offset(center.x, center.y - dialR * 0.865f),
                    strokeWidth = sw,
                    cap = StrokeCap.Round,
                )
                drawCircle(needleColor, radius = dialR * 0.025f, center = center)
                drawCircle(Color(0xFF121418), radius = dialR * 0.011f, center = center)
            }
        }
    }
}

private fun buildUtilityHandAndroidPath(
    pivot: Offset,
    tip: Float,
    bladeW: Float,
    neckW: Float,
    neckEnd: Float,
): android.graphics.Path {
    val bladeTop = pivot.y - tip
    val bladeH = tip - neckEnd * 0.78f
    return android.graphics.Path().apply {
        addRoundRect(
            pivot.x - neckW * 0.5f,
            pivot.y - neckEnd - neckW * 0.5f,
            pivot.x + neckW * 0.5f,
            pivot.y + neckW * 0.5f,
            neckW * 0.5f,
            neckW * 0.5f,
            android.graphics.Path.Direction.CW,
        )
        addRoundRect(
            pivot.x - bladeW * 0.5f,
            bladeTop,
            pivot.x + bladeW * 0.5f,
            bladeTop + bladeH,
            bladeW * 0.5f,
            bladeW * 0.5f,
            android.graphics.Path.Direction.CW,
        )
    }
}

private fun DrawScope.drawUtilityBaton(
    pivot: Offset,
    degrees: Float,
    tip: Float,
    bladeW: Float,
    neckW: Float,
    neckEnd: Float,
    color: Color,
    shadowShift: Float,
    rim: Float,
    glass: Boolean,
    handPath: android.graphics.Path? = null,
    handShadow: GlassShadowLayer? = null,
    rotMatrix: android.graphics.Matrix? = null,
    rotatedAndroid: android.graphics.Path? = null,
    rotatedCompose: Path? = null,
    worldDy: Float = 0f,
) {
    val bladeTop = pivot.y - tip
    val bladeH = tip - neckEnd * 0.78f
    val tl = Offset(pivot.x - bladeW * 0.5f, bladeTop)
    val sz = Size(bladeW, bladeH)
    val rad = CornerRadius(bladeW * 0.5f)
    if (glass && handPath != null && handShadow != null && rotMatrix != null && rotatedAndroid != null && rotatedCompose != null) {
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
    rotate(degrees, pivot) {
        if (!glass) {
            drawLine(
                color = Color.Black.copy(alpha = 0.36f),
                start = Offset(pivot.x, pivot.y + shadowShift),
                end = Offset(pivot.x, pivot.y - neckEnd + shadowShift),
                strokeWidth = neckW,
                cap = StrokeCap.Round,
            )
            drawRoundRect(
                color = Color.Black.copy(alpha = 0.36f),
                topLeft = Offset(tl.x, tl.y + shadowShift),
                size = sz,
                cornerRadius = rad,
            )
        }
        if (glass) {
            drawLine(
                color = Color.White.copy(alpha = 0.90f),
                start = pivot,
                end = Offset(pivot.x, pivot.y - neckEnd),
                strokeWidth = neckW,
                cap = StrokeCap.Round,
            )
            drawRoundRect(
                brush = Brush.verticalGradient(
                    0.00f to Color.White.copy(alpha = 0.58f),
                    0.38f to Color.White.copy(alpha = 0.16f),
                    0.82f to Color.White.copy(alpha = 0.24f),
                    1.00f to Color.White.copy(alpha = 0.38f),
                    startY = bladeTop,
                    endY = bladeTop + bladeH,
                ),
                topLeft = tl,
                size = sz,
                cornerRadius = rad,
            )
            drawRoundRect(
                brush = Brush.linearGradient(
                    0.00f to Color.White.copy(alpha = 1.00f),
                    0.46f to Color.White.copy(alpha = 0.62f),
                    1.00f to Color.White.copy(alpha = 0.92f),
                    start = tl,
                    end = Offset(tl.x + sz.width, tl.y + sz.height),
                ),
                topLeft = tl,
                size = sz,
                cornerRadius = rad,
                style = Stroke(rim),
            )
        } else {
            drawLine(
                color = color,
                start = pivot,
                end = Offset(pivot.x, pivot.y - neckEnd),
                strokeWidth = neckW,
                cap = StrokeCap.Round,
            )
            drawRoundRect(
                color = color,
                topLeft = tl,
                size = sz,
                cornerRadius = rad,
            )
        }
    }
}
