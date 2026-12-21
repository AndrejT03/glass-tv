package com.andrej.glasstv.ui.home

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.os.Build
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.andrej.glasstv.GlassApp
import com.andrej.glasstv.controlcenter.controlShadeAt
import com.andrej.glasstv.quicksettings.quickShadeAt
import com.andrej.glasstv.data.AppEntry
import com.andrej.glasstv.ui.LocalReducedMotion
import com.andrej.glasstv.ui.LocalStrings
import com.andrej.glasstv.ui.Motion
import com.andrej.glasstv.ui.damageBounds
import com.andrej.glasstv.ui.formatDate
import com.andrej.glasstv.ui.formatTime
import com.andrej.glasstv.ui.glass.Backdrop
import com.andrej.glasstv.ui.glass.BackdropTransition
import com.andrej.glasstv.ui.glass.LocalBackdrop
import com.andrej.glasstv.ui.glass.LocalBackdropTransition
import com.andrej.glasstv.ui.glass.SHADE
import com.andrej.glasstv.ui.glass.WallpaperStore
import com.andrej.glasstv.ui.glass.backdropOf
import com.andrej.glasstv.ui.glass.boxBlur
import com.andrej.glasstv.ui.glass.rememberBackdropTransition
import com.andrej.glasstv.ui.rememberMinute
import com.andrej.glasstv.ui.stringsFor
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** How long the focus rests on an app before its Top Shelf dissolves in. */
private const val SHELF_DELAY_MS = 160L

/** How long the remote rests before the live aerial plays again. */
private const val REST_MS = 2_500L

@Composable
fun HomeRoot(c: HomeController) {
    val glass = GlassApp.instance
    val prefs = glass.prefs
    val tvos = prefs.homeStyle != "clock"
    // Re-checked every hour, so the Apple Aerial wallpaper moves on to the next shot each day.
    val now by rememberMinute()
    val hour = now / 3_600_000
    LaunchedEffect(prefs.wallpaper, hour) { glass.wallpapers.load(prefs.wallpaper) }
    LaunchedEffect(Unit) { glass.apps.reload() }

    // tvOS: the focused app's Top Shelf fills the screen. A short pause lets fast scrolling through
    // the dock skip the shelves it only passes over and the lens get most of its glide done first
    // (on the TV's GPU a dissolve nearly doubles the cost of a frame).
    val dock = c.apps.take(Grid.COLS)
    // Only the tvOS home shows shelves; behind the big clock they would only take memory.
    LaunchedEffect(tvos, dock.map { it.key }) {
        if (tvos) glass.topShelf.prepare(dock.sortedBy { if (it.key == c.shelfApp()?.key) 0 else 1 })
    }
    // Followed outside composition: read here, every move of the focus recomposed the home root.
    val shelf by produceState<Backdrop?>(null, tvos) {
        if (!tvos) return@produceState
        snapshotFlow { c.shelfApp() }
            .distinctUntilChangedBy { it?.key to it?.updated }
            .collectLatest { app ->
                app ?: return@collectLatest
                delay(SHELF_DELAY_MS)
                glass.topShelf.backdrop(app)?.let { value = it }
            }
    }

    // Apple Aerial behind the big clock plays the aerials themselves while the home screen is in
    // front (resumed: it gives the decoder up as soon as anything else comes up).
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var resumed by remember { mutableStateOf(lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) }
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, _ -> resumed = lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    val live = !tvos && prefs.wallpaper == WallpaperStore.AERIAL && resumed
    var liveFrame by remember { mutableStateOf<Backdrop?>(null) }
    var livePlaying by remember { mutableStateOf(false) }
    LaunchedEffect(live) {
        if (!live) liveFrame = null
    }
    val scope = rememberCoroutineScope()
    val frames = remember { intArrayOf(0) }

    val backdrop = if (tvos) shelf ?: glass.wallpapers.backdrop else liveFrame ?: glass.wallpapers.backdrop

    val transition = rememberBackdropTransition(backdrop)
    CompositionLocalProvider(
        LocalBackdrop provides backdrop,
        LocalBackdropTransition provides transition,
        LocalStrings provides stringsFor(prefs.language),
    ) {
        Box(Modifier.fillMaxSize()) {
            if (live) {
                // The video plays only while the remote rests (LiveAerial says why).
                var resting by remember { mutableStateOf(false) }
                LaunchedEffect(Unit) {
                    snapshotFlow { c.lastInput }.collectLatest {
                        resting = false
                        delay(REST_MS)
                        resting = true
                    }
                }
                val inDock by remember { derivedStateOf { c.focusedAppIndex() < Grid.COLS && c.panel == Panel.None } }
                LiveAerial(
                    uhd = prefs.aerialQuality == "uhd",
                    active = resting && inDock,
                    onPlaying = { livePlaying = it },
                    onShot = { aerial ->
                        scope.launch {
                            val stills = glass.wallpapers.stills
                            val file = stills.cached(aerial) ?: stills.fetch(aerial) ?: return@launch
                            val id = "live:${aerial.id}:${frames[0]++}"
                            withContext(Dispatchers.Default) {
                                BitmapFactory.decodeFile(file.path)?.let { backdropOf(id, it) }
                            }?.let { liveFrame = it }
                        }
                    },
                )
            }
            HomeScreen(c, bigClock = !tvos, glassClock = prefs.clockStyle == "glass", liveVideo = live && livePlaying)
        }
    }
}

@Composable
fun HomeScreen(c: HomeController, bigClock: Boolean, glassClock: Boolean, liveVideo: Boolean = false) {
    val reduced = LocalReducedMotion.current
    val apps = c.apps
    // Only the row is read here: the home screen recomposes when the focus changes rows, and a move
    // along a row recomposes just the two icons it concerns (HomeTile) and nothing else.
    val row by remember(c) { derivedStateOf { c.focusedAppIndex().let { if (it >= 0) it / Grid.COLS else -1 } } }
    // Settled within a fifth of a pixel (0.1 dp): to the default hundredth of a dp the spring ran on
    // for a quarter of a second, redrawing the whole screen for movement too small to show.
    val scroll = animateFloatAsState(Grid.scrollFor(row), Motion.Scroll, visibilityThreshold = 0.1f, label = "scroll")
    val grid = animateFloatAsState(if (row >= 1) 1f else 0f, tween(if (reduced) 160 else 300, easing = Motion.StrongEaseOut), label = "grid")
    val panelOpen = animateFloatAsState(if (c.panel != Panel.None) 1f else 0f, tween(180, easing = Motion.StrongEaseOut), label = "panelOpen")
    val settingsOpaque = remember { mutableStateOf(false) }
    val focusRequester = remember { FocusRequester() }
    val shadow = remember { makeTileShadow() }
    val zoom = remember { Animatable(1f) }
    // Keyed on Unit: clearing `returning` must not restart the effect, or it cancels the zoom-out
    // halfway and leaves the home screen stuck 7% too big.
    LaunchedEffect(reduced) {
        snapshotFlow { c.returning }.filter { it }.collectLatest {
            if (reduced) {
                c.returning = false
                zoom.snapTo(1f)
            } else {
                zoom.snapTo(RETURN_ZOOM)
                c.returning = false
                zoom.animateTo(1f, spring(dampingRatio = 0.88f, stiffness = 280f, visibilityThreshold = 0.001f))
            }
        }
    }
    // The backdrop as the dissolve has it, through derived state: reading the backdrop itself
    // recomposed the whole home screen on the first frame of every Top Shelf dissolve.
    val transition = LocalBackdropTransition.current
    val blank by remember(transition) { derivedStateOf { transition?.current == null } }
    val lightDock by remember(transition) { derivedStateOf { transition?.current?.dockLight == true } }
    val frost = rememberFrost()
    val controlFrost = rememberFrost(::controlShadeAt, clear = true)
    val quickFrost = rememberFrost(::quickShadeAt, clear = true)
    // Light glass on light art, dark on dark; eased so it changes with the dissolve.
    val dockLight = animateFloatAsState(if (lightDock) 1f else 0f, tween(400, easing = Motion.StrongEaseOut), label = "dockLight")

    Box(
        Modifier
            .fillMaxSize()
            .then(if (blank) Modifier.background(Color.Black) else Modifier)
            .graphicsLayer {
                // `returning` is set before the first frame back, so the zoom never flickers.
                val s = if (c.returning) RETURN_ZOOM else zoom.value
                scaleX = s
                scaleY = s
            }
            .onPreviewKeyEvent { c.onKey(it) }
            .focusRequester(focusRequester)
            .focusable(),
    ) {
        // The home screen itself; the inputs menu, the control center and the quick settings cover it with frost made from a copy of it.
        Box(
            Modifier
                .fillMaxSize()
                .frostSource(frost)
                .frostSource(controlFrost)
                .frostSource(quickFrost)
                .graphicsLayer {
                    alpha = if (settingsOpaque.value) 0f else 1f
                },
        ) {
            // Top Shelf changes dissolve into each other, the new one settling in with a slight zoom.
            // Once the live aerial has a picture, the still fades away and only the grid's glass is drawn over it.
            val video = animateFloatAsState(if (liveVideo) 1f else 0f, tween(if (liveVideo) 1200 else STILL_FADE_MS), label = "liveVideo")
            Wallpaper(transition, { grid.value }, { video.value })
            // Lower half darkened a little so the dock and labels stay legible. The pictures have it
            // baked in (backdropOf); only the live aerial needs it drawn, and a hidden layer costs nothing.
            Box(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        alpha = (1f - grid.value) * (1f - 0.65f * dockLight.value) * video.value
                        compositingStrategy = CompositingStrategy.ModulateAlpha
                    }
                    .drawBehind {
                        val top = size.height * 0.55f
                        drawRect(
                            Brush.verticalGradient(0f to Color.Transparent, 1f to Color.Black.copy(alpha = SHADE), startY = top, endY = size.height),
                            topLeft = Offset(0f, top),
                        )
                    },
            )

            if (bigClock) {
                ClockLayer(
                    glassClock,
                    Modifier
                        .fillMaxWidth()
                        .padding(top = 48.dp)
                        .graphicsLayer {
                            translationY = -scroll.value.dp.toPx() * 0.85f
                            alpha = 1f - grid.value
                            compositingStrategy = CompositingStrategy.ModulateAlpha
                        },
                )
            }

            StatusCapsule(
                c,
                Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 30.dp, end = 40.dp)
                    .graphicsLayer {
                        translationY = -scroll.value.dp.toPx() * 0.6f
                        alpha = (1f - grid.value) * (1f - panelOpen.value)
                        // Each of its draws fades on its own: no offscreen buffer (see fade() in Overlays).
                        compositingStrategy = CompositingStrategy.ModulateAlpha
                    },
            )

            // The dock: one slab of Liquid Glass behind the top row, rendered with its refraction for
            // each backdrop (DockGlass); it dissolves along with the Top Shelf behind it. Over the
            // grid's frosted glass it turns into a lighter glass shelf, as on the tvOS home screen.
            val density = LocalDensity.current
            // Drawn once, off the main thread, and on the GPU before the grid can be reached.
            val shelf by produceState<ShelfGlass?>(null, density) { value = withContext(Dispatchers.Default) { shelfGlass(density) } }
            val dockShadow by produceState<ImageBitmap?>(null) { value = withContext(Dispatchers.Default) { makeDockShadow() } }
            dockShadow?.let { ds ->
                Spacer(
                    Modifier
                        .offset(Grid.dock.left.dp, Grid.dock.top.dp)
                        .size(Grid.dock.width.dp, Grid.dock.height.dp)
                        .graphicsLayer {
                            translationY = -scroll.value.dp.toPx() + 7.dp.toPx()
                            alpha = (0.34f - 0.14f * grid.value).coerceIn(0f, 1f)
                            compositingStrategy = CompositingStrategy.ModulateAlpha
                        }
                        .drawWithCache {
                            val padX = size.width * (DOCK_SHADOW_PAD.toFloat() / DOCK_SHADOW_W)
                            val padY = size.height * (DOCK_SHADOW_PAD.toFloat() / DOCK_SHADOW_H)
                            val dstOffset = IntOffset((-padX).roundToInt(), (-padY).roundToInt())
                            val dstSize = IntSize((size.width + padX * 2f).roundToInt(), (size.height + padY * 2f).roundToInt())
                            onDrawBehind {
                                drawImage(
                                    ds,
                                    srcOffset = IntOffset.Zero,
                                    srcSize = IntSize(ds.width, ds.height),
                                    dstOffset = dstOffset,
                                    dstSize = dstSize,
                                    filterQuality = FilterQuality.Low,
                                )
                            }
                        },
                )
            }
            Box(
                Modifier
                    .offset(Grid.dock.left.dp, Grid.dock.top.dp)
                    .size(Grid.dock.width.dp, Grid.dock.height.dp)
                    .graphicsLayer { translationY = -scroll.value.dp.toPx() }
                    .drawBehind {
                        val g = grid.value
                        val t = transition ?: return@drawBehind
                        val current = t.current ?: return@drawBehind
                        val previous = t.previous
                        val p = if (previous != null) t.progress.value else 1f
                        if (previous != null && p < 1f) drawFit(previous.dock, 1f - g)
                        drawFit(current.dock, p * (1f - g))
                        // The grid's shelf, as one picture (shelfGlass).
                        val glass = shelf
                        if (g > 0.002f && glass != null) drawImage(glass.image, Offset(-glass.margin, -glass.margin), alpha = g)
                    },
            )

            Box(Modifier.fillMaxSize().graphicsLayer { translationY = -scroll.value.dp.toPx() }) {
                FocusLens({ c.focusedAppIndex().takeIf { it in 0 until Grid.COLS && c.movingKey == null } }, { dockLight.value })
                // Context-menu dim lives in the tile layer so the held icon can stay above it. Drawn as a
                // fading colour, not a fading layer: a full-screen offscreen buffer was the menu's costliest frame.
                val dim = animateFloatAsState(if (c.menuKey != null) 1f else 0f, tween(if (c.menuKey != null) 180 else 160, easing = Motion.StrongEaseOut), label = "menuDim")
                Box(
                    Modifier
                        .zIndex(1f)
                        .fillMaxSize()
                        .graphicsLayer {
                            val d = dim.value
                            alpha = if (d > 0.002f) 1f else 0f
                            translationY = if (d > 0.002f) scroll.value.dp.toPx() else 0f
                        }
                        .drawBehind { if (dim.value > 0.002f) drawRect(Color.Black.copy(alpha = 0.38f * dim.value)) },
                )
                apps.forEachIndexed { i, app ->
                    key(app.key) { HomeTile(c, i, app, shadow, scroll, grid) }
                }
            }
        }

        MoveHint(c.movingKey != null)
        AppMenu(c)
        SettingsMenu(c, onOpaque = { settingsOpaque.value = it })
        InputsMenu(c, frost)
        ControlCenterMenu(c, controlFrost)
        QuickSettingsFrost(c, quickFrost)
    }
    LaunchedEffect(Unit) { focusRequester.requestFocus() }
}

/**
 * One icon of the home screen, reading its own share of the focus through derived state: a move
 * recomposes the icon the focus leaves and the one it reaches, not every icon and the screen around
 * them (~5 ms of the TV's main thread on every press before).
 */
@Composable
private fun HomeTile(c: HomeController, i: Int, app: AppEntry, shadow: ImageBitmap, scroll: State<Float>, grid: State<Float>) {
    val focused by remember(c, i) { derivedStateOf { c.focusedAppIndex() == i } }
    val moving by remember(c, app.key) { derivedStateOf { c.movingKey == app.key } }
    val editing by remember(c) { derivedStateOf { c.movingKey != null } }
    val pressed by remember(c, i) {
        derivedStateOf { c.pressing && c.focusedAppIndex() == i && c.panel == Panel.None && c.menuKey == null && c.movingKey == null }
    }
    AppTile(
        app = app,
        x = Grid.x(i),
        y = Grid.y(i),
        focused = focused,
        moving = moving,
        editing = editing,
        enter = if (focused) c.enter else DirEvent.None,
        bump = if (focused) c.bump else DirEvent.None,
        shadow = shadow,
        layer = if (focused) 2f else 0f,
        // In the dock the Top Shelf already says which app it is, so no label (tvOS 26).
        showLabel = i >= Grid.COLS || editing,
        focusScale = if (i < Grid.COLS) Grid.DOCK_FOCUS_SCALE else 0.17f,
        pressed = pressed,
        labelOnLight = { grid.value },
        // With room for the lift, the shadow and the label.
        onScreen = {
            val top = Grid.y(i) - scroll.value
            top < 540f + 30f && top + Grid.TILE_H + 45f > 0f
        },
    )
}

private const val RETURN_ZOOM = 1.07f

private const val DOCK_SHADOW_W = 160
private const val DOCK_SHADOW_H = 24
private const val DOCK_SHADOW_PAD = 14

/** Pre-baked soft drop shadow for the dock, avoiding dynamic RenderNode shadow re-tessellation on scroll. */
private fun makeDockShadow(): ImageBitmap {
    val w = DOCK_SHADOW_W + DOCK_SHADOW_PAD * 2
    val h = DOCK_SHADOW_H + DOCK_SHADOW_PAD * 2
    val lum = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    android.graphics.Canvas(lum).apply {
        drawColor(android.graphics.Color.BLACK)
        val r = RectF(
            DOCK_SHADOW_PAD.toFloat(),
            DOCK_SHADOW_PAD.toFloat(),
            (DOCK_SHADOW_PAD + DOCK_SHADOW_W).toFloat(),
            (DOCK_SHADOW_PAD + DOCK_SHADOW_H).toFloat(),
        )
        drawRoundRect(r, 6f, 6f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.WHITE })
    }
    val blurred = boxBlur(lum, radius = 6)
    lum.recycle()
    val px = IntArray(w * h).also { blurred.getPixels(it, 0, w, 0, 0, w, h) }
    blurred.recycle()
    for (i in px.indices) px[i] = (px[i] and 0xFF) shl 24
    val bitmap = Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888)
    val gpu = if (Build.VERSION.SDK_INT >= 28) bitmap.copy(Bitmap.Config.HARDWARE, false)?.also { bitmap.recycle() } else null
    return (gpu ?: bitmap).asImageBitmap()
}

private class LensGlass(val dark: ImageBitmap, val light: ImageBitmap, val margin: Float)

/** Pre-baked Liquid Glass lens bitmaps (dark and light variants) with soft shadow and specular rim. */
private fun lensGlass(density: Density): LensGlass = with(density) {
    val start = Grid.lensRect(0)
    val w = start.width.dp.roundToPx()
    val h = start.height.dp.roundToPx()
    val r = Grid.LENS_RADIUS.dp.toPx()
    val margin = 14.dp.roundToPx()
    val totalW = w + margin * 2
    val totalH = h + margin * 2
    val clamp = android.graphics.Shader.TileMode.CLAMP

    // Small half-scale blurred shadow painted once under both lens variants.
    val sw = (totalW / 2).coerceAtLeast(1)
    val sh = (totalH / 2).coerceAtLeast(1)
    val lum = Bitmap.createBitmap(sw, sh, Bitmap.Config.ARGB_8888)
    android.graphics.Canvas(lum).apply {
        drawColor(android.graphics.Color.BLACK)
        drawRoundRect(
            margin / 2f,
            margin / 2f,
            (margin + w) / 2f,
            (margin + h) / 2f,
            r / 2f,
            r / 2f,
            Paint(Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.WHITE },
        )
    }
    val blurred = boxBlur(lum, radius = 5)
    lum.recycle()
    val spx = IntArray(sw * sh).also { blurred.getPixels(it, 0, sw, 0, 0, sw, sh) }
    blurred.recycle()
    for (i in spx.indices) spx[i] = (spx[i] and 0xFF) shl 24
    val shadowBmp = Bitmap.createBitmap(spx, sw, sh, Bitmap.Config.ARGB_8888)

    fun makeVariant(isLight: Boolean): ImageBitmap {
        val bitmap = Bitmap.createBitmap(totalW, totalH, Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(bitmap)
        val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            alpha = ((if (isLight) 0.18f else 0.24f) * 255f).roundToInt()
        }
        val drop = 3.dp.toPx()
        canvas.drawBitmap(shadowBmp, null, RectF(0f, drop, totalW.toFloat(), totalH + drop), shadowPaint)

        canvas.translate(margin.toFloat(), margin.toFloat())
        val width = w.toFloat()
        val height = h.toFloat()
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.FILTER_BITMAP_FLAG)

        // 1. Translucent body fill
        paint.color = (if (isLight) Color.Black.copy(alpha = 0.08f) else Color.White.copy(alpha = 0.22f)).toArgb()
        canvas.drawRoundRect(0f, 0f, width, height, r, r, paint)

        // 2. Vertical gloss/shading
        paint.color = android.graphics.Color.BLACK
        paint.shader = LinearGradient(
            0f, 0f, 0f, height,
            intArrayOf(
                Color.White.copy(alpha = if (isLight) 0.14f else 0.22f).toArgb(),
                Color.Transparent.toArgb(),
                Color.Black.copy(alpha = if (isLight) 0.06f else 0.07f).toArgb(),
            ),
            floatArrayOf(0f, 0.48f, 1f),
            clamp,
        )
        canvas.drawRoundRect(0f, 0f, width, height, r, r, paint)

        // 3. Subtle inner Fresnel edge bevel
        val bevelW = 3.5.dp.toPx()
        val bevelInset = bevelW / 2f
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = bevelW
        paint.shader = LinearGradient(
            0f, 0f, 0f, height,
            intArrayOf(
                Color.White.copy(alpha = if (isLight) 0.12f else 0.16f).toArgb(),
                Color.White.copy(alpha = if (isLight) 0.03f else 0.04f).toArgb(),
                Color.White.copy(alpha = if (isLight) 0.08f else 0.10f).toArgb(),
            ),
            floatArrayOf(0f, 0.5f, 1f),
            clamp,
        )
        canvas.drawRoundRect(bevelInset, bevelInset, width - bevelInset, height - bevelInset, r - bevelInset, r - bevelInset, paint)

        // 4. Specular rim stroke
        val rimW = 1.2.dp.toPx()
        paint.strokeWidth = rimW
        paint.shader = LinearGradient(
            0f, 0f, width, height,
            intArrayOf(
                Color.White.copy(alpha = 0.90f).toArgb(),
                Color.White.copy(alpha = 0.26f).toArgb(),
                Color.White.copy(alpha = 0.05f).toArgb(),
                Color.White.copy(alpha = 0.22f).toArgb(),
                Color.White.copy(alpha = 0.50f).toArgb(),
            ),
            floatArrayOf(0f, 0.24f, 0.55f, 0.85f, 1f),
            clamp,
        )
        canvas.drawRoundRect(0f, 0f, width, height, r, r, paint)

        val gpu = if (Build.VERSION.SDK_INT >= 28) bitmap.copy(Bitmap.Config.HARDWARE, false)?.also { bitmap.recycle() } else null
        return (gpu ?: bitmap).asImageBitmap()
    }

    val dark = makeVariant(isLight = false)
    val light = makeVariant(isLight = true)
    shadowBmp.recycle()
    LensGlass(dark, light, margin.toFloat())
}

/** The grid's shelf with [margin] pixels around it, for the half of its rim that lies outside the dock's edge. */
private class ShelfGlass(val image: ImageBitmap, val margin: Float)

/**
 * The glass shelf the dock turns into over the grid: milky glass, light on its upper half, with a
 * bright rim at the top left. Three rounded rects the size of the dock, which the TV's GPU shapes
 * pixel by pixel (a third of what a frame of the grid cost it): drawn once here, they are one
 * picture for it to copy.
 */
private fun shelfGlass(density: Density): ShelfGlass = with(density) {
    val w = Grid.dock.width.dp.roundToPx()
    val h = Grid.dock.height.dp.roundToPx()
    val r = Grid.DOCK_RADIUS.dp.toPx()
    val rimWidth = 1.2.dp.toPx()
    val margin = ceil(rimWidth / 2f).toInt() + 1
    val bitmap = Bitmap.createBitmap(w + 2 * margin, h + 2 * margin, Bitmap.Config.ARGB_8888)
    val canvas = android.graphics.Canvas(bitmap)
    canvas.translate(margin.toFloat(), margin.toFloat())
    val width = w.toFloat()
    val height = h.toFloat()
    val clamp = android.graphics.Shader.TileMode.CLAMP
    // As Compose sets up its paints.
    val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.FILTER_BITMAP_FLAG)
    paint.color = Color.White.copy(alpha = 0.3f).toArgb()
    canvas.drawRoundRect(0f, 0f, width, height, r, r, paint)
    paint.color = android.graphics.Color.BLACK
    paint.shader = LinearGradient(
        0f, 0f, 0f, height,
        intArrayOf(Color.White.copy(alpha = 0.3f).toArgb(), Color.Transparent.toArgb()), floatArrayOf(0f, 0.55f), clamp,
    )
    canvas.drawRoundRect(0f, 0f, width, height, r, r, paint)
    paint.shader = LinearGradient(
        0f, 0f, width, height,
        intArrayOf(
            Color.White.copy(alpha = 0.95f).toArgb(),
            Color.White.copy(alpha = 0.35f).toArgb(),
            Color.White.copy(alpha = 0.12f).toArgb(),
            Color.White.copy(alpha = 0.55f).toArgb(),
        ),
        floatArrayOf(0f, 0.3f, 0.7f, 1f), clamp,
    )
    paint.style = Paint.Style.STROKE
    paint.strokeWidth = rimWidth
    canvas.drawRoundRect(0f, 0f, width, height, r, r, paint)
    val gpu = if (Build.VERSION.SDK_INT >= 28) bitmap.copy(Bitmap.Config.HARDWARE, false)?.also { bitmap.recycle() } else null
    ShelfGlass((gpu ?: bitmap).asImageBitmap(), margin.toFloat())
}

@Composable
private fun ClockLayer(glass: Boolean, modifier: Modifier) {
    val context = LocalContext.current
    val strings = LocalStrings.current
    val now by rememberMinute()
    Box(modifier, contentAlignment = Alignment.TopCenter) {
        BigClock(formatTime(context, now), formatDate(strings, now), glass)
    }
}

@Composable
private fun Wallpaper(transition: BackdropTransition?, grid: () -> Float, video: () -> Float) {
    Canvas(Modifier.fillMaxSize()) {
        val t = transition ?: return@Canvas
        val current = t.current ?: return@Canvas
        val previous = t.previous
        val p = if (previous != null) t.progress.value else 1f
        val g = grid()
        val v = video()
        if (previous == null || p >= 1f) {
            drawBackdrop(current, g, 1f, v)
            return@Canvas
        }
        // Blur dissolve: the old art melts into the new one's blur, which sharpens into the new art
        // with a slight settle, so two logos are never seen on top of each other. Mostly two
        // full-screen layers, at most three: the TV's GPU is fill-rate bound.
        // Over the live aerial only the grid's glass dissolves: the video itself is the picture.
        val old = 1f - smoothstep(0f, 0.4f, p)
        val new = smoothstep(0.3f, 1f, p)
        if (g < 0.992f && v < 0.999f && old < 0.999f && new < 0.999f) drawCover(current.soft, alpha = 1f - v)
        drawBackdrop(previous, g, old, v)
        scale(1f + 0.03f * (1f - p)) { drawBackdrop(current, g, new, v) }
    }
}

private fun smoothstep(a: Float, b: Float, x: Float): Float {
    val t = ((x - a) / (b - a)).coerceIn(0f, 1f)
    return t * t * (3 - 2 * t)
}

/** Below the top row the wallpaper turns into blurred, dimmed glass. Hidden layers are skipped: the TV's GPU is fill-rate bound. */
private fun DrawScope.drawBackdrop(b: Backdrop, grid: Float, alpha: Float, video: Float) {
    if (alpha <= 0.002f) return
    if (grid < 0.992f && video < 0.999f) drawCover(b.sharp, alpha * (1f - video))
    if (grid > 0.008f) drawCover(b.blurred, alpha * grid)
}

/**
 * A Liquid Glass lens behind the focused icon in the dock, concentric with the icon and the dock. It
 * glides to the next icon on a spring, the leading edge ahead of the trailing one, so it stretches
 * like a drop of glass as it moves (the iOS 26 tab bar selection), and settles back to its shape.
 */
@Composable
private fun FocusLens(index: () -> Int?, light: () -> Float) {
    val reduced = LocalReducedMotion.current
    val density = LocalDensity.current
    // The focus is followed in an effect, not read in composition, so the lens never recomposes as it moves.
    val start = remember { Grid.lensRect(Snapshot.withoutReadObservation(index) ?: 0) }
    val left = remember { Animatable(start.left) }
    val right = remember { Animatable(start.right) }
    val present by remember { derivedStateOf { index() != null } }
    val shown = animateFloatAsState(if (present) 1f else 0f, tween(180, easing = Motion.StrongEaseOut), label = "lens")
    val lens by produceState<LensGlass?>(null, density) { value = withContext(Dispatchers.Default) { lensGlass(density) } }
    LaunchedEffect(reduced) {
        // When the focus leaves the dock mid-glide the lens finishes its glide as it fades, instead of
        // stopping there stretched between two icons.
        snapshotFlow(index).filterNotNull().collectLatest { i ->
            val target = Grid.lensRect(i)
            if (reduced) {
                left.snapTo(target.left)
                right.snapTo(target.right)
                return@collectLatest
            }
            val forward = target.left > left.value
            coroutineScope {
                // Pure GPU translationX/scaleX inside dock-scoped damageBounds: stop within 0.2 dp.
                launch { left.animateTo(target.left, spring(dampingRatio = 0.80f, stiffness = if (forward) 320f else 600f, visibilityThreshold = 0.2f)) }
                launch { right.animateTo(target.right, spring(dampingRatio = 0.80f, stiffness = if (forward) 600f else 320f, visibilityThreshold = 0.2f)) }
            }
        }
    }
    Box(
        Modifier
            .zIndex(-1f)
            .offset(Grid.dock.left.dp, Grid.dock.top.dp)
            .size(Grid.dock.width.dp, Grid.dock.height.dp)
            .damageBounds(16.dp, 16.dp, 16.dp, 24.dp),
    ) {
        val g = lens ?: return@Box
        Box(
            Modifier
                .size(start.width.dp, start.height.dp)
                .graphicsLayer {
                    translationX = (left.value - Grid.dock.left).dp.toPx()
                    translationY = (start.top - Grid.dock.top).dp.toPx()
                    scaleX = ((right.value - left.value) / start.width).coerceIn(0.6f, 1.55f)
                    transformOrigin = TransformOrigin(0f, 0.5f)
                    alpha = shown.value
                    compositingStrategy = CompositingStrategy.ModulateAlpha
                },
        ) {
            Spacer(
                Modifier
                    .matchParentSize()
                    .graphicsLayer {
                        alpha = 1f - light()
                        compositingStrategy = CompositingStrategy.ModulateAlpha
                    }
                    .drawBehind { drawImage(g.dark, Offset(-g.margin, -g.margin)) },
            )
            Spacer(
                Modifier
                    .matchParentSize()
                    .graphicsLayer {
                        alpha = light()
                        compositingStrategy = CompositingStrategy.ModulateAlpha
                    }
                    .drawBehind { drawImage(g.light, Offset(-g.margin, -g.margin)) },
            )
        }
    }
}

/** Draws a bitmap over the whole of this element. */
private fun DrawScope.drawFit(image: ImageBitmap, alpha: Float = 1f) {
    if (alpha <= 0.002f) return
    drawImage(
        image,
        srcOffset = IntOffset.Zero,
        srcSize = IntSize(image.width, image.height),
        dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()),
        alpha = alpha,
        filterQuality = FilterQuality.Low,
    )
}

private fun DrawScope.drawCover(image: ImageBitmap, alpha: Float = 1f) {
    val scale = max(size.width / image.width, size.height / image.height)
    val w = image.width * scale
    val h = image.height * scale
    drawImage(
        image,
        srcOffset = IntOffset.Zero,
        srcSize = IntSize(image.width, image.height),
        dstOffset = IntOffset(((size.width - w) / 2f).roundToInt(), ((size.height - h) / 2f).roundToInt()),
        dstSize = IntSize(w.roundToInt(), h.roundToInt()),
        alpha = alpha,
        filterQuality = FilterQuality.Low,
    )
}
