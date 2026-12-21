package com.andrej.glasstv.screensaver

import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path as AndroidPath
import android.graphics.RectF
import android.graphics.Typeface
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.asComposePath
import com.andrej.glasstv.ui.textOutline
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sign
import kotlin.math.sin

/**
 * One vector piece of a watch face numeral, paired with its exact bounds for per-piece
 * specular rim highlights, dispersion, and glass shading.
 */
internal data class FlowPiece(
    val path: Path,
    val bounds: Rect,
)

/** Combines multiple [FlowPiece] shapes into one native [AndroidPath] for EDT/SDF processing. */
internal fun combinePiecesPath(pieces: List<FlowPiece>): AndroidPath = AndroidPath().apply {
    if (pieces.any { it.path.asAndroidPath().fillType == AndroidPath.FillType.EVEN_ODD }) {
        fillType = AndroidPath.FillType.EVEN_ODD
    }
    for (piece in pieces) addPath(piece.path.asAndroidPath())
}

private enum class FlatSide { Left, Right }

/**
 * Tightened 1:1 modular Liquid Glass vector pieces for Apple Watch's watchOS 26 Flow numerals (0–9).
 *
 * Internal splits are tightened to ~2.5–3% hairline gaps so the silhouettes sit in a cohesive,
 * nearly touching block matching Image 1. Circular droplets scale from [box.height] on both axes.
 */
internal fun flowDigitPieces(digit: Char, box: Rect): List<FlowPiece> {
    val b = FlowBuilder(box)
    return when (digit) {
        '0' -> listOf(
            b.superellipse(0.50f, 0.50f, 0.495f, 0.50f, power = 2.75f),
        )
        '1' -> listOf(
            b.circle(cx = 0.21f, cy = 0.225f, rHeight = 0.145f),
            b.capsule(left = 0.44f, top = 0.0f, right = 0.89f, bottom = 1.0f),
        )
        '2' -> listOf(
            b.circle(cx = 0.245f, cy = 0.195f, rHeight = 0.150f),
            b.dCap(left = 0.514f, top = 0.0f, right = 0.98f, bottom = 0.575f, flatSide = FlatSide.Left),
            b.flowTwoBase(),
        )
        '3' -> listOf(
            b.circle(cx = 0.25f, cy = 0.22f, rHeight = 0.150f),
            b.circle(cx = 0.25f, cy = 0.78f, rHeight = 0.150f),
            b.dCap(left = 0.514f, top = 0.0f, right = 0.98f, bottom = 0.486f, flatSide = FlatSide.Left),
            b.dCap(left = 0.514f, top = 0.514f, right = 0.98f, bottom = 1.0f, flatSide = FlatSide.Left),
        )
        '4' -> listOf(
            b.softFourBowl(left = 0.025f, top = 0.015f, right = 0.484f, bottom = 0.625f),
            b.capsule(left = 0.516f, top = 0.0f, right = 0.96f, bottom = 1.0f),
        )
        '5' -> listOf(
            b.flowFiveCap(),
            b.dCap(left = 0.514f, top = 0.425f, right = 0.98f, bottom = 1.0f, flatSide = FlatSide.Left),
            b.circle(cx = 0.245f, cy = 0.805f, rHeight = 0.150f),
        )
        '6' -> listOf(
            b.dCap(left = 0.02f, top = 0.0f, right = 0.484f, bottom = 1.0f, flatSide = FlatSide.Right),
            b.circle(cx = 0.745f, cy = 0.18f, rHeight = 0.160f),
            b.dCap(left = 0.516f, top = 0.375f, right = 0.98f, bottom = 1.0f, flatSide = FlatSide.Left),
        )
        '7' -> listOf(
            b.dCap(left = 0.02f, top = 0.0f, right = 0.505f, bottom = 0.32f, flatSide = FlatSide.Right),
            b.flowSevenStem(),
        )
        '8' -> listOf(
            b.superellipse(0.50f, 0.236f, 0.445f, 0.236f, power = 2.55f),
            b.superellipse(0.50f, 0.752f, 0.495f, 0.248f, power = 2.60f),
        )
        '9' -> listOf(
            b.dCap(left = 0.02f, top = 0.0f, right = 0.484f, bottom = 0.625f, flatSide = FlatSide.Right),
            b.dCap(left = 0.516f, top = 0.0f, right = 0.98f, bottom = 1.0f, flatSide = FlatSide.Left),
            b.circle(cx = 0.255f, cy = 0.82f, rHeight = 0.160f),
        )
        else -> emptyList()
    }
}

private class FlowBuilder(private val box: Rect) {
    private fun px(nx: Float) = box.left + nx * box.width
    private fun py(ny: Float) = box.top + ny * box.height

    private fun finish(raw: AndroidPath): FlowPiece {
        val merged = AndroidPath().apply { op(raw, AndroidPath.Op.UNION) }
        val bounds = RectF()
        merged.computeBounds(bounds, true)
        return FlowPiece(
            path = merged.asComposePath(),
            bounds = Rect(bounds.left, bounds.top, bounds.right, bounds.bottom),
        )
    }

    fun superellipse(cx: Float, cy: Float, rx: Float, ry: Float, power: Float, steps: Int = 72): FlowPiece {
        val p = AndroidPath()
        val exp = 2.0 / power
        val ox = px(cx)
        val oy = py(cy)
        val ax = rx * box.width
        val ay = ry * box.height
        for (i in 0 until steps) {
            val theta = (2.0 * PI * i) / steps
            val ct = cos(theta)
            val st = sin(theta)
            val x = ox + (sign(ct) * abs(ct).pow(exp) * ax).toFloat()
            val y = oy + (sign(st) * abs(st).pow(exp) * ay).toFloat()
            if (i == 0) p.moveTo(x, y) else p.lineTo(x, y)
        }
        p.close()
        return finish(p)
    }

    fun circle(cx: Float, cy: Float, rHeight: Float): FlowPiece {
        val r = rHeight * box.height
        val p = AndroidPath().apply { addCircle(px(cx), py(cy), r, AndroidPath.Direction.CW) }
        return finish(p)
    }

    fun capsule(left: Float, top: Float, right: Float, bottom: Float): FlowPiece {
        val l = px(left)
        val t = py(top)
        val r = px(right)
        val b = py(bottom)
        val rad = min(r - l, b - t) * 0.5f
        val p = AndroidPath().apply { addRoundRect(RectF(l, t, r, b), rad, rad, AndroidPath.Direction.CW) }
        return finish(p)
    }

    fun dCap(left: Float, top: Float, right: Float, bottom: Float, flatSide: FlatSide, innerCorner: Float = 0.042f): FlowPiece {
        val l = px(left)
        val t = py(top)
        val r = px(right)
        val b = py(bottom)
        val w = r - l
        val h = b - t
        val outerR = min(w * 0.90f, h * 0.49f)
        val innerR = min(innerCorner * box.height, min(w, h) * 0.14f)
        val radii = when (flatSide) {
            FlatSide.Right -> floatArrayOf(
                outerR, outerR,
                innerR, innerR,
                innerR, innerR,
                outerR, outerR,
            )
            FlatSide.Left -> floatArrayOf(
                innerR, innerR,
                outerR, outerR,
                outerR, outerR,
                innerR, innerR,
            )
        }
        val p = AndroidPath().apply { addRoundRect(RectF(l, t, r, b), radii, AndroidPath.Direction.CW) }
        return finish(p)
    }

    fun softFourBowl(left: Float, top: Float, right: Float, bottom: Float): FlowPiece {
        val l = px(left)
        val t = py(top)
        val r = px(right)
        val b = py(bottom)
        val w = r - l
        val h = b - t
        val tlR = min(w * 0.92f, h * 0.72f)
        val blR = min(w * 0.45f, h * 0.34f)
        val innerR = min(0.042f * box.height, min(w, h) * 0.16f)
        val radii = floatArrayOf(tlR, tlR, innerR, innerR, innerR, innerR, blR, blR)
        val p = AndroidPath().apply { addRoundRect(RectF(l, t, r, b), radii, AndroidPath.Direction.CW) }
        return finish(p)
    }

    fun flowSevenStem(): FlowPiece {
        val lTop = px(0.536f)
        val rTop = px(0.98f)
        val lBot = px(0.39f)
        val rBot = px(0.835f)
        val t = py(0.0f)
        val b = py(1.0f)
        val w = rTop - lTop
        val h = b - t
        val innerR = 0.042f * box.height
        val topRightR = min(w * 0.85f, h * 0.24f)
        val botR = (rBot - lBot) * 0.5f

        val p = AndroidPath().apply {
            moveTo(lTop + innerR, t)
            lineTo(rTop - topRightR, t)
            cubicTo(rTop - topRightR * 0.22f, t, rTop, t + topRightR * 0.32f, rTop, t + topRightR)
            cubicTo(rTop, t + h * 0.42f, rBot, b - botR - h * 0.20f, rBot, b - botR)
            cubicTo(rBot, b - botR * 0.44f, lBot + botR + botR * 0.56f, b, lBot + botR, b)
            cubicTo(lBot + botR * 0.44f, b, lBot, b - botR * 0.44f, lBot, b - botR)
            cubicTo(lBot, b - botR - h * 0.22f, lTop, t + h * 0.42f, lTop, t + innerR)
            quadTo(lTop, t, lTop + innerR, t)
            close()
        }
        return finish(p)
    }

    fun flowTwoBase(): FlowPiece {
        val p = AndroidPath()
        val left = px(0.02f)
        val midX = px(0.455f)
        val right = px(0.98f)
        val topStep = py(0.475f)
        val barTop = py(0.665f)
        val bottom = py(1.0f)
        val stepR = (midX - left) * 0.48f
        val barR = (bottom - barTop) * 0.48f
        p.addRoundRect(RectF(left, topStep, midX, bottom), stepR, stepR, AndroidPath.Direction.CW)
        val bar = AndroidPath().apply {
            addRoundRect(RectF(left, barTop, right, bottom), barR, barR, AndroidPath.Direction.CW)
        }
        p.op(bar, AndroidPath.Op.UNION)
        return finish(p)
    }

    fun flowFiveCap(): FlowPiece {
        val p = AndroidPath()
        val left = px(0.02f)
        val midX = px(0.455f)
        val right = px(0.98f)
        val top = py(0.0f)
        val barBottom = py(0.335f)
        val stepBottom = py(0.525f)
        val stepR = (midX - left) * 0.48f
        val barR = (barBottom - top) * 0.48f
        p.addRoundRect(RectF(left, top, right, barBottom), barR, barR, AndroidPath.Direction.CW)
        val drop = AndroidPath().apply {
            addRoundRect(RectF(left, top, midX, stepBottom), stepR, stepR, AndroidPath.Direction.CW)
        }
        p.op(drop, AndroidPath.Op.UNION)
        return finish(p)
    }
}

/**
 * Real-font interlocking poster Didone numerals (12, 9, 6, 3) for Apple Watch Typograph (Classic),
 * extracted directly from [typeface] via [textOutline] so overlapping contours merge cleanly and
 * scaled uniformly from each glyph's exact visual ink bounds with zero collisions.
 */
internal fun typographDialNumerals(dial: Rect, typeface: Typeface): List<FlowPiece> {
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.typeface = typeface
        textSize = 240f
        fontFeatureSettings = "lnum, tnum"
    }

    fun place(glyph: String, cxFrac: Float, topFrac: Float, hFrac: Float): FlowPiece {
        val (composePath) = textOutline(paint, glyph)
        val raw = AndroidPath(composePath.asAndroidPath())
        val ink = RectF()
        raw.computeBounds(ink, true)
        val ih = ink.height().coerceAtLeast(1f)
        val scale = (dial.height * hFrac) / ih
        val targetW = ink.width() * scale
        val dx = dial.left + dial.width * cxFrac - targetW * 0.5f - ink.left * scale
        val dy = dial.top + dial.height * topFrac - ink.top * scale
        val m = Matrix().apply {
            setScale(scale, scale)
            postTranslate(dx, dy)
        }
        raw.transform(m)
        val out = RectF()
        raw.computeBounds(out, true)
        return FlowPiece(raw.asComposePath(), Rect(out.left, out.top, out.right, out.bottom))
    }

    // Verified against Bodoni Moda (wght=700, opsz=24): open oval counters in 6 & 9 with airy
    // interlocking 12/9/6/3 rhythm matching Apple Watch Typograph Classic.
    return listOf(
        place("1", cxFrac = 0.320f, topFrac = 0.018f, hFrac = 0.395f),
        place("2", cxFrac = 0.665f, topFrac = 0.015f, hFrac = 0.398f),
        place("9", cxFrac = 0.170f, topFrac = 0.460f, hFrac = 0.355f),
        place("3", cxFrac = 0.830f, topFrac = 0.460f, hFrac = 0.355f),
        place("6", cxFrac = 0.500f, topFrac = 0.610f, hFrac = 0.375f),
    )
}

/**
 * Real-font stacked oblique outlines for Apple Watch Nike Digital (`HH` / `mm`), extracted from
 * [typeface] (Futura Condensed ExtraBold when pushed via `tools/push_fonts.sh`, else OFL Barlow
 * Condensed Black) via [textOutline] with ~10.5° forward slant (`textSkewX = -0.185f`).
 */
internal fun nikeTimePieces(
    hours: String,
    minutes: String,
    typeface: Typeface,
    digitHeightPx: Float,
    vGapPx: Float,
    blockWidthPx: Float,
    originX: Float,
    originY: Float,
    rightAlign: Boolean,
    condenseX: Float = 0.90f,
): List<FlowPiece> {
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.typeface = typeface
        textSize = 240f
        textSkewX = -0.185f
        letterSpacing = -0.025f
        fontFeatureSettings = "tnum"
    }

    fun buildLine(text: String, lineTop: Float): FlowPiece {
        val (composePath) = textOutline(paint, text)
        val raw = AndroidPath(composePath.asAndroidPath())
        val ink = RectF()
        raw.computeBounds(ink, true)
        val ih = ink.height().coerceAtLeast(1f)
        val scaleY = digitHeightPx / ih
        val scaleX = scaleY * condenseX
        val targetW = ink.width() * scaleX
        val dx = if (rightAlign) {
            originX + blockWidthPx - targetW - ink.left * scaleX
        } else {
            originX - ink.left * scaleX
        }
        val dy = lineTop - ink.top * scaleY
        val m = Matrix().apply {
            setScale(scaleX, scaleY)
            postTranslate(dx, dy)
        }
        raw.transform(m)
        val out = RectF()
        raw.computeBounds(out, true)
        return FlowPiece(raw.asComposePath(), Rect(out.left, out.top, out.right, out.bottom))
    }

    val topLine = buildLine(hours, originY)
    val botLine = buildLine(minutes, originY + digitHeightPx + vGapPx)
    return listOf(topLine, botLine)
}

/** Proportional advance width (fraction of digit height) for each Apple iPhone Rails glyph. */
internal fun railsGlyphAdvance(ch: Char): Float = when (ch) {
    '0' -> 0.67f
    '1' -> 0.42f
    '2' -> 0.64f
    '3' -> 0.64f
    '4' -> 0.72f
    '5' -> 0.64f
    '6' -> 0.67f
    '7' -> 0.60f
    '8' -> 0.67f
    '9' -> 0.67f
    ':' -> 0.28f
    else -> 0.50f
}

/** Exact single-line width matching [railsTimePieces]. */
internal fun railsLineWidth(text: String, digitHeightPx: Float, letterGapPx: Float): Float {
    if (text.isEmpty()) return 0f
    var w = 0f
    for (i in text.indices) {
        w += railsGlyphAdvance(text[i]) * digitHeightPx
        if (i < text.lastIndex) w += letterGapPx
    }
    return w
}

/**
 * Single-line Apple iPhone Lock Screen / StandBy "Rails" (`PRTimeFontIdentifierRail`) vector pieces.
 * Every centerline rail stroke is expanded with rounded caps/joins via [Paint.getFillPath] and
 * unioned into one non-overlapping filled contour per glyph so Liquid Glass refraction, Fresnel
 * specular rims, two-layer optical shadows, and Classic solid fills all work identically.
 */
internal fun railsTimePieces(
    text: String,
    digitHeightPx: Float,
    letterGapPx: Float,
    originX: Float,
    originY: Float,
    strokeFrac: Float,
    gapFrac: Float,
): List<FlowPiece> {
    val pieces = ArrayList<FlowPiece>(text.length)
    val builder = RailsBuilder(digitHeightPx, strokeFrac, gapFrac)
    var x = originX
    for (i in text.indices) {
        val ch = text[i]
        val gw = railsGlyphAdvance(ch) * digitHeightPx
        builder.buildGlyph(ch, gw, x, originY)?.let { pieces += it }
        x += gw + letterGapPx
    }
    return pieces
}

/** Two-line stacked layout (`HH` above `mm`) for `StackLeft` / `StackRight` big Rails clocks. */
internal fun railsStackedPieces(
    hours: String,
    minutes: String,
    digitHeightPx: Float,
    hGapPx: Float,
    vGapPx: Float,
    blockWidthPx: Float,
    originX: Float,
    originY: Float,
    rightAlign: Boolean,
    strokeFrac: Float,
    gapFrac: Float,
): List<FlowPiece> {
    val topW = railsLineWidth(hours, digitHeightPx, hGapPx)
    val botW = railsLineWidth(minutes, digitHeightPx, hGapPx)
    val topX = if (rightAlign) originX + blockWidthPx - topW else originX
    val botX = if (rightAlign) originX + blockWidthPx - botW else originX
    return railsTimePieces(hours, digitHeightPx, hGapPx, topX, originY, strokeFrac, gapFrac) +
        railsTimePieces(minutes, digitHeightPx, hGapPx, botX, originY + digitHeightPx + vGapPx, strokeFrac, gapFrac)
}

private class RailsBuilder(
    private val h: Float,
    strokeFrac: Float,
    gapFrac: Float,
) {
    private val sw = strokeFrac * h
    private val gap = gapFrac * h
    private val p = sw + gap
    private val r = sw * 0.5f
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = sw
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    private fun expandAndUnion(target: AndroidPath, stroke: AndroidPath) {
        val expanded = AndroidPath()
        strokePaint.getFillPath(stroke, expanded)
        if (target.isEmpty) target.set(expanded) else target.op(expanded, AndroidPath.Op.UNION)
    }

    private fun addLine(out: AndroidPath, x0: Float, y0: Float, x1: Float, y1: Float) {
        val s = AndroidPath().apply {
            moveTo(x0, y0)
            lineTo(x1, y1)
        }
        expandAndUnion(out, s)
    }

    private fun addOval(out: AndroidPath, cx: Float, cy: Float, rx: Float, ry: Float) {
        if (rx <= 0.5f || ry <= 0.5f) return
        val s = AndroidPath().apply {
            addOval(RectF(cx - rx, cy - ry, cx + rx, cy + ry), AndroidPath.Direction.CW)
        }
        expandAndUnion(out, s)
    }

    private fun addArc(out: AndroidPath, cx: Float, cy: Float, rx: Float, ry: Float, startDeg: Float, sweepDeg: Float) {
        if (rx <= 0.5f || ry <= 0.5f) return
        val s = AndroidPath().apply {
            addArc(RectF(cx - rx, cy - ry, cx + rx, cy + ry), startDeg, sweepDeg)
        }
        expandAndUnion(out, s)
    }

    private fun buildRaw(ch: Char, w: Float): AndroidPath? {
        val out = AndroidPath()
        when (ch) {
            '0' -> {
                val cy = 0.50f * h
                val ryO = 0.50f * h - r
                val ryM = ryO - p
                val ryI = (ryM - p).coerceAtLeast(1f)
                val rxM = (w - sw - p) * 0.5f
                val rxO = rxM + p
                val rxI = (rxM - p).coerceAtLeast(1f)
                val cx = r + rxM
                // Exact Apple SF Rail 3-track stagger: closed middle oval, outer right C-arc, inner left C-arc.
                addOval(out, cx, cy, rxM, ryM)
                addArc(out, cx, cy, rxO, ryO, -90f, 180f)
                addArc(out, cx, cy, rxI, ryI, -96f, -168f)
            }
            '1' -> {
                val xR = w - r - 0.01f * h
                val xL = xR - p
                addLine(out, xR, r, xR, h - r)
                addLine(out, xL, r, xL, h - r)
                // Detached ~35° double-rail flag lowered ~10% from cap height with plumb vertical caps.
                val fx1 = xL - 1.15f * p
                val fx0 = r
                val fy1 = r + 0.11f * h
                val fy0 = fy1 + (fx1 - fx0) * 0.70f
                // Exact vertical shift for perpendicular pitch p at slope 0.70 (1/cos ≈ 1.221).
                val dyShift = p * 1.221f
                addLine(out, fx0, fy0, fx1, fy1)
                addLine(out, fx0, fy0 + dyShift, fx1, fy1 + dyShift)
            }
            ':' -> {
                val cx = 0.095f * h
                val rIn = 0.043f * h
                val rOut = rIn + p * 0.96f
                for (cy in listOf(0.28f * h, 0.72f * h)) {
                    addOval(out, cx, cy, rIn, rIn)
                    addArc(out, cx, cy, rOut, rOut, -84f, 168f)
                }
            }
            '2' -> {
                val cx = w * 0.50f - p * 0.28f
                val ryO = 0.285f * h
                val cy = r + ryO
                val rxO = w - r - cx
                val rxM = (rxO - p).coerceAtLeast(1f)
                val ryM = (ryO - p).coerceAtLeast(1f)
                val rxI = (rxM - p).coerceAtLeast(1f)
                val ryI = (ryM - p).coerceAtLeast(1f)
                val baseBotY = h - r
                val baseTopY = h - r - p
                val endDeg = 28f
                val endRad = endDeg * PI / 180.0

                // 1) Inner upper-left arch stopping at 12:00.
                addArc(out, cx, cy, rxI, ryI, 180f, 90f)

                // 2) Continuous middle track: arch 180° -> 28° -> diagonal to (r, baseTopY) -> upper baseline.
                val sMX = cx + (rxM * cos(endRad)).toFloat()
                val sMY = cy + (ryM * sin(endRad)).toFloat()
                val middle = AndroidPath().apply {
                    addArc(RectF(cx - rxM, cy - ryM, cx + rxM, cy + ryM), 180f, 208f)
                    lineTo(r, baseTopY)
                    lineTo(w - r, baseTopY)
                }
                expandAndUnion(out, middle)

                // 3) Detached outer-right arch (12:00 -> 28°) + parallel outer diagonal stopping cleanly above upper baseline.
                val dx = r - sMX
                val dy = baseTopY - sMY
                val sOX = cx + (rxO * cos(endRad)).toFloat()
                val sOY = cy + (ryO * sin(endRad)).toFloat()
                val stopY = baseTopY - 1.15f * p
                val tStop = if (abs(dy) > 1e-3f) ((stopY - sOY) / dy).coerceAtLeast(0f) else 0f
                val oEndX = sOX + dx * tStop
                val outerDiag = AndroidPath().apply {
                    addArc(RectF(cx - rxO, cy - ryO, cx + rxO, cy + ryO), -90f, 118f)
                    lineTo(oEndX, stopY)
                }
                expandAndUnion(out, outerDiag)

                // 4) Detached full bottom baseline rail.
                addLine(out, r, baseBotY, w - r, baseBotY)
            }
            '3' -> {
                val yMid = 0.455f * h
                val cx = w * 0.50f - p * 0.30f
                val ryMU = (yMid - (r + p)) * 0.5f
                val cyU = r + p + ryMU
                val ryOutU = ryMU + p
                val ryIU = (ryMU - p).coerceAtLeast(1f)
                val rxOutU = w - r - cx - 0.025f * w
                val rxMU = (rxOutU - p).coerceAtLeast(1f)
                val rxIU = (rxMU - p).coerceAtLeast(1f)

                val ryML = ((h - r - p) - yMid) * 0.5f
                val cyL = yMid + ryML
                val ryOutL = ryML + p
                val ryIL = (ryML - p).coerceAtLeast(1f)
                val rxOutL = w - r - cx
                val rxML = (rxOutL - p).coerceAtLeast(1f)
                val rxIL = (rxML - p).coerceAtLeast(1f)

                // 1) Continuous middle track + extended single-rail waist bar (~45-50% width).
                val mid = AndroidPath().apply {
                    addArc(RectF(cx - rxMU, cyU - ryMU, cx + rxMU, cyU + ryMU), 180f, 270f)
                    lineTo(cx - 0.18f * w, yMid)
                    lineTo(cx, yMid)
                    arcTo(RectF(cx - rxML, cyL - ryML, cx + rxML, cyL + ryML), -90f, 250f, false)
                }
                expandAndUnion(out, mid)

                // 2) Upper-left inner arc (stops at 12:00).
                addArc(out, cx, cyU, rxIU, ryIU, 180f, 90f)
                // 3) Upper-right outer arc extended slightly past 12:00 (~11:20) and stopping cleanly above waist.
                addArc(out, cx, cyU, rxOutU, ryOutU, -110f, 150f)
                // 4) Lower-right outer arc starting cleanly below waist and extending past 6:00 (~6:35).
                addArc(out, cx, cyL, rxOutL, ryOutL, -40f, 150f)
                // 5) Lower-left inner arc (stops at 160°).
                addArc(out, cx, cyL, rxIL, ryIL, 90f, 70f)
            }
            '4' -> {
                val xR = w - r - 0.185f * h
                val xL = xR - p
                val yCrossTop = 0.72f * h
                val yCrossBot = yCrossTop + p
                val gStem = 0.85f * p
                // 1) Unbroken full-height vertical double-rail stem.
                addLine(out, xR, r, xR, h - r)
                addLine(out, xL, r, xL, h - r)
                // 2) Continuous outer left diagonal + upper left crossbar.
                val d0x = xL - gStem
                val d0y = r
                val outerLeft = AndroidPath().apply {
                    moveTo(d0x, d0y)
                    lineTo(r, yCrossTop)
                    lineTo(d0x, yCrossTop)
                }
                expandAndUnion(out, outerLeft)
                // 3) Detached inner diagonal shifted down-right by perpendicular pitch p.
                val dx = r - d0x
                val dy = yCrossTop - d0y
                val len = hypot(dx, dy).coerceAtLeast(1e-3f)
                var nx = -dy / len
                var ny = dx / len
                if (ny < 0f) {
                    nx = -nx
                    ny = -ny
                }
                val baseX = d0x + nx * p
                val baseY = d0y + ny * p
                val tTop = if (abs(dx) > 1e-3f) (d0x - baseX) / dx else 0f
                val iStartY = (baseY + dy * tTop).coerceAtLeast(r)
                val iEndY = yCrossTop - 1.05f * p
                val tEnd = if (abs(dy) > 1e-3f) (iEndY - baseY) / dy else 1f
                val iEndX = (baseX + dx * tEnd).coerceIn(r, d0x)
                addLine(out, d0x, iStartY, iEndX, iEndY)
                // 4) Detached lower left crossbar.
                addLine(out, r, yCrossBot, d0x, yCrossBot)
                // 5) Crisp protruding right horizontal double-rail stubs (=), ~0.10-0.12H long.
                val stubX = xR + gStem
                if (stubX < w - r) {
                    addLine(out, stubX, yCrossTop, w - r, yCrossTop)
                    addLine(out, stubX, yCrossBot, w - r, yCrossBot)
                }
            }
            '5' -> {
                val yBowlMidTop = 0.40f * h
                val yBowlMidBot = h - r - p
                val ryM = (yBowlMidBot - yBowlMidTop) * 0.5f
                val cy = yBowlMidTop + ryM
                val ryO = ryM + p
                val ryI = (ryM - p).coerceAtLeast(1f)
                val cx = w * 0.50f - p * 0.30f
                val rxO = w - r - cx
                val rxM = (rxO - p).coerceAtLeast(1f)
                val rxI = (rxM - p).coerceAtLeast(1f)
                val xTL = r + 0.085f * w
                val xBL = r + 0.04f * w
                val topRight = w - r - 0.11f * w

                // 1) Outer top bar + slightly tilted left stem.
                val outerL = AndroidPath().apply {
                    moveTo(topRight, r)
                    lineTo(xTL, r)
                    lineTo(xBL, yBowlMidTop + 0.025f * h)
                }
                expandAndUnion(out, outerL)

                // 2) Inner top bar + inner stem smoothly easing into middle belly arc (-138° -> +160°).
                val innerMid = AndroidPath().apply {
                    moveTo(topRight, r + p)
                    lineTo(xTL + p, r + p)
                    lineTo(xBL + p, yBowlMidTop + 0.04f * h)
                    arcTo(RectF(cx - rxM, cy - ryM, cx + rxM, cy + ryM), -138f, 298f, false)
                }
                expandAndUnion(out, innerMid)

                // 3) Detached outer-right belly C-arc (12:00 -> 6:00).
                addArc(out, cx, cy, rxO, ryO, -90f, 180f)
                // 4) Detached inner-left bottom belly arc (6:00 -> 160°).
                addArc(out, cx, cy, rxI, ryI, 90f, 70f)
            }
            '6' -> {
                val yBowlMidTop = 0.430f * h
                val yBowlMidBot = h - r - p
                val ryM = (yBowlMidBot - yBowlMidTop) * 0.5f
                val cy = yBowlMidTop + ryM
                val ryO = ryM + p
                val ryI = (ryM - p).coerceAtLeast(1f)
                val cx = w * 0.50f - p * 0.30f
                val rxO = w - r - cx
                val rxM = (rxO - p).coerceAtLeast(1f)
                val rxI = (rxM - p).coerceAtLeast(1f)
                val archCy = 0.455f * h
                val archRyM = (archCy - (r + p)).coerceAtLeast(1f)
                val archRyO = archRyM + p
                val archRyI = (archRyM - p).coerceAtLeast(1f)

                // 1) Lower closed middle oval.
                addOval(out, cx, cy, rxM, ryM)
                // 2) Continuous rounded upper arch (-36° -> 180°) + vertical tangent bridge meeting the bowl cleanly at (cx - rxM, cy).
                val upperSpine = AndroidPath().apply {
                    arcTo(RectF(cx - rxM, archCy - archRyM, cx + rxM, archCy + archRyM), -36f, -144f, true)
                    lineTo(cx - rxM, cy)
                }
                expandAndUnion(out, upperSpine)
                // 3) Outer-right upper arch cap (12:00 -> -36°).
                addArc(out, cx, archCy, rxO, archRyO, -90f, 54f)
                // 4) Inner-left upper spine cleanly detached above bowl shoulder (196° -> 12:00).
                addArc(out, cx, archCy, rxI, archRyI, 196f, 74f)
                // 5) Lower bowl outer-right C-arc (12:00 -> 6:00).
                addArc(out, cx, cy, rxO, ryO, -90f, 180f)
                // 6) Lower bowl inner-left C-arc.
                addArc(out, cx, cy, rxI, ryI, -96f, -168f)
            }
            '7' -> {
                val topRX = w - r - p * 0.72f
                val botLX = 0.28f * w
                // 1) Continuous outer top bar + left diagonal.
                val main = AndroidPath().apply {
                    moveTo(r, r)
                    lineTo(topRX, r)
                    lineTo(botLX, h - r)
                }
                expandAndUnion(out, main)
                // 2) Detached inner top bar.
                addLine(out, r, r + p, (topRX - 1.45f * p).coerceAtLeast(r), r + p)
                // 3) Detached parallel right diagonal with exact perpendicular spacing p (stays inside [r, w - r]).
                val dx = botLX - topRX
                val dy = (h - r) - r
                val len = hypot(dx, dy).coerceAtLeast(1e-3f)
                var nx = -dy / len
                var ny = dx / len
                if (ny < 0f) {
                    nx = -nx
                    ny = -ny
                }
                val baseX = topRX + nx * p
                val baseY = r + ny * p
                val startY = r + 1.15f * p
                val tStart = if (abs(dy) > 1e-3f) (startY - baseY) / dy else 0f
                val tEnd = if (abs(dy) > 1e-3f) ((h - r) - baseY) / dy else 1f
                addLine(out, baseX + dx * tStart, startY, (baseX + dx * tEnd).coerceAtMost(w - r), h - r)
            }
            '8' -> {
                val yMid = 0.455f * h
                val cx = w * 0.50f - p * 0.30f
                val ryMU = (yMid - (r + p)) * 0.5f
                val cyU = r + p + ryMU
                val ryOutU = ryMU + p
                val ryIU = (ryMU - p).coerceAtLeast(1f)
                val rxOutU = w - r - cx - 0.032f * w
                val rxMU = (rxOutU - p).coerceAtLeast(1f)
                val rxIU = (rxMU - p).coerceAtLeast(1f)

                val ryML = ((h - r - p) - yMid) * 0.5f
                val cyL = yMid + ryML
                val ryOutL = ryML + p
                val ryIL = (ryML - p).coerceAtLeast(1f)
                val rxOutL = w - r - cx
                val rxML = (rxOutL - p).coerceAtLeast(1f)
                val rxIL = (rxML - p).coerceAtLeast(1f)

                // Exact Apple stacked ovals: outer arcs stop cleanly at ±36° from horizontal so waist NEVER X-crosses.
                addOval(out, cx, cyU, rxMU, ryMU)
                addOval(out, cx, cyL, rxML, ryML)
                addArc(out, cx, cyU, rxOutU, ryOutU, -90f, 126f)
                addArc(out, cx, cyU, rxIU, ryIU, -96f, -168f)
                addArc(out, cx, cyL, rxOutL, ryOutL, -36f, 126f)
                addArc(out, cx, cyL, rxIL, ryIL, -96f, -168f)
            }
            '9' -> {
                val yBowlMidTop = r + p
                val yBowlMidBot = 0.570f * h
                val ryM = (yBowlMidBot - yBowlMidTop) * 0.5f
                val cy = yBowlMidTop + ryM
                val ryO = ryM + p
                val ryI = (ryM - p).coerceAtLeast(1f)
                val cx = w * 0.50f - p * 0.30f
                val rxO = w - r - cx
                val rxM = (rxO - p).coerceAtLeast(1f)
                val rxI = (rxM - p).coerceAtLeast(1f)
                val archCy = 0.545f * h
                val archRyM = ((h - r - p) - archCy).coerceAtLeast(1f)
                val archRyO = archRyM + p
                val archRyI = (archRyM - p).coerceAtLeast(1f)

                // 1) Upper closed middle oval.
                addOval(out, cx, cy, rxM, ryM)
                // 2) Continuous lower tail arch (144° -> 0°) + vertical tangent bridge meeting the upper bowl cleanly at (cx + rxM, cy).
                val lowerSpine = AndroidPath().apply {
                    arcTo(RectF(cx - rxM, archCy - archRyM, cx + rxM, archCy + archRyM), 144f, -144f, true)
                    lineTo(cx + rxM, cy)
                }
                expandAndUnion(out, lowerSpine)
                // 3) Unbroken outer-right C-arc continuing smoothly down the right spine to 6:00.
                val outerSpine = AndroidPath().apply {
                    addArc(RectF(cx - rxO, cy - ryO, cx + rxO, cy + ryO), -90f, 90f)
                    lineTo(cx + rxO, archCy)
                    arcTo(RectF(cx - rxO, archCy - archRyO, cx + rxO, archCy + archRyO), 0f, 90f, false)
                }
                expandAndUnion(out, outerSpine)
                // 4) Upper bowl inner-left C-arc.
                addArc(out, cx, cy, rxI, ryI, -96f, -168f)
                // 5) Upper bowl outer bottom-right arc (54° -> 90°, cleanly detached from right spine, ending plumb at 6:00).
                addArc(out, cx, cy, rxO, ryO, 54f, 36f)
                // 6) Inner-left bottom tail arc (6:00 -> 144°).
                addArc(out, cx, archCy, rxI, archRyI, 90f, 54f)
            }
            else -> return null
        }
        out.fillType = AndroidPath.FillType.EVEN_ODD
        return out
    }

    fun buildGlyph(ch: Char, w: Float, originX: Float, originY: Float): FlowPiece? {
        val raw = buildRaw(ch, w) ?: return null
        if (raw.isEmpty) return null
        raw.offset(originX, originY)
        val b = RectF()
        raw.computeBounds(b, true)
        return FlowPiece(raw.asComposePath(), Rect(b.left, b.top, b.right, b.bottom))
    }
}
