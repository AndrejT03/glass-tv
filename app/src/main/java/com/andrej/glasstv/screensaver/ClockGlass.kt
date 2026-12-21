package com.andrej.glasstv.screensaver

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color as AndroidColor
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path as AndroidPath
import android.graphics.RectF
import android.graphics.Typeface
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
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
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFontFamilyResolver
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.andrej.glasstv.ui.DisplayFont
import com.andrej.glasstv.ui.glass.boxBlur
import com.andrej.glasstv.ui.textOutline
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * A small software-readable snapshot (480x270 ARGB_8888) of the active static screensaver photo,
 * used by [ClockGlass] to compute real CPU Liquid Glass backdrop refraction once per minute/photo.
 * Never wraps a [Bitmap.Config.HARDWARE] bitmap.
 */
@Immutable
class SaverBackdrop(
    val id: String,
    val sample: Bitmap,
)

val LocalSaverBackdrop = compositionLocalOf<SaverBackdrop?> { null }

/**
 * Deterministic, hardware-independent pre-baked two-layer optical shadow (wide ambient elevation
 * shadow + tight high-contrast contact shadow) drawn strictly outside the glass contour via
 * [ClipOp.Difference]. Replaces [Paint.setShadowLayer], whose shadow alpha was multiplied by the
 * source path's near-zero alpha on Android 12 HWUI/Skia.
 */
@Immutable
internal class GlassShadowLayer(
    val image: ImageBitmap,
    val dstOffset: IntOffset,
    val dstSize: IntSize,
)

/**
 * Exact O(N) 2D Euclidean Distance Transform (Felzenszwalb & Huttenlocher), RGBA SDF normal-map
 * baking for [FlowGlView], CPU refracting colorless Liquid Glass rendering over static photo
 * savers, pre-baked two-layer optical drop shadows, and dry colorless specular glass drawing over
 * hardware video/GL surfaces.
 */
internal object ClockGlass {
    private const val INF = 1e12f
    private const val SATURATION = 1.18f
    private const val LIGHT_X = -0.38f
    private const val LIGHT_Y = -0.92f
    private const val VIRTUAL_W = 960f
    private const val VIRTUAL_H = 540f

    private class BlurredSample(val w: Int, val h: Int, val px: IntArray)

    // Tiny 2-entry cache so switching or dual-fading clocks don't re-blur the same backdrop photo.
    private val blurCache = object : LinkedHashMap<String, BlurredSample>(4, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, BlurredSample>?) = size > 2
    }

    // 16-entry LRU cache of pre-baked optical shadows so Settings previews never re-blur on the UI thread.
    private val shadowCache = object : LinkedHashMap<String, GlassShadowLayer>(20, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, GlassShadowLayer>?) = size > 16
    }

    @Synchronized
    private fun getCachedShadow(key: String): GlassShadowLayer? = shadowCache[key]

    @Synchronized
    private fun putCachedShadow(key: String, layer: GlassShadowLayer): GlassShadowLayer {
        shadowCache[key] = layer
        return layer
    }

    @Synchronized
    private fun blurredPixels(backdrop: SaverBackdrop): BlurredSample {
        blurCache[backdrop.id]?.let { return it }
        val src = backdrop.sample
        val blurred = boxBlur(src, radius = 2, passes = 2)
        val bw = blurred.width
        val bh = blurred.height
        val px = IntArray(bw * bh)
        blurred.getPixels(px, 0, bw, 0, 0, bw, bh)
        blurred.recycle()
        return BlurredSample(bw, bh, px).also { blurCache[backdrop.id] = it }
    }

    /**
     * Builds a top-down RGBA signed-distance + outward-normal texture for OpenGL ES 2.0:
     * R = nx*0.5 + 0.5, G = ny*0.5 + 0.5, B = clamp(sd/bevelPx, 0, 1), A = smooth AA mask.
     */
    fun buildSdfRgba(path: AndroidPath, w: Int, h: Int, bevelPx: Float): ByteBuffer {
        val alpha = rasterizeAlpha(path, w, h, scale = 1f)
        val n = w * h
        val inside = BooleanArray(n) { (alpha[it].toInt() and 0xFF) >= 128 }
        val outside = BooleanArray(n) { !inside[it] }
        val dIn = exactEdt2d(inside, w, h)
        val dOut = exactEdt2d(outside, w, h)
        val sdRaw = FloatArray(n) { i ->
            val inn = if (dIn[i] > 0f) sqrt(dIn[i]) - 0.5f else 0f
            val out = if (dOut[i] > 0f) sqrt(dOut[i]) - 0.5f else 0f
            inn - out
        }
        // Smooth float SDF (2x 3x3 box pass) so Sobel normals have zero radial stair-step spokes.
        val sdNorm = smoothField3x3(smoothField3x3(sdRaw, w, h), w, h)

        val invBevel = 1f / bevelPx.coerceAtLeast(1f)
        val buf = ByteBuffer.allocateDirect(n * 4).order(ByteOrder.nativeOrder())
        for (y in 0 until h) {
            val ym = max(0, y - 1) * w
            val yp = min(h - 1, y + 1) * w
            val row = y * w
            for (x in 0 until w) {
                val xm = max(0, x - 1)
                val xp = min(w - 1, x + 1)
                val d = sdRaw[row + x]
                // sd grows inward, so (-gx, -gy) points outward toward the rim (Sobel 3x3).
                val gx = (sdNorm[ym + xp] + 2f * sdNorm[row + xp] + sdNorm[yp + xp]) -
                    (sdNorm[ym + xm] + 2f * sdNorm[row + xm] + sdNorm[yp + xm])
                val gy = (sdNorm[yp + xm] + 2f * sdNorm[yp + x] + sdNorm[yp + xp]) -
                    (sdNorm[ym + xm] + 2f * sdNorm[ym + x] + sdNorm[ym + xp])
                val len = sqrt(gx * gx + gy * gy)
                val nx: Float
                val ny: Float
                if (len > 1e-4f) {
                    nx = -gx / len
                    ny = -gy / len
                } else {
                    nx = 0f
                    ny = -1f
                }
                val r = ((nx * 0.5f + 0.5f) * 255f + 0.5f).toInt().coerceIn(0, 255)
                val g = ((ny * 0.5f + 0.5f) * 255f + 0.5f).toInt().coerceIn(0, 255)
                val b = ((sdNorm[row + x] * invBevel).coerceIn(0f, 1f) * 255f + 0.5f).toInt().coerceIn(0, 255)
                val a = (((d + 0.75f).coerceIn(0f, 1.5f) / 1.5f) * 255f + 0.5f).toInt().coerceIn(0, 255)
                buf.put(r.toByte())
                buf.put(g.toByte())
                buf.put(b.toByte())
                buf.put(a.toByte())
            }
        }
        buf.position(0)
        return buf
    }

    private fun smoothField3x3(src: FloatArray, w: Int, h: Int): FloatArray {
        val dst = FloatArray(w * h)
        for (y in 0 until h) {
            val ym = max(0, y - 1) * w
            val y0 = y * w
            val yp = min(h - 1, y + 1) * w
            for (x in 0 until w) {
                val xm = max(0, x - 1)
                val xp = min(w - 1, x + 1)
                val sum = src[ym + xm] + 2f * src[ym + x] + src[ym + xp] +
                    2f * src[y0 + xm] + 4f * src[y0 + x] + 2f * src[y0 + xp] +
                    src[yp + xm] + 2f * src[yp + x] + src[yp + xp]
                dst[y0 + x] = sum * (1f / 16f)
            }
        }
        return dst
    }

    /**
     * Renders colorless refracting Liquid Glass pixels for [path] at 1 px = 1 design dp over
     * [backdrop]. Zero milky white body fill, zero dark plastic inner strokes.
     */
    fun renderRefractedGlass(
        path: AndroidPath,
        widthDp: Int,
        heightDp: Int,
        screenOriginDp: Offset,
        backdrop: SaverBackdrop,
        bevelDp: Float,
        reachDp: Float,
        lensZoom: Float = 1.07f,
        dispersion: Float = 0.16f,
    ): Bitmap {
        val w = widthDp.coerceAtLeast(2)
        val h = heightDp.coerceAtLeast(2)
        val alphaMask = rasterizeAlpha(path, w, h, scale = 1f)
        val n = w * h
        val inside = BooleanArray(n) { (alphaMask[it].toInt() and 0xFF) >= 128 }
        val outside = BooleanArray(n) { !inside[it] }
        val dIn = exactEdt2d(inside, w, h)
        val dOut = exactEdt2d(outside, w, h)
        val sd = FloatArray(n) { i ->
            val inn = if (dIn[i] > 0f) sqrt(dIn[i]) - 0.5f else 0f
            val out = if (dOut[i] > 0f) sqrt(dOut[i]) - 0.5f else 0f
            inn - out
        }

        val sample = blurredPixels(backdrop)
        val bw = sample.w
        val bh = sample.h
        val bpx = sample.px
        // Center-crop mapping from 960x540 design space into the 480x270 software backdrop.
        val coverScale = max(VIRTUAL_W / bw, VIRTUAL_H / bh)
        val cropDx = (VIRTUAL_W - bw * coverScale) * 0.5f
        val cropDy = (VIRTUAL_H - bh * coverScale) * 0.5f
        val invCover = 1f / coverScale

        val out = IntArray(n)
        val cx = w * 0.5f
        val cy = h * 0.5f
        val lensPull = (1f / lensZoom) - 1f
        val safeBevel = bevelDp.coerceAtLeast(1f)

        for (y in 0 until h) {
            val ym = max(0, y - 1) * w
            val yp = min(h - 1, y + 1) * w
            val row = y * w
            val dyCenter = (y + 0.5f) - cy
            val syBase = screenOriginDp.y + y + 0.5f
            for (x in 0 until w) {
                val d = sd[row + x]
                if (d <= -0.75f) continue

                val xm = max(0, x - 1)
                val xp = min(w - 1, x + 1)
                val gx = sd[row + xp] - sd[row + xm]
                val gy = sd[yp + x] - sd[ym + x]
                val len = sqrt(gx * gx + gy * gy)
                val nx: Float
                val ny: Float
                if (len > 1e-4f) {
                    nx = -gx / len
                    ny = -gy / len
                } else {
                    nx = 0f
                    ny = -1f
                }

                // Gentle convex lens magnification inside the numeral + strong edge bevel refraction.
                val dxCenter = (x + 0.5f) - cx
                val t = (1f - d / safeBevel).coerceIn(0f, 1f)
                val f = t * t
                val baseX = screenOriginDp.x + x + 0.5f + dxCenter * lensPull
                val baseY = syBase + dyCenter * lensPull

                var r: Float
                var g: Float
                var b: Float
                if (f > 0.002f) {
                    val reach = reachDp * f * t
                    val rx = (baseX + nx * reach * 0.90f - cropDx) * invCover
                    val ry = (baseY + ny * reach * 0.90f - cropDy) * invCover
                    val gxPt = (baseX + nx * reach - cropDx) * invCover
                    val gyPt = (baseY + ny * reach - cropDy) * invCover
                    val bxPt = (baseX + nx * reach * (1f + dispersion) - cropDx) * invCover
                    val byPt = (baseY + ny * reach * (1f + dispersion) - cropDy) * invCover
                    r = sampleChannel(bpx, bw, bh, rx, ry, 16)
                    g = sampleChannel(bpx, bw, bh, gxPt, gyPt, 8)
                    b = sampleChannel(bpx, bw, bh, bxPt, byPt, 0)
                } else {
                    val sx = (baseX - cropDx) * invCover
                    val sy = (baseY - cropDy) * invCover
                    r = sampleChannel(bpx, bw, bh, sx, sy, 16)
                    g = sampleChannel(bpx, bw, bh, sx, sy, 8)
                    b = sampleChannel(bpx, bw, bh, sx, sy, 0)
                }

                // Mild optical vibrancy (0% milky white body fill).
                val luma = 0.213f * r + 0.715f * g + 0.072f * b
                r = luma + (r - luma) * SATURATION
                g = luma + (g - luma) * SATURATION
                b = luma + (b - luma) * SATURATION

                // Directional caustic rim light (no dark plastic inner strokes).
                val facing = nx * LIGHT_X + ny * LIGHT_Y
                val lit = max(0f, facing)
                val away = max(0f, -facing)
                val lift = f * (0.04f + 0.28f * lit * lit) + f * 0.14f * away * away
                r += (255f - r) * lift
                g += (255f - g) * lift
                b += (255f - b) * lift
                val dim = 1f - f * 0.10f * away
                r *= dim
                g *= dim
                b *= dim

                val a = ((d + 0.75f).coerceIn(0f, 1.5f) / 1.5f)
                out[row + x] = (clamp8(a * 255f) shl 24) or (clamp8(r) shl 16) or (clamp8(g) shl 8) or clamp8(b)
            }
        }
        return Bitmap.createBitmap(out, w, h, Bitmap.Config.ARGB_8888)
    }

    private fun rasterizeAlpha(path: AndroidPath, w: Int, h: Int, scale: Float): ByteArray {
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ALPHA_8)
        val canvas = Canvas(bmp)
        if (scale != 1f) canvas.scale(scale, scale)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = AndroidColor.WHITE
            style = Paint.Style.FILL
        }
        canvas.drawPath(path, paint)
        val buf = ByteBuffer.allocate(w * h)
        bmp.copyPixelsToBuffer(buf)
        bmp.recycle()
        return buf.array()
    }

    /** Exact O(w*h) 2D squared Euclidean distance to the nearest pixel where [mask] is false. */
    private fun exactEdt2d(mask: BooleanArray, w: Int, h: Int): FloatArray {
        val n = w * h
        val grid = FloatArray(n) { if (mask[it]) INF else 0f }
        val maxDim = max(w, h)
        val f = FloatArray(maxDim)
        val d = FloatArray(maxDim)
        val v = IntArray(maxDim)
        val z = FloatArray(maxDim + 1)

        // Pass 1: columns
        for (x in 0 until w) {
            for (y in 0 until h) f[y] = grid[y * w + x]
            edt1d(f, d, h, v, z)
            for (y in 0 until h) grid[y * w + x] = d[y]
        }
        // Pass 2: rows
        for (y in 0 until h) {
            val row = y * w
            for (x in 0 until w) f[x] = grid[row + x]
            edt1d(f, d, w, v, z)
            for (x in 0 until w) grid[row + x] = d[x]
        }
        return grid
    }

    private fun edt1d(f: FloatArray, d: FloatArray, n: Int, v: IntArray, z: FloatArray) {
        var k = -1
        for (q in 0 until n) {
            val fq = f[q]
            if (fq >= INF * 0.5f) continue
            if (k < 0) {
                k = 0
                v[0] = q
                z[0] = -INF
                z[1] = INF
                continue
            }
            var s = ((fq + q * q) - (f[v[k]] + v[k] * v[k])) / (2f * (q - v[k]))
            while (k > 0 && s <= z[k]) {
                k--
                s = ((fq + q * q) - (f[v[k]] + v[k] * v[k])) / (2f * (q - v[k]))
            }
            k++
            v[k] = q
            z[k] = s
            z[k + 1] = INF
        }
        if (k < 0) {
            for (q in 0 until n) d[q] = INF
            return
        }
        var idx = 0
        for (q in 0 until n) {
            while (z[idx + 1] < q) idx++
            val dx = (q - v[idx]).toFloat()
            d[q] = dx * dx + f[v[idx]]
        }
    }

    private fun sampleChannel(px: IntArray, w: Int, h: Int, x: Float, y: Float, shift: Int): Float {
        val u = (x - 0.5f).coerceIn(0f, w - 1f)
        val v = (y - 0.5f).coerceIn(0f, h - 1f)
        val ix = floor(u).toInt()
        val iy = floor(v).toInt()
        val fx = u - ix
        val fy = v - iy
        val jx = min(ix + 1, w - 1)
        val jy = min(iy + 1, h - 1)
        val a = (px[iy * w + ix] shr shift and 0xFF).toFloat()
        val b = (px[iy * w + jx] shr shift and 0xFF).toFloat()
        val c = (px[jy * w + ix] shr shift and 0xFF).toFloat()
        val d = (px[jy * w + jx] shr shift and 0xFF).toFloat()
        return (a + (b - a) * fx) * (1f - fy) + (c + (d - c) * fx) * fy
    }

    private fun clamp8(v: Float) = (v + 0.5f).toInt().coerceIn(0, 255)

    /**
     * Pre-bakes a two-layer optical shadow bitmap (wide ambient + tight contact) in cool obsidian
     * `#04070E` for [path] (in canvas px). Returns null for empty paths. Uses plain ARGB_8888 so
     * it renders identically across hardware and software canvases.
     */
    fun buildPathShadow(
        path: AndroidPath,
        density: Float,
        ambientRadiusDp: Float,
        ambientOffsetYDp: Float,
        ambientAlpha: Float,
        contactRadiusDp: Float,
        contactOffsetYDp: Float,
        contactAlpha: Float,
        expandDp: Float = 1.0f,
        rasterScale: Float = 1.0f,
        cacheKey: String? = null,
    ): GlassShadowLayer? {
        if (cacheKey != null) getCachedShadow(cacheKey)?.let { return it }
        val rawBounds = RectF()
        path.computeBounds(rawBounds, true)
        if (rawBounds.isEmpty) return null

        val safeDensity = density.coerceAtLeast(0.1f)
        val s = (rasterScale / safeDensity).coerceAtMost(1f)
        val dpToS = safeDensity * s
        val padS = ceil(
            ambientRadiusDp * 3.1f * dpToS +
                abs(ambientOffsetYDp) * dpToS +
                expandDp * dpToS +
                2f,
        ).toInt().coerceAtLeast(4)

        val w = (ceil(rawBounds.width() * s).toInt() + padS * 2).coerceAtLeast(2)
        val h = (ceil(rawBounds.height() * s).toInt() + padS * 2).coerceAtLeast(2)

        val transformed = AndroidPath(path)
        val m = Matrix().apply {
            setTranslate(-rawBounds.left, -rawBounds.top)
            postScale(s, s)
            postTranslate(padS.toFloat(), padS.toFloat())
        }
        transformed.transform(m)

        val n = w * h
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ALPHA_8)
        val canvas = Canvas(bmp)
        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = AndroidColor.WHITE
            style = Paint.Style.FILL
        }
        canvas.drawPath(transformed, fillPaint)

        if (expandDp > 0f) {
            val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = AndroidColor.WHITE
                style = Paint.Style.STROKE
                strokeWidth = expandDp * 2f * dpToS
                strokeJoin = Paint.Join.ROUND
                strokeCap = Paint.Cap.ROUND
            }
            canvas.drawPath(transformed, strokePaint)
        }

        val bytes = ByteArray(n)
        bmp.copyPixelsToBuffer(ByteBuffer.wrap(bytes))
        bmp.recycle()
        val mask = IntArray(n) { bytes[it].toInt() and 0xFF }

        val ambRadius = (ambientRadiusDp * dpToS).roundToInt().coerceAtLeast(1)
        val conRadius = (contactRadiusDp * dpToS).roundToInt().coerceAtLeast(1)
        val amb = boxBlurAlpha(mask, w, h, radius = ambRadius, passes = 3)
        val con = boxBlurAlpha(mask, w, h, radius = conRadius, passes = 3)

        val ambDy = (ambientOffsetYDp * dpToS).roundToInt()
        val conDy = (contactOffsetYDp * dpToS).roundToInt()

        val out = IntArray(n)
        val inv255 = 1f / 255f
        for (y in 0 until h) {
            val row = y * w
            val ayRow = (y - ambDy).coerceIn(0, h - 1) * w
            val cyRow = (y - conDy).coerceIn(0, h - 1) * w
            for (x in 0 until w) {
                val a1 = amb[ayRow + x] * inv255 * ambientAlpha
                val a2 = con[cyRow + x] * inv255 * contactAlpha
                val a = (a1 + a2 - a1 * a2).coerceIn(0f, 1f)
                val alphaByte = (a * 255f + 0.5f).toInt().coerceIn(0, 255)
                if (alphaByte > 0) {
                    out[row + x] = (alphaByte shl 24) or 0x04070E
                }
            }
        }

        val shadowBmp = Bitmap.createBitmap(out, w, h, Bitmap.Config.ARGB_8888)
        val layer = GlassShadowLayer(
            image = shadowBmp.asImageBitmap(),
            dstOffset = IntOffset((rawBounds.left - padS / s).roundToInt(), (rawBounds.top - padS / s).roundToInt()),
            dstSize = IntSize((w / s).roundToInt(), (h / s).roundToInt()),
        )
        return if (cacheKey != null) putCachedShadow(cacheKey, layer) else layer
    }

    /** Preset two-layer shadow for big screen-saver and home Liquid Glass numerals / dials. */
    fun buildBigClockShadow(
        path: AndroidPath,
        density: Float,
        strong: Boolean = true,
        rasterScale: Float = 0.5f,
        cacheKey: String? = null,
    ): GlassShadowLayer? =
        buildPathShadow(
            path = path,
            density = density,
            ambientRadiusDp = 11f,
            ambientOffsetYDp = 6f,
            ambientAlpha = if (strong) 0.68f else 0.50f,
            contactRadiusDp = 3f,
            contactOffsetYDp = 2f,
            contactAlpha = if (strong) 0.62f else 0.44f,
            expandDp = 1.2f,
            rasterScale = rasterScale,
            cacheKey = cacheKey,
        )

    /** Preset two-layer shadow for small corner Liquid Glass clocks and dials. */
    fun buildSmallClockShadow(
        path: AndroidPath,
        density: Float,
        rasterScale: Float = 1f,
        cacheKey: String? = null,
    ): GlassShadowLayer? =
        buildPathShadow(
            path = path,
            density = density,
            ambientRadiusDp = 5f,
            ambientOffsetYDp = 2.4f,
            ambientAlpha = 0.58f,
            contactRadiusDp = 1.6f,
            contactOffsetYDp = 0.9f,
            contactAlpha = 0.54f,
            expandDp = 0.7f,
            rasterScale = rasterScale,
            cacheKey = cacheKey,
        )

    /** Centered shadow preset for watch hands; caller applies world-space Y translation before rotate. */
    fun buildHandShadow(path: AndroidPath, density: Float, isSmall: Boolean): GlassShadowLayer? =
        if (isSmall) {
            buildPathShadow(
                path = path,
                density = density,
                ambientRadiusDp = 3.5f,
                ambientOffsetYDp = 0f,
                ambientAlpha = 0.54f,
                contactRadiusDp = 1.2f,
                contactOffsetYDp = 0f,
                contactAlpha = 0.52f,
                expandDp = 0.5f,
            )
        } else {
            buildPathShadow(
                path = path,
                density = density,
                ambientRadiusDp = 7.5f,
                ambientOffsetYDp = 0f,
                ambientAlpha = 0.58f,
                contactRadiusDp = 2.2f,
                contactOffsetYDp = 0f,
                contactAlpha = 0.56f,
                expandDp = 0.9f,
            )
        }

    private fun boxBlurAlpha(src: IntArray, w: Int, h: Int, radius: Int, passes: Int = 3): IntArray {
        val a = src.copyOf()
        val b = IntArray(w * h)
        repeat(passes) {
            blurAlphaPass(a, b, w, h, radius, horizontal = true)
            blurAlphaPass(b, a, w, h, radius, horizontal = false)
        }
        return a
    }

    private fun blurAlphaPass(src: IntArray, dst: IntArray, w: Int, h: Int, r: Int, horizontal: Boolean) {
        val lines = if (horizontal) h else w
        val len = if (horizontal) w else h
        val step = if (horizontal) 1 else w
        val div = 2 * r + 1
        for (line in 0 until lines) {
            val start = if (horizontal) line * w else line
            var sum = 0
            for (i in -r..r) {
                sum += src[start + i.coerceIn(0, len - 1) * step]
            }
            for (i in 0 until len) {
                dst[start + i * step] = sum / div
                sum += src[start + min(i + r + 1, len - 1) * step] - src[start + max(i - r, 0) * step]
            }
        }
    }
}

/** Draws a pre-baked optical drop shadow strictly outside [clipPath] so glass interiors stay crystal-clear. */
internal fun DrawScope.drawGlassShadow(clipPath: Path, shadow: GlassShadowLayer?) {
    if (shadow == null) return
    clipPath(clipPath, ClipOp.Difference) {
        drawImage(
            image = shadow.image,
            srcOffset = IntOffset.Zero,
            srcSize = IntSize(shadow.image.width, shadow.image.height),
            dstOffset = shadow.dstOffset,
            dstSize = shadow.dstSize,
            filterQuality = FilterQuality.Medium,
        )
    }
}

/**
 * Crystal-clear colorless Liquid Glass renderer:
 * - Outer-only drop shadow ([ClipOp.Difference]) so shadows never darken or muddy the glass interior.
 * - Over static photo savers ([refracted] != null): real CPU-refracted backdrop inside the crisp
 *   native vector clip, curved specular glass dome sheen, and luminous inner bevel glow.
 * - Over live video/GL savers ([refracted] == null): airy curved specular dome (zero muddy dark
 *   or flat gray interior), thick luminous 3D inner caustic bevel, subtle chromatic prism edge,
 *   outer contrast hairline for bright skies/snow, gleaming Fresnel rim, and top-left catchlight.
 */
internal fun DrawScope.drawColorlessLiquidGlass(
    path: Path,
    bounds: Rect,
    refracted: ImageBitmap?,
    shadow: GlassShadowLayer? = null,
    rimWidth: Float,
    dispersionWidth: Float,
    dryGlossAlpha: Float = 0.24f,
) {
    // 1) Outer-only floating drop shadow separating glass from bright or dark scenes without graying interior.
    drawGlassShadow(path, shadow)

    // 2) Crystal interior: real refracted pixels or clear curved specular glass dome.
    clipPath(path) {
        if (refracted != null) {
            drawImage(
                image = refracted,
                srcOffset = IntOffset.Zero,
                srcSize = IntSize(refracted.width, refracted.height),
                dstOffset = IntOffset.Zero,
                dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()),
                filterQuality = FilterQuality.Medium,
            )
            drawPath(
                path,
                Brush.verticalGradient(
                    0.00f to Color.White.copy(alpha = 0.34f),
                    0.32f to Color.White.copy(alpha = 0.08f),
                    0.72f to Color.Transparent,
                    1.00f to Color.White.copy(alpha = 0.22f),
                    startY = bounds.top,
                    endY = bounds.bottom,
                ),
            )
            drawPath(
                path,
                Brush.linearGradient(
                    0.00f to Color.White.copy(alpha = 0.44f),
                    0.42f to Color.White.copy(alpha = 0.08f),
                    0.72f to Color.White.copy(alpha = 0.08f),
                    1.00f to Color.White.copy(alpha = 0.30f),
                    start = bounds.topLeft,
                    end = bounds.bottomRight,
                ),
                style = Stroke(dispersionWidth * 3.0f, join = StrokeJoin.Round),
            )
        } else {
            val h = bounds.height.coerceAtLeast(1f)
            drawPath(
                path,
                Brush.verticalGradient(
                    0.00f to Color.White.copy(alpha = dryGlossAlpha),
                    0.24f to Color.White.copy(alpha = dryGlossAlpha * 0.36f),
                    0.52f to Color.Transparent,
                    0.84f to Color.White.copy(alpha = dryGlossAlpha * 0.16f),
                    1.00f to Color.White.copy(alpha = dryGlossAlpha * 0.44f),
                    startY = bounds.top,
                    endY = bounds.top + h,
                ),
            )
            // Sleek inner caustic bevel (never chokes narrow serif counters like Typograph 6 & 9).
            drawPath(
                path,
                Brush.linearGradient(
                    0.00f to Color.White.copy(alpha = 0.38f),
                    0.38f to Color.White.copy(alpha = 0.08f),
                    0.68f to Color.White.copy(alpha = 0.10f),
                    1.00f to Color.White.copy(alpha = 0.28f),
                    start = bounds.topLeft,
                    end = bounds.bottomRight,
                ),
                style = Stroke(dispersionWidth * 2.0f, join = StrokeJoin.Round),
            )
            // Subtle chromatic prism edge.
            drawPath(
                path,
                Brush.linearGradient(
                    0.00f to Color(0xFFB4F0FF).copy(alpha = 0.34f),
                    0.36f to Color.Transparent,
                    0.66f to Color.Transparent,
                    1.00f to Color(0xFFFFEBC8).copy(alpha = 0.28f),
                    start = bounds.topLeft,
                    end = bounds.bottomRight,
                ),
                style = Stroke(dispersionWidth * 1.35f, join = StrokeJoin.Round),
            )
        }
    }

    // 3) Outer legibility contrast hairline keeping bright rims crisp over snow/clouds without graying interior.
    clipPath(path, ClipOp.Difference) {
        drawPath(
            path,
            Color(0xFF060A12).copy(alpha = 0.26f),
            style = Stroke(rimWidth * 1.8f, join = StrokeJoin.Round),
        )
    }

    // 4) Gleaming bright full-contour Fresnel specular rim.
    drawPath(
        path,
        Brush.linearGradient(
            0.00f to Color.White.copy(alpha = 1.00f),
            0.30f to Color.White.copy(alpha = 0.58f),
            0.62f to Color.White.copy(alpha = 0.52f),
            1.00f to Color.White.copy(alpha = 0.90f),
            start = bounds.topLeft,
            end = bounds.bottomRight,
        ),
        style = Stroke(rimWidth * 1.15f, join = StrokeJoin.Round),
    )

    // 5) Crisp top-left specular catchlight glint.
    drawPath(
        path,
        Brush.linearGradient(
            0.00f to Color.White.copy(alpha = 0.96f),
            0.34f to Color.Transparent,
            0.78f to Color.Transparent,
            1.00f to Color.White.copy(alpha = 0.55f),
            start = bounds.topLeft,
            end = bounds.bottomRight,
        ),
        style = Stroke(rimWidth * 0.65f, join = StrokeJoin.Round),
    )
}

/** Crisp opaque white classic material with subtle silk sheen and soft drop shadow. */
internal fun DrawScope.drawClassicSolidPath(
    path: Path,
    bounds: Rect,
    shadow: GlassShadowLayer? = null,
    alpha: Float = 0.95f,
) {
    drawGlassShadow(path, shadow)
    drawPath(path, Color.White.copy(alpha = alpha))
    drawPath(
        path,
        Brush.verticalGradient(
            0.00f to Color.White.copy(alpha = 0.14f),
            0.48f to Color.Transparent,
            1.00f to Color(0xFFD6DCE8).copy(alpha = 0.10f),
            startY = bounds.top,
            endY = bounds.bottom,
        ),
    )
}

/**
 * Slender cylindrical Liquid Glass renderer for Apple SF Rail numerals so each thin rail reads as
 * a single gleaming translucent glass rod rather than a hollow double-outline wireframe.
 */
internal fun DrawScope.drawRailsLiquidGlass(
    path: Path,
    bounds: Rect,
    refracted: ImageBitmap?,
    shadow: GlassShadowLayer? = null,
    rimWidth: Float,
    dryGlossAlpha: Float = 0.68f,
) {
    // 1) Outer-only two-layer optical shadow separating crystal rods from bright skies without darkening wallpaper.
    drawGlassShadow(path, shadow)

    // 2) Whisper-thin shadow-side refractive edge (bottom-right only — zero murky wireframe box).
    clipPath(path, ClipOp.Difference) {
        drawPath(
            path,
            Brush.linearGradient(
                0.00f to Color.Transparent,
                0.42f to Color(0xFF060A12).copy(alpha = 0.14f),
                1.00f to Color(0xFF060A12).copy(alpha = 0.34f),
                start = bounds.topLeft,
                end = bounds.bottomRight,
            ),
            style = Stroke(rimWidth * 2.0f, join = StrokeJoin.Round),
        )
    }

    // 3) Bright luminous cylindrical crystal-glass rod body (NO flat dark hollow channel!).
    clipPath(path) {
        if (refracted != null) {
            drawImage(
                image = refracted,
                srcOffset = IntOffset.Zero,
                srcSize = IntSize(refracted.width, refracted.height),
                dstOffset = IntOffset.Zero,
                dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()),
                filterQuality = FilterQuality.Medium,
            )
            drawPath(
                path,
                Brush.verticalGradient(
                    0.00f to Color.White.copy(alpha = 0.58f),
                    0.42f to Color.White.copy(alpha = 0.28f),
                    0.78f to Color.White.copy(alpha = 0.34f),
                    1.00f to Color.White.copy(alpha = 0.52f),
                    startY = bounds.top,
                    endY = bounds.bottom,
                ),
            )
        } else {
            drawPath(
                path,
                Brush.verticalGradient(
                    0.00f to Color.White.copy(alpha = dryGlossAlpha),
                    0.34f to Color.White.copy(alpha = dryGlossAlpha * 0.48f),
                    0.72f to Color.White.copy(alpha = dryGlossAlpha * 0.42f),
                    1.00f to Color.White.copy(alpha = dryGlossAlpha * 0.72f),
                    startY = bounds.top,
                    endY = bounds.bottom,
                ),
            )
        }
        // Subtle single-side specular glass ridge on light-facing (top-left) side instead of double hairlines.
        drawPath(
            path,
            Brush.linearGradient(
                0.00f to Color.White.copy(alpha = 0.96f),
                0.48f to Color.White.copy(alpha = 0.28f),
                1.00f to Color.White.copy(alpha = 0.46f),
                start = bounds.topLeft,
                end = bounds.bottomRight,
            ),
            style = Stroke(rimWidth * 1.1f, join = StrokeJoin.Round),
        )
    }
}

/**
 * 0-fps cached Liquid Glass text rendered from merged glyph outlines ([textOutline]) via
 * [drawColorlessLiquidGlass] inside an unclipped padded offscreen layer so shadows and rims
 * never clip while layout measures exact visual text bounds.
 */
@Composable
internal fun LiquidGlassText(
    text: String,
    fontFamily: FontFamily,
    fontWeight: FontWeight,
    fontSize: TextUnit,
    letterSpacing: Float = 0f,
    fontFeatureSettings: String? = null,
    pad: Dp,
    rimWidth: Dp,
    dispersionWidth: Dp,
    shadowBlur: Dp,
    dryGlossAlpha: Float = 0.26f,
    modifier: Modifier = Modifier,
) {
    val resolver = LocalFontFamilyResolver.current
    val density = LocalDensity.current
    val typeface = remember(fontFamily, fontWeight) {
        resolver.resolve(fontFamily, fontWeight).value as? Typeface
    }
    val metrics = remember(text, typeface, fontSize, letterSpacing, fontFeatureSettings, density) {
        with(density) {
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                this.typeface = typeface
                textSize = fontSize.toPx()
                this.letterSpacing = letterSpacing
                if (fontFeatureSettings != null) this.fontFeatureSettings = fontFeatureSettings
            }
            val fm = paint.fontMetrics
            val wPx = paint.measureText(text).coerceAtLeast(1f)
            val hPx = (fm.descent - fm.ascent).coerceAtLeast(1f)
            Triple(wPx.toDp(), hPx.toDp(), fm.ascent)
        }
    }
    val (wDp, hDp, ascentPx) = metrics

    Box(modifier.size(wDp, hDp), contentAlignment = Alignment.Center) {
        Spacer(
            Modifier
                .requiredSize(wDp + pad * 2, hDp + pad * 2)
                .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                .drawWithCache {
                    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        this.typeface = typeface
                        textSize = fontSize.toPx()
                        this.letterSpacing = letterSpacing
                        if (fontFeatureSettings != null) this.fontFeatureSettings = fontFeatureSettings
                    }
                    val (path, advance) = textOutline(paint, text)
                    val padPx = pad.toPx()
                    val wPx = wDp.toPx()
                    val hPx = hDp.toPx()
                    path.translate(Offset(padPx + (wPx - advance) * 0.5f, padPx - ascentPx))
                    val rawBounds = path.getBounds()
                    val bounds = if (rawBounds.isEmpty) Rect(padPx, padPx, padPx + wPx, padPx + hPx) else rawBounds
                    val shadow = ClockGlass.buildPathShadow(
                        path = path.asAndroidPath(),
                        density = density.density,
                        ambientRadiusDp = (shadowBlur.value * 0.72f).coerceAtLeast(3.5f),
                        ambientOffsetYDp = shadowBlur.value * 0.34f,
                        ambientAlpha = 0.58f,
                        contactRadiusDp = (shadowBlur.value * 0.24f).coerceAtLeast(1.3f),
                        contactOffsetYDp = shadowBlur.value * 0.13f,
                        contactAlpha = 0.54f,
                        expandDp = 0.7f,
                    )
                    val rim = rimWidth.toPx()
                    val disp = dispersionWidth.toPx()
                    onDrawBehind {
                        if (!rawBounds.isEmpty) {
                            drawColorlessLiquidGlass(
                                path = path,
                                bounds = bounds,
                                refracted = null,
                                shadow = shadow,
                                rimWidth = rim,
                                dispersionWidth = disp,
                                dryGlossAlpha = dryGlossAlpha,
                            )
                        }
                    }
                },
        )
    }
}

/** Matching compact Liquid Glass date label shown beneath all small screen saver clocks. */
@Composable
internal fun LiquidGlassDate(text: String, modifier: Modifier = Modifier) {
    LiquidGlassText(
        text = text,
        fontFamily = DisplayFont,
        fontWeight = FontWeight.SemiBold,
        fontSize = 18.sp,
        letterSpacing = 0.015f,
        pad = 16.dp,
        rimWidth = 0.54.dp,
        dispersionWidth = 0.65.dp,
        shadowBlur = 5.5.dp,
        dryGlossAlpha = 0.34f,
        modifier = modifier,
    )
}
