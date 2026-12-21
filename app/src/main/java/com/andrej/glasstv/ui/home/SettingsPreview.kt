package com.andrej.glasstv.ui.home

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.os.Build
import android.text.format.DateFormat
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.andrej.glasstv.GlassApp
import com.andrej.glasstv.data.AppEntry
import com.andrej.glasstv.screensaver.ClockLayout
import com.andrej.glasstv.screensaver.DYNAMIC_ALL
import com.andrej.glasstv.screensaver.DayPart
import com.andrej.glasstv.screensaver.FlowPalette
import com.andrej.glasstv.screensaver.LocalSaverBackdrop
import com.andrej.glasstv.screensaver.LocalSaverClockFace
import com.andrej.glasstv.screensaver.LocalSaverClockMaterial
import com.andrej.glasstv.screensaver.LocalStaticClockPreview
import com.andrej.glasstv.screensaver.NikePalette
import com.andrej.glasstv.screensaver.PrismFinish
import com.andrej.glasstv.screensaver.ReflectionsFinish
import com.andrej.glasstv.screensaver.SaverBackdrop
import com.andrej.glasstv.screensaver.SaverClock
import com.andrej.glasstv.screensaver.SaverClockFace
import com.andrej.glasstv.screensaver.SaverClockMaterial
import com.andrej.glasstv.screensaver.SaverColors
import com.andrej.glasstv.screensaver.SmallClock
import com.andrej.glasstv.screensaver.TvClock
import com.andrej.glasstv.screensaver.TypographPalette
import com.andrej.glasstv.screensaver.WAVE_PALETTES
import com.andrej.glasstv.screensaver.WavePalette
import com.andrej.glasstv.screensaver.drawTypographBaton
import com.andrej.glasstv.screensaver.flowDigitPieces
import com.andrej.glasstv.screensaver.nikeTimePieces
import com.andrej.glasstv.screensaver.splitTimeDigits
import com.andrej.glasstv.screensaver.sunAt
import com.andrej.glasstv.screensaver.typographDialNumerals
import com.andrej.glasstv.ui.AppFonts
import com.andrej.glasstv.ui.DisplayFont
import com.andrej.glasstv.ui.Glyph
import com.andrej.glasstv.ui.GlyphIcon
import com.andrej.glasstv.ui.LocalReducedMotion
import com.andrej.glasstv.ui.LocalScreenPx
import com.andrej.glasstv.ui.LocalStrings
import com.andrej.glasstv.ui.Motion
import com.andrej.glasstv.ui.TextFont
import com.andrej.glasstv.ui.damageBounds
import com.andrej.glasstv.ui.formatDate
import com.andrej.glasstv.ui.formatTime
import com.andrej.glasstv.ui.glass.Backdrop
import com.andrej.glasstv.ui.glass.LocalBackdrop
import com.andrej.glasstv.ui.glass.WallpaperStore
import com.andrej.glasstv.ui.glass.backdropOf
import com.andrej.glasstv.ui.glass.boxBlur
import com.andrej.glasstv.ui.rememberMinute
import java.io.File
import java.util.Calendar
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal const val PREVIEW_W = 504f
internal const val PREVIEW_H = 283.5f

private val ActiveGreen = Color(0xFF30D158)
private val StageShape = RoundedCornerShape(24.dp)
private val StageShadow = Color.Black.copy(alpha = 0.52f)

private class PreviewPhoto(
    val image: ImageBitmap,
    val backdrop: SaverBackdrop,
)

private const val STAGE_SHADOW_W = 128
private const val STAGE_SHADOW_H = 72
private const val STAGE_SHADOW_PAD = 16

private object PreviewCache {
    private const val MAX_ENTRIES = 12
    private const val MAX_BACKDROPS = 4
    private const val MAX_ARTWORKS = 12
    private val photos = object : LinkedHashMap<String, PreviewPhoto>(MAX_ENTRIES + 2, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, PreviewPhoto>?) = size > MAX_ENTRIES
    }
    private val backdrops = object : LinkedHashMap<String, Backdrop>(MAX_BACKDROPS + 2, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Backdrop>?) = size > MAX_BACKDROPS
    }
    private val artworks = object : LinkedHashMap<String, ImageBitmap>(MAX_ARTWORKS + 2, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ImageBitmap>?) = size > MAX_ARTWORKS
    }

    @Synchronized
    fun get(key: String): PreviewPhoto? = photos[key]

    @Synchronized
    fun put(key: String, photo: PreviewPhoto): PreviewPhoto {
        photos[key] = photo
        return photo
    }

    @Synchronized
    fun getBackdrop(key: String): Backdrop? = backdrops[key]

    @Synchronized
    fun putBackdrop(key: String, backdrop: Backdrop): Backdrop {
        backdrops[key] = backdrop
        return backdrop
    }

    @Synchronized
    fun getArt(key: String): ImageBitmap? = artworks[key]

    @Synchronized
    fun putArt(key: String, image: ImageBitmap): ImageBitmap {
        artworks[key] = image
        return image
    }
}

private fun Bitmap.toGpu(): ImageBitmap {
    val gpu = if (Build.VERSION.SDK_INT >= 28) copy(Bitmap.Config.HARDWARE, false)?.also { recycle() } else null
    return (gpu ?: this).asImageBitmap()
}

/** Single 100% opaque 384x216 HARDWARE backdrop combining blurred wallpaper, dark tint, and left radial glow. */
internal fun makeOpaqueBackdrop(bd: Backdrop?): ImageBitmap {
    val w = 384
    val h = 216
    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val canvas = android.graphics.Canvas(bmp)
    canvas.drawColor(0xFF07090F.toInt())
    if (bd != null) {
        val raw = bd.frost.asAndroidBitmap()
        val sw = if (raw.config == Bitmap.Config.HARDWARE) raw.copy(Bitmap.Config.ARGB_8888, false) else raw
        if (sw != null) {
            val imgPaint = Paint(Paint.FILTER_BITMAP_FLAG)
            canvas.drawBitmap(sw, null, RectF(0f, 0f, w.toFloat(), h.toFloat()), imgPaint)
            if (sw !== raw) sw.recycle()
        }
        canvas.drawColor(Color(0xFF07090F).copy(alpha = 0.72f).toArgb())
    }
    val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = RadialGradient(
            w * 0.30f,
            h * 0.44f,
            w * 0.46f,
            Color.White.copy(alpha = 0.09f).toArgb(),
            android.graphics.Color.TRANSPARENT,
            Shader.TileMode.CLAMP,
        )
    }
    canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), glowPaint)
    return bmp.toGpu()
}

/** Pre-baked white rounded focus pill replacing live rounded-rect tessellation on every scroll frame. */
internal fun makeFocusPill(density: Density, widthDp: Float, heightDp: Float): ImageBitmap = with(density) {
    val w = widthDp.dp.roundToPx().coerceAtLeast(2)
    val h = heightDp.dp.roundToPx().coerceAtLeast(2)
    val r = 14.dp.toPx()
    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val canvas = android.graphics.Canvas(bmp)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.White.copy(alpha = 0.96f).toArgb() }
    canvas.drawRoundRect(0f, 0f, w.toFloat(), h.toFloat(), r, r, paint)
    bmp.toGpu()
}

/** Pre-baked soft blurred shadow for the 16:9 preview frame (eliminates hardware shadow re-tessellation on scale). */
internal fun makeStageShadow(): ImageBitmap {
    val w = STAGE_SHADOW_W + STAGE_SHADOW_PAD * 2
    val h = STAGE_SHADOW_H + STAGE_SHADOW_PAD * 2
    val lum = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    android.graphics.Canvas(lum).apply {
        drawColor(android.graphics.Color.BLACK)
        drawRoundRect(
            STAGE_SHADOW_PAD.toFloat(),
            STAGE_SHADOW_PAD.toFloat(),
            (STAGE_SHADOW_PAD + STAGE_SHADOW_W).toFloat(),
            (STAGE_SHADOW_PAD + STAGE_SHADOW_H).toFloat(),
            6.5f,
            6.5f,
            Paint(Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.WHITE },
        )
    }
    val blurred = boxBlur(lum, radius = 7)
    lum.recycle()
    val px = IntArray(w * h).also { blurred.getPixels(it, 0, w, 0, 0, w, h) }
    blurred.recycle()
    for (i in px.indices) px[i] = (px[i] and 0xFF) shl 24
    return Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888).toGpu()
}

/** Pre-baked diagonal specular glass bezel hairline for the 16:9 preview frame. */
internal fun makeStageBezel(density: Density): ImageBitmap = with(density) {
    val w = PREVIEW_W.dp.roundToPx().coerceAtLeast(4)
    val h = PREVIEW_H.dp.roundToPx().coerceAtLeast(4)
    val sw = 1.3.dp.toPx()
    val half = sw * 0.5f
    val r = 24.dp.toPx()
    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val canvas = android.graphics.Canvas(bmp)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = sw
        shader = LinearGradient(
            0f,
            0f,
            w.toFloat(),
            h.toFloat(),
            intArrayOf(
                Color.White.copy(alpha = 0.58f).toArgb(),
                Color.White.copy(alpha = 0.16f).toArgb(),
                Color.White.copy(alpha = 0.07f).toArgb(),
                Color.White.copy(alpha = 0.30f).toArgb(),
            ),
            floatArrayOf(0f, 0.28f, 0.65f, 1f),
            Shader.TileMode.CLAMP,
        )
    }
    canvas.drawRoundRect(half, half, w - half, h - half, r - half, r - half, paint)
    bmp.toGpu()
}

/**
 * Left-hand 16:9 live preview stage for the split-view Settings menu.
 * Zero GLSurfaceView / SurfaceView / ExoPlayer instances — renders strictly static Canvas artwork,
 * cached 480x270 photos, and real scaled Compose clocks so focus navigation stays locked at 60 fps.
 */
@Composable
fun SettingsPreviewPane(
    info: PreviewInfo?,
    apps: List<AppEntry>,
    confirmNonce: Int = 0,
    stageShadow: ImageBitmap? = null,
    stageBezel: ImageBitmap? = null,
    modifier: Modifier = Modifier,
) {
    val strings = LocalStrings.current
    val reduced = LocalReducedMotion.current
    val current = info ?: return
    val confirmPulse = remember { Animatable(0f) }
    LaunchedEffect(confirmNonce) {
        if (confirmNonce == 0 || reduced) {
            confirmPulse.snapTo(0f)
            return@LaunchedEffect
        }
        confirmPulse.snapTo(0f)
        confirmPulse.animateTo(1f, tween(80, easing = Motion.StrongEaseOut))
        confirmPulse.animateTo(0f, tween(150, easing = Motion.StrongEaseOut))
    }

    Column(
        modifier = modifier.damageBounds(24.dp, 24.dp, 24.dp, 24.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        // Floating 16:9 TV frame — pre-baked shadow + bezel bitmaps (zero per-frame shadow or stroke shaders).
        Box(Modifier.size(PREVIEW_W.dp, PREVIEW_H.dp)) {
            if (stageShadow != null) {
                Spacer(
                    Modifier
                        .matchParentSize()
                        .drawBehind {
                            val padX = size.width * (STAGE_SHADOW_PAD.toFloat() / STAGE_SHADOW_W)
                            val padY = size.height * (STAGE_SHADOW_PAD.toFloat() / STAGE_SHADOW_H)
                            val dropY = 6.dp.toPx()
                            drawImage(
                                image = stageShadow,
                                srcOffset = IntOffset.Zero,
                                srcSize = IntSize(stageShadow.width, stageShadow.height),
                                dstOffset = IntOffset((-padX).roundToInt(), (-padY + dropY).roundToInt()),
                                dstSize = IntSize((size.width + padX * 2f).roundToInt(), (size.height + padY * 2f).roundToInt()),
                                alpha = 0.56f,
                                filterQuality = FilterQuality.Low,
                            )
                        },
                )
            }
            Box(
                Modifier
                    .matchParentSize()
                    .clip(StageShape)
                    .background(Color(0xFF07090F)),
            ) {
                val sceneKey = previewSceneKey(current.target)
                val sceneProgress = remember { Animatable(1f) }
                LaunchedEffect(sceneKey) {
                    sceneProgress.snapTo(0f)
                    sceneProgress.animateTo(1f, tween(if (reduced) 60 else 100, easing = Motion.StrongEaseOut))
                }
                Box(
                    Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            val p = sceneProgress.value
                            alpha = 0.76f + 0.24f * p
                            if (!reduced && confirmPulse.value > 0.002f) {
                                val sc = 1f + 0.015f * confirmPulse.value
                                scaleX = sc
                                scaleY = sc
                            }
                            compositingStrategy = CompositingStrategy.ModulateAlpha
                        },
                ) {
                    PreviewScene(current.target, apps)
                }
            }
            if (stageBezel != null) {
                Spacer(
                    Modifier
                        .matchParentSize()
                        .drawBehind {
                            val dst = IntSize(size.width.roundToInt(), size.height.roundToInt())
                            drawImage(
                                image = stageBezel,
                                srcOffset = IntOffset.Zero,
                                srcSize = IntSize(stageBezel.width, stageBezel.height),
                                dstOffset = IntOffset.Zero,
                                dstSize = dst,
                                filterQuality = FilterQuality.Low,
                            )
                            val pulse = confirmPulse.value
                            if (pulse > 0.002f) {
                                drawImage(
                                    image = stageBezel,
                                    srcOffset = IntOffset.Zero,
                                    srcSize = IntSize(stageBezel.width, stageBezel.height),
                                    dstOffset = IntOffset.Zero,
                                    dstSize = dst,
                                    alpha = 0.70f * pulse,
                                    filterQuality = FilterQuality.Low,
                                )
                            }
                        },
                )
            }
        }

        Spacer(Modifier.height(22.dp))

        // Title + optional "Активно" pill.
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BasicText(
                text = current.title,
                modifier = Modifier.weight(1f, fill = false),
                style = PreviewTitleStyle,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (current.isActive) {
                Spacer(Modifier.width(10.dp))
                Row(
                    Modifier
                        .background(ActiveGreen.copy(alpha = 0.18f), CircleShape)
                        .border(0.8.dp, ActiveGreen.copy(alpha = 0.45f), CircleShape)
                        .padding(horizontal = 9.dp, vertical = 3.5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.size(6.dp).background(ActiveGreen, CircleShape))
                    Spacer(Modifier.width(5.dp))
                    BasicText(strings.active, style = ActivePillStyle, maxLines = 1)
                }
            }
        }

        // Contextual 1-2 line description.
        if (!current.subtitle.isNullOrEmpty()) {
            Spacer(Modifier.height(8.dp))
            BasicText(
                text = current.subtitle,
                style = PreviewSubtitleStyle,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }

        // Colorway swatch dots for colorable savers.
        val swatchMode = current.saverModeForSwatches
        if (swatchMode != null) {
            val ids = remember(swatchMode) { SaverColors.ids(swatchMode) }
            if (ids.isNotEmpty()) {
                Spacer(Modifier.height(14.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val shown = ids.take(16)
                    for (cid in shown) {
                        val swatch = SaverColors.swatch(swatchMode, cid) ?: Color.White
                        val active = cid == current.activeColorId
                        Box(
                            Modifier
                                .size(if (active) 13.dp else 9.dp)
                                .background(swatch, CircleShape)
                                .border(
                                    width = if (active) 1.5.dp else 0.7.dp,
                                    color = if (active) Color.White else Color.White.copy(alpha = 0.35f),
                                    shape = CircleShape,
                                ),
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(18.dp))

        // Quiet remote keycap pill legend (no per-pill borders to avoid PowerVR rounded-rect stroke cost).
        val segments = remember(current.keyHint) {
            current.keyHint.split("·").map { it.trim() }.filter { it.isNotEmpty() }
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            for (seg in segments) {
                Box(
                    Modifier
                        .background(Color.White.copy(alpha = 0.11f), CircleShape)
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                ) {
                    BasicText(text = seg, style = PreviewHintStyle, maxLines = 1)
                }
            }
        }
    }
}

private fun previewSceneKey(target: PreviewTarget): String = when (target) {
    is PreviewTarget.Home -> "home:${target.homeStyle}:${target.wallpaperId}"
    is PreviewTarget.Wallpaper -> "wp:${target.wallpaperId}"
    is PreviewTarget.Saver -> "saver:${target.mode}:${target.dynamicId}"
    is PreviewTarget.Clock -> "clock:${target.saverMode}"
    is PreviewTarget.General -> "general:${target.wallpaperId}"
    PreviewTarget.AndroidSettings -> "android"
}

@Composable
private fun PreviewScene(target: PreviewTarget, apps: List<AppEntry>) {
    when (target) {
        is PreviewTarget.Home -> HomePreview(target, apps)
        is PreviewTarget.Wallpaper -> WallpaperPreview(target.wallpaperId)
        is PreviewTarget.Saver -> SaverPreview(target)
        is PreviewTarget.Clock -> ClockPreview(target)
        is PreviewTarget.General -> GeneralPreview(target)
        PreviewTarget.AndroidSettings -> AndroidSettingsPreview()
    }
}

// region Home & Wallpaper Previews

@Composable
private fun HomePreview(target: PreviewTarget.Home, apps: List<AppEntry>) {
    val context = LocalContext.current
    val strings = LocalStrings.current
    val now by rememberMinute()
    val photo by rememberWallpaperPhoto(target.wallpaperId)
    val hostBackdrop = LocalBackdrop.current
    val useHostBackdrop = target.wallpaperId == GlassApp.instance.prefs.wallpaper && hostBackdrop != null
    val backdropForClock by produceState<Backdrop?>(
        initialValue = if (useHostBackdrop) hostBackdrop else PreviewCache.getBackdrop(target.wallpaperId),
        target.wallpaperId,
        target.homeStyle,
        useHostBackdrop,
        hostBackdrop,
    ) {
        if (target.homeStyle != "clock") {
            value = null
            return@produceState
        }
        if (useHostBackdrop) {
            value = hostBackdrop
            return@produceState
        }
        PreviewCache.getBackdrop(target.wallpaperId)?.let {
            value = it
            return@produceState
        }
        value = withContext(Dispatchers.Default) {
            decodeWallpaperBitmap(context, target.wallpaperId)?.let { bmp ->
                val b = backdropOf("preview:${target.wallpaperId}", bmp)
                bmp.recycle()
                PreviewCache.putBackdrop(target.wallpaperId, b)
            }
        }
    }

    Box(Modifier.fillMaxSize()) {
        if (photo != null) {
            Image(
                bitmap = photo!!.image,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
                filterQuality = FilterQuality.Medium,
            )
        } else {
            val (c1, c2) = wallpaperGradient(target.wallpaperId)
            Box(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(c1, c2))))
        }

        // Subtle lower scrim mirroring HomeScreen dock legibility.
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0.0f to Color.Transparent,
                        0.55f to Color.Transparent,
                        1.0f to Color.Black.copy(alpha = 0.38f),
                    ),
                ),
        )

        if (target.homeStyle == "clock") {
            ScaledTvViewport {
                val activeBackdrop = backdropForClock ?: LocalBackdrop.current
                CompositionLocalProvider(LocalBackdrop provides activeBackdrop) {
                    Box(Modifier.fillMaxSize()) {
                        Box(Modifier.fillMaxWidth().padding(top = 48.dp), contentAlignment = Alignment.TopCenter) {
                            BigClock(
                                time = formatTime(context, now),
                                date = formatDate(strings, now),
                                glass = target.clockStyle == "glass",
                            )
                        }
                    }
                }
            }
        } else {
            // Subtle Top Shelf title hint for tvOS 26 style with soft feathered radial protection.
            val featured = apps.firstOrNull()
            if (featured != null) {
                Canvas(Modifier.fillMaxSize()) {
                    val center = Offset(size.width * 0.22f, size.height * 0.42f)
                    val radius = size.width * 0.44f
                    drawCircle(
                        Brush.radialGradient(
                            0.00f to Color.Black.copy(alpha = 0.44f),
                            0.55f to Color.Black.copy(alpha = 0.16f),
                            1.00f to Color.Transparent,
                            center = center,
                            radius = radius,
                        ),
                        radius = radius,
                        center = center,
                    )
                }
                Column(Modifier.align(Alignment.CenterStart).padding(start = 26.dp, bottom = 36.dp)) {
                    BasicText(
                        featured.label,
                        style = TextStyle(
                            fontFamily = DisplayFont,
                            fontWeight = FontWeight.Bold,
                            fontSize = 18.sp,
                            color = Color.White.copy(alpha = 0.96f),
                            shadow = androidx.compose.ui.graphics.Shadow(
                                color = Color.Black.copy(alpha = 0.65f),
                                offset = Offset(0f, 1.5f),
                                blurRadius = 8f,
                            ),
                        ),
                        maxLines = 1,
                    )
                    Spacer(Modifier.height(3.dp))
                    Box(
                        Modifier
                            .size(width = 48.dp, height = 3.dp)
                            .background(Color.White.copy(alpha = 0.38f), CircleShape),
                    )
                }
            }
        }

        // Miniature top-right status capsule.
        Row(
            Modifier
                .align(Alignment.TopEnd)
                .padding(top = 13.dp, end = 16.dp)
                .height(17.dp)
                .background(Color.White.copy(alpha = 0.16f), CircleShape)
                .border(0.6.dp, Color.White.copy(alpha = 0.45f), CircleShape)
                .padding(horizontal = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BasicText(
                formatTime(context, now),
                style = TextStyle(fontFamily = TextFont, fontWeight = FontWeight.SemiBold, fontSize = 7.5.sp, color = Color.White),
            )
            Spacer(Modifier.width(4.dp))
            Box(Modifier.size(4.dp).background(Color.White.copy(alpha = 0.85f), CircleShape))
        }

        // Miniature Liquid Glass dock with up to 6 real app tiles.
        Box(
            Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 18.dp)
                .fillMaxWidth(0.90f)
                .height(48.dp)
                .background(Color.White.copy(alpha = 0.14f), RoundedCornerShape(14.dp))
                .border(0.8.dp, Color.White.copy(alpha = 0.34f), RoundedCornerShape(14.dp))
                .padding(horizontal = 8.dp),
            contentAlignment = Alignment.Center,
        ) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val dockApps = apps.take(6)
                for (i in 0 until 6) {
                    val app = dockApps.getOrNull(i)
                    val focused = i == 0
                    Box(
                        Modifier
                            .weight(1f)
                            .height(if (focused) 34.dp else 30.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(Color.White.copy(alpha = if (app != null) 0.12f else 0.18f))
                            .then(
                                if (focused) Modifier.border(1.2.dp, Color.White.copy(alpha = 0.90f), RoundedCornerShape(6.dp))
                                else Modifier.border(0.4.dp, Color.White.copy(alpha = 0.22f), RoundedCornerShape(6.dp)),
                            ),
                    ) {
                        if (app != null) {
                            Image(
                                bitmap = app.art,
                                contentDescription = null,
                                modifier = Modifier.fillMaxSize(),
                                contentScale = ContentScale.Crop,
                                filterQuality = FilterQuality.Low,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun WallpaperPreview(wallpaperId: String) {
    val photo by rememberWallpaperPhoto(wallpaperId)
    Box(Modifier.fillMaxSize()) {
        if (photo != null) {
            Image(
                bitmap = photo!!.image,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
                filterQuality = FilterQuality.Medium,
            )
        } else {
            val (c1, c2) = wallpaperGradient(wallpaperId)
            Box(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(c1, c2))))
        }
        if (wallpaperId == WallpaperStore.AERIAL) {
            Box(
                Modifier
                    .align(Alignment.BottomStart)
                    .padding(14.dp)
                    .background(Color.Black.copy(alpha = 0.45f), CircleShape)
                    .border(0.6.dp, Color.White.copy(alpha = 0.25f), CircleShape)
                    .padding(horizontal = 9.dp, vertical = 3.dp),
            ) {
                BasicText("Apple TV", style = TinyBadgeStyle)
            }
        }
    }
}

// endregion

// region Screen Saver & Clock Previews

@Composable
private fun SaverPreview(target: PreviewTarget.Saver) {
    val context = LocalContext.current
    val strings = LocalStrings.current
    val now by rememberMinute()
    when (target.mode) {
        "aerial", "landscapes" -> {
            val photo by rememberAerialOrFallbackPhoto(index = 0)
            Box(Modifier.fillMaxSize().background(Color.Black)) {
                photo?.let {
                    Image(
                        bitmap = it.image,
                        contentDescription = null,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop,
                        filterQuality = FilterQuality.Medium,
                    )
                }
                ScaledSaverClock(
                    clock = target.clock,
                    face = target.face,
                    material = target.material,
                    backdrop = photo?.backdrop,
                )
                if (target.mode == "aerial") {
                    Box(
                        Modifier
                            .align(Alignment.BottomEnd)
                            .padding(12.dp)
                            .background(Color.Black.copy(alpha = 0.50f), CircleShape)
                            .border(0.6.dp, Color.White.copy(alpha = 0.30f), CircleShape)
                            .padding(horizontal = 8.dp, vertical = 2.5.dp),
                    ) {
                        BasicText(if (target.quality == "uhd") "4K" else "1080p", style = TinyBadgeStyle)
                    }
                }
            }
        }
        "portraits" -> {
            val left by rememberAerialOrFallbackPhoto(index = 0)
            val right by rememberAerialOrFallbackPhoto(index = 1)
            Box(Modifier.fillMaxSize().background(Color.Black)) {
                Row(Modifier.fillMaxSize()) {
                    Box(Modifier.weight(0.62f).fillMaxHeight()) {
                        left?.let {
                            Image(it.image, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                        }
                    }
                    Spacer(Modifier.width(7.dp).fillMaxHeight().background(Color.Black))
                    Box(Modifier.weight(0.38f).fillMaxHeight()) {
                        right?.let {
                            Image(it.image, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                        }
                    }
                }
                ScaledSaverClock(
                    clock = target.clock,
                    face = target.face,
                    material = target.material,
                    backdrop = left?.backdrop,
                )
            }
        }
        "dynamic" -> {
            val dynState by produceState<Pair<PreviewPhoto?, String?>>(null to null, target.dynamicId) {
                value = withContext(Dispatchers.IO) {
                    val store = GlassApp.instance.dynamic
                    val all = store.list.orEmpty()
                    val wp = if (target.dynamicId == DYNAMIC_ALL) all.firstOrNull() else all.firstOrNull { it.id == target.dynamicId } ?: all.firstOrNull()
                    if (wp == null) return@withContext null to null
                    val sun = sunAt(System.currentTimeMillis())
                    val frame = wp.frameFor(sun)
                    val file = store.tvFrame(wp, frame)
                    val photo = loadFilePhoto("dyn:${wp.id}:$frame", file)
                    val label = "${wp.name} · ${strings.dayParts[DayPart.of(sun).ordinal]}"
                    photo to label
                }
            }
            val photo = dynState.first
            Box(Modifier.fillMaxSize().background(Color.Black)) {
                if (photo != null) {
                    Image(photo.image, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                } else {
                    val (c1, c2) = wallpaperGradient("tahoe")
                    Box(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(c1, c2))))
                }
                ScaledSaverClock(
                    clock = target.clock,
                    face = target.face,
                    material = target.material,
                    backdrop = photo?.backdrop,
                )
                dynState.second?.let { caption ->
                    BasicText(
                        caption,
                        Modifier.align(Alignment.BottomStart).padding(start = 14.dp, bottom = 10.dp),
                        style = TinyBadgeStyle.copy(color = Color.White.copy(alpha = 0.88f)),
                    )
                }
            }
        }
        "liquid" -> {
            val wpId = GlassApp.instance.prefs.wallpaper
            val palette = WAVE_PALETTES[wpId] ?: WAVE_PALETTES.getValue("tahoe")
            val art by rememberWaveArtwork(wpId, palette)
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFF000000.toInt() or palette.top), Color(0xFF000000.toInt() or palette.bottom))))) {
                art?.let { img ->
                    Image(img, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, filterQuality = FilterQuality.Low)
                }
                ScaledSaverClock(
                    clock = target.clock,
                    face = target.face,
                    material = target.material,
                    backdrop = null,
                )
            }
        }
        "flow" -> {
            val palette = FlowPalette.of(target.color)
            val (hours, minutes) = remember(now) { splitTimeDigits(DateFormat.is24HourFormat(context), now) }
            FlowPreviewCanvas(palette, hours, minutes)
        }
        "typograph" -> {
            val palette = TypographPalette.of(target.color)
            TypographPreviewCanvas(palette)
        }
        "nike" -> {
            val palette = NikePalette.of(target.color)
            val (hours, minutes) = remember(now) { splitTimeDigits(DateFormat.is24HourFormat(context), now) }
            NikePreviewCanvas(palette, hours, minutes)
        }
        "reflections" -> {
            val finish = ReflectionsFinish.of(target.color)
            ReflectionsPreviewCanvas(finish)
        }
        "prism" -> {
            val finish = PrismFinish.of(target.color)
            val art by rememberPrismArtwork(finish)
            Box(Modifier.fillMaxSize().background(Color(0xFF000000.toInt() or finish.deep))) {
                art?.let { img ->
                    Image(img, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, filterQuality = FilterQuality.Low)
                }
                if (target.clock != "off") {
                    ScaledSaverClock(
                        clock = target.clock,
                        face = target.face,
                        material = target.material,
                        backdrop = null,
                    )
                }
            }
        }
        else -> StandByPreviewCanvas()
    }
}

@Composable
private fun ClockPreview(target: PreviewTarget.Clock) {
    val photo by rememberAerialOrFallbackPhoto(index = 0)
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        if (photo != null) {
            Image(
                bitmap = photo!!.image,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
                filterQuality = FilterQuality.Medium,
            )
        } else {
            val (c1, c2) = wallpaperGradient("tahoe")
            Box(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(c1, c2))))
        }
        ScaledSaverClock(
            clock = target.clock,
            face = target.face,
            material = target.material,
            backdrop = photo?.backdrop,
        )
    }
}

@Composable
private fun ScaledSaverClock(
    clock: String,
    face: String,
    material: String,
    backdrop: SaverBackdrop?,
) {
    val mode = SaverClock.of(clock)
    if (mode == SaverClock.Off) return
    ScaledTvViewport {
        CompositionLocalProvider(
            LocalSaverClockFace provides SaverClockFace.of(face),
            LocalSaverClockMaterial provides SaverClockMaterial.of(material),
            LocalSaverBackdrop provides backdrop,
            LocalStaticClockPreview provides true,
        ) {
            when (mode) {
                SaverClock.Big -> TvClock(ClockLayout.Center, Modifier.fillMaxSize())
                SaverClock.Small -> SmallClock(0)
                SaverClock.Off -> Unit
            }
        }
    }
}

/** Provides a 960x540 design coordinate system scaled to fit the 408x230 preview box exactly. */
@Composable
private fun ScaledTvViewport(content: @Composable () -> Unit) {
    val base = LocalDensity.current
    val scale = PREVIEW_W / 960f
    CompositionLocalProvider(
        LocalDensity provides Density(base.density * scale, 1f),
        LocalScreenPx provides Size(PREVIEW_W * base.density, PREVIEW_H * base.density),
    ) {
        Box(Modifier.fillMaxSize()) { content() }
    }
}

// endregion

// region Authentic Canvas Previews for Shader & Watch-Face Savers

@Composable
private fun FlowPreviewCanvas(palette: FlowPalette, hours: String, minutes: String) {
    val core = Color(0xFF000000.toInt() or palette.core)
    val corona = Color(0xFF000000.toInt() or palette.corona)
    val halo = Color(0xFF000000.toInt() or palette.halo)
    Spacer(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .drawWithCache {
                val w = size.width
                val h = size.height
                val cx = w * 0.5f
                val cy = h * 0.36f
                val r = h * 0.48f
                val orb = Brush.radialGradient(
                    0.00f to core,
                    0.38f to core.copy(alpha = 0.92f),
                    0.56f to corona.copy(alpha = 0.95f),
                    0.76f to halo.copy(alpha = 0.55f),
                    1.00f to Color.Transparent,
                    center = Offset(cx, cy),
                    radius = r,
                )
                val cellH = h * 0.34f
                val cellW = cellH * 0.78f
                val hg = cellH * 0.055f
                val vg = cellH * 0.068f
                val blockW = cellW * 2f + hg
                val blockH = cellH * 2f + vg
                val ox = (w - blockW) * 0.5f
                val oy = (h - blockH) * 0.5f
                val pieces = ArrayList<com.andrej.glasstv.screensaver.FlowPiece>(12)
                val topW = hours.length * cellW + (hours.length - 1).coerceAtLeast(0) * hg
                val topX = ox + (blockW - topW) * 0.5f
                hours.forEachIndexed { i, d ->
                    val x = topX + i * (cellW + hg)
                    pieces += flowDigitPieces(d, Rect(x, oy, x + cellW, oy + cellH))
                }
                val botW = minutes.length * cellW + (minutes.length - 1).coerceAtLeast(0) * hg
                val botX = ox + (blockW - botW) * 0.5f
                val botY = oy + cellH + vg
                minutes.forEachIndexed { i, d ->
                    val x = botX + i * (cellW + hg)
                    pieces += flowDigitPieces(d, Rect(x, botY, x + cellW, botY + cellH))
                }
                val fills = pieces.map { p ->
                    Brush.verticalGradient(
                        0.0f to core.copy(alpha = 0.24f),
                        0.5f to Color(0xFF0A0E10).copy(alpha = 0.72f),
                        1.0f to corona.copy(alpha = 0.22f),
                        startY = p.bounds.top,
                        endY = p.bounds.bottom,
                    )
                }
                val rims = pieces.map { p ->
                    Brush.linearGradient(
                        0.0f to Color.White.copy(alpha = 0.85f),
                        0.4f to corona.copy(alpha = 0.70f),
                        1.0f to Color.White.copy(alpha = 0.65f),
                        start = p.bounds.topLeft,
                        end = p.bounds.bottomRight,
                    )
                }
                val stroke = Stroke(1.3.dp.toPx(), join = StrokeJoin.Round)
                onDrawBehind {
                    drawCircle(orb, radius = r, center = Offset(cx, cy))
                    for (i in pieces.indices) {
                        val path = pieces[i].path
                        drawPath(path, fills[i])
                        drawPath(path, rims[i], style = stroke)
                    }
                }
            },
    )
}

@Composable
private fun TypographPreviewCanvas(palette: TypographPalette) {
    val context = LocalContext.current
    val typeface = remember(context) { AppFonts.typographTypeface(context) }
    val dial = Color(0xFF000000.toInt() or palette.dial)
    val num = Color(0xFF000000.toInt() or palette.numeral)
    val now by rememberMinute()
    val cal = remember { Calendar.getInstance() }
    Spacer(
        Modifier
            .fillMaxSize()
            .background(dial)
            .drawWithCache {
                val dialH = size.height * 0.84f
                val dialW = dialH * (388f / 454f)
                val left = (size.width - dialW) * 0.5f
                val top = (size.height - dialH) * 0.5f
                val pieces = typographDialNumerals(Rect(left, top, left + dialW, top + dialH), typeface)
                val pivot = Offset(size.width * 0.5f, size.height * 0.5f)
                val borderPx = 1.dp.toPx()
                onDrawBehind {
                    for (p in pieces) drawPath(p.path, num)
                    cal.timeInMillis = now
                    val hour = cal.get(Calendar.HOUR)
                    val min = cal.get(Calendar.MINUTE)
                    drawTypographBaton(pivot, (hour + min / 60f) * 30f, dialW * 0.41f, dialW * 0.046f, borderPx, num, Color(0xFF0A0E12))
                    drawTypographBaton(pivot, min * 6f, dialW * 0.63f, dialW * 0.038f, borderPx, num, Color(0xFF0A0E12))
                    rotate(210f, pivot) {
                        drawLine(Color(0xFFFF3B30), Offset(pivot.x, pivot.y + dialW * 0.11f), Offset(pivot.x, pivot.y - dialW * 0.68f), borderPx, StrokeCap.Round)
                    }
                    drawCircle(Color(0xFF0A0E12), dialW * 0.024f, pivot)
                    drawCircle(Color(0xFFFF3B30), dialW * 0.015f, pivot)
                }
            },
    )
}

@Composable
private fun NikePreviewCanvas(palette: NikePalette, hours: String, minutes: String) {
    val context = LocalContext.current
    val typeface = remember(context) { AppFonts.nikeTypeface(context) }
    val digitColor = Color(0xFF000000.toInt() or palette.color)
    Spacer(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .drawWithCache {
                val digitH = size.height * 0.34f
                val vGap = size.height * 0.022f
                val blockW = size.width * 0.31f
                val blockH = digitH * 2f + vGap
                val pieces = nikeTimePieces(
                    hours = hours,
                    minutes = minutes,
                    typeface = typeface,
                    digitHeightPx = digitH,
                    vGapPx = vGap,
                    blockWidthPx = blockW,
                    originX = (size.width - blockW) * 0.5f,
                    originY = (size.height - blockH) * 0.5f,
                    rightAlign = true,
                )
                onDrawBehind {
                    for (p in pieces) drawPath(p.path, digitColor)
                }
            },
    )
}

@Composable
private fun ReflectionsPreviewCanvas(finish: ReflectionsFinish) {
    val hand = Color(0xFF000000.toInt() or finish.handTint)
    val deep = Color(0xFF000000.toInt() or finish.deep)
    val art by rememberReflectionsArtwork(finish)
    val now by rememberMinute()
    val cal = remember { Calendar.getInstance() }
    Box(Modifier.fillMaxSize().background(deep)) {
        art?.let { img ->
            Image(img, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, filterQuality = FilterQuality.Low)
        }
        Canvas(Modifier.fillMaxSize()) {
            val cx = size.width * 0.5f
            val cy = size.height * 0.5f
            cal.timeInMillis = now
            val hour = cal.get(Calendar.HOUR)
            val min = cal.get(Calendar.MINUTE)
            val r = min(size.width, size.height) * 0.44f
            val pivot = Offset(cx, cy)
            rotate((hour + min / 60f) * 30f, pivot) {
                drawRoundRect(hand, Offset(cx - r * 0.03f, cy - r * 0.52f), Size(r * 0.06f, r * 0.44f), CornerRadius(r * 0.03f))
                drawLine(hand, pivot, Offset(cx, cy - r * 0.12f), r * 0.02f, StrokeCap.Round)
            }
            rotate(min * 6f, pivot) {
                drawRoundRect(hand, Offset(cx - r * 0.024f, cy - r * 0.78f), Size(r * 0.048f, r * 0.70f), CornerRadius(r * 0.024f))
                drawLine(hand, pivot, Offset(cx, cy - r * 0.12f), r * 0.018f, StrokeCap.Round)
            }
            rotate(152f, pivot) {
                drawLine(Color.White, Offset(cx, cy + r * 0.11f), Offset(cx, cy - r * 0.82f), 0.9.dp.toPx(), StrokeCap.Round)
            }
            drawCircle(Color.White, r * 0.045f, pivot)
            drawCircle(Color(0xFF0A0D12), r * 0.018f, pivot)
        }
    }
}

@Composable
private fun rememberReflectionsArtwork(finish: ReflectionsFinish) = produceState<ImageBitmap?>(
    PreviewCache.getArt("refl:${finish.id}"),
    finish.id,
) {
    val key = "refl:${finish.id}"
    PreviewCache.getArt(key)?.let { value = it; return@produceState }
    value = withContext(Dispatchers.Default) {
        val w = 480
        val h = 270
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(bmp)
        val deep = Color(0xFF000000.toInt() or finish.deep)
        val cool = Color(0xFF000000.toInt() or finish.cool)
        val warm = Color(0xFF000000.toInt() or finish.warm)
        val mint = Color(0xFF000000.toInt() or finish.mint)
        canvas.drawColor(deep.toArgb())
        val cx = w * 0.5f
        val cy = h * 0.5f
        val maxR = w * 0.65f
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
        val rays = 72
        for (i in 0 until rays) {
            val ang = (i * 2.0 * PI) / rays
            val wave = 0.5f + 0.5f * sin(ang * 2.0 - 0.8).toFloat()
            val lobe = 0.5f + 0.5f * cos(ang * 3.0 + 0.6).toFloat()
            val base = lerp(lerp(deep, cool, wave), warm, lobe * 0.7f)
            val tint = lerp(base, mint, (0.5f + 0.5f * sin(ang * 1.0 + 1.4).toFloat()) * 0.32f)
            val ex = cx + (cos(ang) * maxR).toFloat()
            val ey = cy + (sin(ang) * maxR).toFloat()
            paint.strokeWidth = 2.6f
            paint.color = tint.copy(alpha = 0.40f + 0.48f * wave).toArgb()
            canvas.drawLine(cx, cy, ex, ey, paint)
            paint.strokeWidth = 0.7f
            paint.color = Color.White.copy(alpha = 0.08f + 0.16f * lobe).toArgb()
            canvas.drawLine(cx, cy, ex, ey, paint)
        }
        val vig = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                cx,
                cy,
                maxR * 0.85f,
                intArrayOf(deep.toArgb(), android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT, Color.Black.copy(alpha = 0.55f).toArgb()),
                floatArrayOf(0f, 0.24f, 0.85f, 1f),
                Shader.TileMode.CLAMP,
            )
        }
        canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), vig)
        PreviewCache.putArt(key, bmp.toGpu())
    }
}

@Composable
private fun rememberPrismArtwork(finish: PrismFinish) = produceState<ImageBitmap?>(
    PreviewCache.getArt("prism:${finish.id}"),
    finish.id,
) {
    val key = "prism:${finish.id}"
    PreviewCache.getArt(key)?.let { value = it; return@produceState }
    value = withContext(Dispatchers.Default) {
        val w = 480
        val h = 270
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(bmp)
        val cool = Color(0xFF000000.toInt() or finish.cool)
        val core = Color(0xFF000000.toInt() or finish.core)
        val warm = Color(0xFF000000.toInt() or finish.warm)
        val ember = Color(0xFF000000.toInt() or finish.ember)
        val deep = Color(0xFF000000.toInt() or finish.deep)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        canvas.drawColor(deep.toArgb())
        paint.shader = LinearGradient(
            0f,
            h.toFloat(),
            w.toFloat(),
            0f,
            intArrayOf(deep.toArgb(), cool.copy(alpha = 0.82f).toArgb(), core.copy(alpha = 0.92f).toArgb(), warm.copy(alpha = 0.86f).toArgb(), ember.copy(alpha = 0.55f).toArgb(), deep.toArgb()),
            floatArrayOf(0f, 0.25f, 0.48f, 0.70f, 0.88f, 1f),
            Shader.TileMode.CLAMP,
        )
        canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), paint)
        val flutes = 32
        val fw = w.toFloat() / flutes
        for (i in 0 until flutes) {
            val x = i * fw
            paint.shader = LinearGradient(
                x,
                0f,
                x + fw,
                0f,
                intArrayOf(
                    Color.White.copy(alpha = 0.14f).toArgb(),
                    Color.White.copy(alpha = 0.04f).toArgb(),
                    android.graphics.Color.TRANSPARENT,
                    Color.Black.copy(alpha = 0.24f).toArgb(),
                    Color.Black.copy(alpha = 0.42f).toArgb(),
                ),
                floatArrayOf(0f, 0.18f, 0.55f, 0.88f, 1f),
                Shader.TileMode.CLAMP,
            )
            canvas.drawRect(x, 0f, x + fw, h.toFloat(), paint)
        }
        paint.shader = RadialGradient(
            w * 0.5f,
            h * 0.5f,
            w * 0.68f,
            intArrayOf(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT, Color.Black.copy(alpha = 0.65f).toArgb()),
            floatArrayOf(0f, 0.65f, 1f),
            Shader.TileMode.CLAMP,
        )
        canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), paint)
        PreviewCache.putArt(key, bmp.toGpu())
    }
}

@Composable
private fun rememberWaveArtwork(wpId: String, palette: WavePalette) = produceState<ImageBitmap?>(
    PreviewCache.getArt("wave:$wpId"),
    wpId,
) {
    val key = "wave:$wpId"
    PreviewCache.getArt(key)?.let { value = it; return@produceState }
    value = withContext(Dispatchers.Default) {
        val w = 480
        val h = 270
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(bmp)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.shader = LinearGradient(
            0f,
            0f,
            0f,
            h.toFloat(),
            Color(0xFF000000.toInt() or palette.top).toArgb(),
            Color(0xFF000000.toInt() or palette.bottom).toArgb(),
            Shader.TileMode.CLAMP,
        )
        canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), paint)
        paint.shader = RadialGradient(
            w * 0.24f,
            h * 0.22f,
            w * 0.46f,
            Color(0xFF000000.toInt() or palette.glowA).copy(alpha = palette.glow.first * 1.15f).toArgb(),
            android.graphics.Color.TRANSPARENT,
            Shader.TileMode.CLAMP,
        )
        canvas.drawCircle(w * 0.24f, h * 0.22f, w * 0.46f, paint)
        paint.shader = RadialGradient(
            w * 0.80f,
            h * 0.34f,
            w * 0.40f,
            Color(0xFF000000.toInt() or palette.glowB).copy(alpha = palette.glow.second * 1.15f).toArgb(),
            android.graphics.Color.TRANSPARENT,
            Shader.TileMode.CLAMP,
        )
        canvas.drawCircle(w * 0.80f, h * 0.34f, w * 0.40f, paint)
        val bases = listOf(0.56f, 0.66f, 0.76f, 0.87f)
        val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 1.2f
        }
        palette.layers.forEachIndexed { idx, (from, to, alpha) ->
            if (alpha <= 0f) return@forEachIndexed
            val base = h * bases[idx]
            val path = android.graphics.Path()
            val crest = android.graphics.Path()
            path.moveTo(0f, h.toFloat())
            path.lineTo(0f, base)
            val steps = 28
            for (s in 0..steps) {
                val u = s / steps.toFloat()
                val y = base + sin(u * 2.0 * PI + idx * 1.35).toFloat() * h * (0.065f - idx * 0.008f)
                path.lineTo(u * w, y)
                if (s == 0) crest.moveTo(0f, y) else crest.lineTo(u * w, y)
            }
            path.lineTo(w.toFloat(), h.toFloat())
            path.close()
            paint.shader = LinearGradient(
                0f,
                0f,
                w.toFloat(),
                0f,
                Color(0xFF000000.toInt() or from).copy(alpha = alpha).toArgb(),
                Color(0xFF000000.toInt() or to).copy(alpha = alpha).toArgb(),
                Shader.TileMode.CLAMP,
            )
            canvas.drawPath(path, paint)
            strokePaint.color = Color.White.copy(alpha = 0.24f * alpha).toArgb()
            canvas.drawPath(crest, strokePaint)
        }
        PreviewCache.putArt(key, bmp.toGpu())
    }
}

@Composable
private fun StandByPreviewCanvas() {
    val context = LocalContext.current
    val strings = LocalStrings.current
    val now by rememberMinute()
    val cal = remember { Calendar.getInstance() }
    val night = remember(now) {
        cal.timeInMillis = now
        val h = cal.get(Calendar.HOUR_OF_DAY)
        h >= 22 || h < 7
    }
    val fill = if (night) {
        Brush.verticalGradient(listOf(Color(0xFFFF5146), Color(0xFFB3261E)))
    } else {
        Brush.verticalGradient(listOf(Color.White, Color(0xFFDADCE6)))
    }
    Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            BasicText(
                formatDate(strings, now),
                style = TextStyle(
                    fontFamily = TextFont,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 14.sp,
                    color = if (night) Color(0xFFB3261E) else Color.White.copy(alpha = 0.7f),
                ),
            )
            BasicText(
                formatTime(context, now),
                Modifier.offset(y = (-6).dp),
                style = TextStyle(
                    brush = fill,
                    fontFamily = DisplayFont,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 90.sp,
                    letterSpacing = (-2).sp,
                    fontFeatureSettings = "tnum",
                ),
            )
        }
    }
}

@Composable
private fun GeneralPreview(target: PreviewTarget.General) {
    val strings = LocalStrings.current
    val (c1, c2) = wallpaperGradient(target.wallpaperId)
    Box(
        Modifier
            .fillMaxSize()
            .background(Brush.linearGradient(listOf(c1.copy(alpha = 0.65f), Color(0xFF0A0D16)))),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier
                .background(Color.White.copy(alpha = 0.10f), RoundedCornerShape(20.dp))
                .border(0.9.dp, Color.White.copy(alpha = 0.25f), RoundedCornerShape(20.dp))
                .padding(horizontal = 32.dp, vertical = 22.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(20.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .size(44.dp)
                        .background(if (target.sounds) Color(0xFF0A84FF) else Color.White.copy(alpha = 0.14f), CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    GlyphIcon(if (target.sounds) Glyph.Speaker else Glyph.SpeakerOff, Modifier.size(22.dp)) { Color.White }
                }
                Box(
                    Modifier
                        .size(44.dp)
                        .background(Color.White.copy(alpha = 0.14f), CircleShape)
                        .border(0.8.dp, Color.White.copy(alpha = 0.28f), CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    BasicText(
                        if (target.language == "en") "EN" else "MK",
                        style = TextStyle(fontFamily = DisplayFont, fontWeight = FontWeight.Bold, fontSize = 15.sp, color = Color.White),
                    )
                }
            }
            Spacer(Modifier.height(14.dp))
            BasicText(
                if (target.language == "en") "English" else "Македонски",
                style = TextStyle(fontFamily = DisplayFont, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, color = Color.White),
            )
            Spacer(Modifier.height(3.dp))
            BasicText(
                "${strings.sounds}: ${if (target.sounds) strings.on else strings.off}",
                style = TextStyle(fontFamily = TextFont, fontWeight = FontWeight.Medium, fontSize = 12.sp, color = Color.White.copy(alpha = 0.68f)),
            )
        }
    }
}

@Composable
private fun AndroidSettingsPreview() {
    Box(
        Modifier
            .fillMaxSize()
            .background(
                Brush.radialGradient(
                    0f to Color(0xFF282D38),
                    1f to Color(0xFF0A0C12),
                ),
            ),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .size(74.dp)
                .background(Color.White.copy(alpha = 0.10f), RoundedCornerShape(20.dp))
                .border(1.dp, Color.White.copy(alpha = 0.24f), RoundedCornerShape(20.dp)),
            contentAlignment = Alignment.Center,
        ) {
            GlyphIcon(Glyph.Gear, Modifier.size(38.dp)) { Color.White.copy(alpha = 0.90f) }
        }
    }
}

// endregion

// region Async Preview Bitmap Loaders (480x270 software + ImageBitmap cache)

@Composable
private fun rememberWallpaperPhoto(id: String) = produceState<PreviewPhoto?>(PreviewCache.get("wp:$id"), id) {
    PreviewCache.get("wp:$id")?.let {
        value = it
        return@produceState
    }
    val context = GlassApp.instance
    value = withContext(Dispatchers.IO) {
        if (id == WallpaperStore.AERIAL) {
            val cached = GlassApp.instance.wallpapers.stills.cachedFiles().firstOrNull()
            if (cached != null) return@withContext loadFilePhoto("wp:aerial", cached)
        }
        val bmp = decodeWallpaperBitmap(context, id) ?: return@withContext null
        val small = Bitmap.createScaledBitmap(bmp, 480, 270, true)
        if (small !== bmp) bmp.recycle()
        PreviewCache.put("wp:$id", PreviewPhoto(small.asImageBitmap(), SaverBackdrop("wp:$id", small)))
    }
}

@Composable
private fun rememberAerialOrFallbackPhoto(index: Int) = produceState<PreviewPhoto?>(PreviewCache.get("aerial:$index"), index) {
    PreviewCache.get("aerial:$index")?.let {
        value = it
        return@produceState
    }
    value = withContext(Dispatchers.IO) {
        val files = GlassApp.instance.wallpapers.stills.cachedFiles()
        val chosen = files.getOrNull(index.mod(files.size.coerceAtLeast(1)))
        if (chosen != null) {
            loadFilePhoto("aerial:$index", chosen)?.let { return@withContext it }
        }
        val fallbackId = if (index == 0) "tahoe" else "dusk"
        val bmp = decodeWallpaperBitmap(GlassApp.instance, fallbackId) ?: return@withContext null
        val small = Bitmap.createScaledBitmap(bmp, 480, 270, true)
        if (small !== bmp) bmp.recycle()
        PreviewCache.put("aerial:$index", PreviewPhoto(small.asImageBitmap(), SaverBackdrop("aerial:$index", small)))
    }
}

private fun decodeWallpaperBitmap(context: Context, id: String): Bitmap? {
    if (id == WallpaperStore.AERIAL) {
        val file = GlassApp.instance.wallpapers.stills.cachedFiles().firstOrNull()
        if (file != null) {
            return BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply {
                inSampleSize = 2
                inPreferredConfig = Bitmap.Config.ARGB_8888
            })
        }
    }
    val asset = if (id == WallpaperStore.AERIAL) "tahoe" else id
    return runCatching {
        context.assets.open("wallpapers/$asset.jpg").use { stream ->
            BitmapFactory.decodeStream(stream, null, BitmapFactory.Options().apply {
                inPreferredConfig = Bitmap.Config.ARGB_8888
            })
        }
    }.getOrNull()
}

private fun loadFilePhoto(key: String, file: File): PreviewPhoto? {
    PreviewCache.get(key)?.let { return it }
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.path, bounds)
    var sample = 1
    while (bounds.outWidth / (sample * 2) >= 480) sample *= 2
    val sw = BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply {
        inSampleSize = sample
        inPreferredConfig = Bitmap.Config.ARGB_8888
    }) ?: return null
    val small = Bitmap.createScaledBitmap(sw, 480, 270, true)
    if (small !== sw) sw.recycle()
    return PreviewCache.put(key, PreviewPhoto(small.asImageBitmap(), SaverBackdrop(key, small)))
}

// endregion

private val PreviewTitleStyle = TextStyle(
    fontFamily = DisplayFont,
    fontWeight = FontWeight.Bold,
    fontSize = 25.sp,
    letterSpacing = (-0.4).sp,
    color = Color.White,
)

private val PreviewSubtitleStyle = TextStyle(
    fontFamily = TextFont,
    fontWeight = FontWeight.Normal,
    fontSize = 13.5.sp,
    lineHeight = 19.sp,
    color = Color.White.copy(alpha = 0.70f),
)

private val PreviewHintStyle = TextStyle(
    fontFamily = TextFont,
    fontWeight = FontWeight.Medium,
    fontSize = 11.sp,
    color = Color.White.copy(alpha = 0.72f),
)

private val ActivePillStyle = TextStyle(
    fontFamily = TextFont,
    fontWeight = FontWeight.SemiBold,
    fontSize = 10.5.sp,
    color = ActiveGreen,
)

private val TinyBadgeStyle = TextStyle(
    fontFamily = TextFont,
    fontWeight = FontWeight.SemiBold,
    fontSize = 10.sp,
    color = Color.White.copy(alpha = 0.92f),
)
