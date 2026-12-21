package com.andrej.glasstv.inputs

import android.graphics.Bitmap
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.inset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.andrej.glasstv.GlassApp
import com.andrej.glasstv.data.InputKind
import com.andrej.glasstv.ui.Glyph
import com.andrej.glasstv.ui.LocalReducedMotion
import com.andrej.glasstv.ui.LocalStrings
import com.andrej.glasstv.ui.Motion
import com.andrej.glasstv.ui.TextFont
import com.andrej.glasstv.ui.damageBounds
import com.andrej.glasstv.ui.drawGlyph
import kotlinx.coroutines.delay
import kotlin.math.ceil
import kotlin.math.roundToInt
import kotlin.math.sqrt

// The list, in design units (960x540): in the bottom-left corner, where Messages has its "+" menu.
private const val LIST_LEFT = 52f
private const val LIST_W = 340f
private const val LIST_BOTTOM = 492f
private const val ROW = 48f
private const val PLATTER_H = 44f
private const val ICON = 32f

/** The icon sits concentric with the round end of the focus platter. */
private const val ICON_X = (PLATTER_H - ICON) / 2f

/** Room after the text on the platter, which hugs the row it is on. */
private const val ROW_END = 20f
private const val HEADER_H = 30f

// The shade hugs the bottom-left corner: solid behind the list (left of SHADE_RIGHT and below
// SHADE_TOP, in design units) and fading out over SHADE_FADE beyond that, round at its corner.
private const val SHADE_RIGHT = 400f
private const val SHADE_TOP = 230f
private const val SHADE_FADE = 290f

/** How deep the shade is (0..1) at (u, v), 0..1 across and down the screen. */
internal fun shadeAt(u: Float, v: Float): Float {
    val dx = (u * 960f - SHADE_RIGHT).coerceAtLeast(0f)
    val dy = (SHADE_TOP - v * 540f).coerceAtLeast(0f)
    val t = (sqrt(dx * dx + dy * dy) / SHADE_FADE).coerceIn(0f, 1f)
    // Smootherstep: no visible edge where the fade starts or ends.
    return 1f - t * t * t * (t * (t * 6f - 15f) + 10f)
}

/** The shade as a small black image, its depth in its transparency; the GPU smooths it when stretched. */
private val ShadeImage: ImageBitmap by lazy {
    val w = 240
    val h = 135
    val px = IntArray(w * h) { i -> (shadeAt((i % w + 0.5f) / w, (i / w + 0.5f) / h) * 255f).roundToInt() shl 24 }
    Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888).asImageBitmap()
}

/** How far across the screen the shade reaches (0..1): nothing beyond it needs drawing. */
const val SHADE_REACH = (SHADE_RIGHT + SHADE_FADE) / 960f

/**
 * Draws the part of [image] (a picture of the whole screen) that the shade reaches, stretched over
 * the same part of a screen of [screenW] x [screenH] pixels: on the TV's GPU every pixel blended
 * costs, so the empty three tenths on the right are left out.
 */
fun DrawScope.drawCornerOf(image: ImageBitmap, alpha: Float, screenW: Float = size.width, screenH: Float = size.height) {
    if (alpha <= 0.002f) return
    val srcW = ceil(image.width * SHADE_REACH).toInt().coerceAtMost(image.width)
    drawImage(
        image,
        srcOffset = IntOffset.Zero,
        srcSize = IntSize(srcW, image.height),
        dstSize = IntSize((screenW * srcW / image.width).roundToInt(), screenH.roundToInt()),
        alpha = alpha,
        filterQuality = FilterQuality.Low,
    )
}

/** The shade, black at [alpha] at its deepest: for where nothing can be blurred. */
fun DrawScope.drawCornerShade(alpha: Float, screenW: Float = size.width, screenH: Float = size.height) =
    drawCornerOf(ShadeImage, alpha, screenW, screenH)

/** The list sliding up as More unfolds the rest of the inputs above it. */
private val Unfold = spring<Float>(dampingRatio = 0.88f, stiffness = 360f, visibilityThreshold = 0.15f)

/** Focus platter gliding between rows and hugging each row's width (dp scale). */
private val PlatterMove = spring<Float>(dampingRatio = 0.82f, stiffness = 620f, visibilityThreshold = 0.15f)

/** Soft rubber-band bounce when trying to move past the top or bottom row. */
private val EdgeBounce = spring<Float>(dampingRatio = 0.45f, stiffness = 520f, visibilityThreshold = 0.1f)

private val Ink = Color(0xFF111113)

/**
 * The inputs menu's list: round icons with big white labels in the bottom-left corner, over a
 * shade (on the home screen, a dark frosted blur) that fades out toward the middle of the screen.
 * The rows rise into place one after another, the one nearest the corner first, each settling
 * softly, and the header last; they sink away together when it closes. More unfolds the inputs
 * with nothing plugged in, the list sliding up to make room as they rise in. The remote's focus is
 * a white platter that glides from row to row, the row on it in dark ink.
 */
@Composable
fun BoxScope.InputsList(model: InputsMenuModel, shown: Boolean, pressing: () -> Boolean = { false }) {
    val strings = LocalStrings.current
    val reduced = LocalReducedMotion.current
    val rows = model.rows()
    val n = rows.size
    // The rows there when the list came in: any others were unfolded by More.
    var first by remember { mutableStateOf(rows.map(::keyOf).toSet()) }
    val moreTop = remember { floatArrayOf(-1f) }
    val edgeShift = remember { Animatable(0f) }
    LaunchedEffect(shown) {
        if (shown) {
            first = rows.map(::keyOf).toSet()
        } else {
            moreTop[0] = -1f
            edgeShift.snapTo(0f)
        }
    }
    LaunchedEffect(model.bumpNonce, reduced) {
        if (reduced || model.bumpNonce == 0 || model.bumpDir == 0) {
            edgeShift.snapTo(0f)
        } else {
            edgeShift.animateTo(model.bumpDir * 4.5f, tween(75, easing = Motion.StrongEaseOut))
            edgeShift.animateTo(0f, EdgeBounce)
        }
    }

    // How wide each row is (design units), for the platter to hug the one in focus.
    val widths = remember { mutableStateMapOf<String, Float>() }
    val focusedIndex = remember(model, n) { { model.index.coerceIn(0, (n - 1).coerceAtLeast(0)) } }

    Box(Modifier.size((LIST_LEFT + LIST_W + 24f).dp, 540.dp).damageBounds(0.dp, 0.dp, 0.dp, 0.dp)) {
        InputsPlatter(rows, widths, shown, focusedIndex, pressing) { edgeShift.value }

        // Bottom first: the rows nearest the corner rise first, then the ones above them.
        val unfoldedBelow = rows.indices.filter { keyOf(rows[it]) !in first }
        rows.forEachIndexed { i, row ->
            key(keyOf(row)) {
                val unfolded = keyOf(row) !in first
                val delayMs = if (reduced) {
                    0L
                } else if (unfolded) {
                    Motion.staggerMs(unfoldedBelow.size - 1 - unfoldedBelow.indexOf(i), 16, 68)
                } else {
                    Motion.staggerMs(n - 1 - i, 16, 68)
                }
                Rising(shown, delayMs, rowTop(i, n), Modifier.size(LIST_W.dp, ROW.dp)) {
                    MenuRow(row, i, focusedIndex, pressing, { edgeShift.value }) { widths[keyOf(row)] = it }
                }
            }
        }
        // More fades out where it was as the inputs it unfolds rise in.
        val more = rows.indexOf(InputRow.More)
        if (more >= 0) {
            moreTop[0] = rowTop(more, n)
        } else if (moreTop[0] >= 0f) {
            key("more-leaving") {
                Leaving(moreTop[0]) {
                    MenuRow(InputRow.More, rowIndex = -2, focusedIndex = { -1 }, pressing = { false }, edgeShift = { 0f }) {}
                }
            }
        }
        Rising(shown, if (reduced) 0L else Motion.staggerMs(n, 16, 68), rowTop(0, n) - HEADER_H, Modifier.size(LIST_W.dp, HEADER_H.dp)) {
            BasicText(strings.inputs.uppercase(strings.locale), Modifier.padding(start = ICON_X.dp), style = HeaderStyle)
        }
    }
}

@Composable
private fun InputsPlatter(
    rows: List<InputRow>,
    widths: Map<String, Float>,
    shown: Boolean,
    focusedIndex: () -> Int,
    pressing: () -> Boolean,
    edgeShift: () -> Float,
) {
    val reduced = LocalReducedMotion.current
    val n = rows.size
    val focused by remember(focusedIndex) { derivedStateOf { focusedIndex() } }
    val isPressing by remember(pressing) { derivedStateOf { pressing() } }
    // The platter comes in under the row in focus, a moment after that row starts rising.
    val platterAnim = remember { Animatable(0f) }
    LaunchedEffect(shown, reduced) {
        if (shown) {
            if (!reduced) delay(Motion.staggerMs(n - 1 - focused, 16, 68) + 20L)
            platterAnim.animateTo(1f, tween(180, easing = Motion.StrongEaseOut))
        } else {
            platterAnim.animateTo(0f, tween(110, easing = Motion.StrongEaseOut))
        }
    }
    val platter by platterAnim.asState()
    val press = animateFloatAsState(if (isPressing && shown) 1f else 0f, Motion.Press, label = "inputPress")
    // It glides to the row in focus and takes its width; while out of sight or reduced it jumps there.
    val focusY = remember { Animatable(rowTop(focused, n)) }
    val focusW = remember { Animatable(LIST_W) }
    val targetY = rowTop(focused, n)
    val targetW = rows.getOrNull(focused)?.let { widths[keyOf(it)] } ?: LIST_W
    LaunchedEffect(targetY, reduced) {
        if (reduced || platterAnim.value < 0.01f) focusY.snapTo(targetY) else focusY.animateTo(targetY, PlatterMove)
    }
    LaunchedEffect(targetW, reduced) {
        if (reduced || platterAnim.value < 0.01f) focusW.snapTo(targetW) else focusW.animateTo(targetW, PlatterMove)
    }
    Spacer(
        Modifier
            .offset(LIST_LEFT.dp, 0.dp)
            .size(LIST_W.dp, PLATTER_H.dp)
            .graphicsLayer {
                translationY = (focusY.value + (ROW - PLATTER_H) / 2f + edgeShift()).dp.toPx()
                alpha = platter
                val s = if (reduced) 1f else 0.94f + 0.06f * platter
                val p = press.value
                scaleX = s * (1f - 0.02f * p)
                scaleY = s * (1f - 0.045f * p)
                transformOrigin = TransformOrigin((ICON_X + ICON / 2f) / LIST_W, 0.5f)
                compositingStrategy = CompositingStrategy.ModulateAlpha
            }
            // No drop shadow: on the dark shade it would hardly show, and drawRoundRect avoids relayout.
            .drawBehind {
                val w = focusW.value.dp.toPx().coerceIn(size.height, size.width)
                drawRoundRect(
                    Color.White.copy(alpha = 0.96f),
                    size = Size(w, size.height),
                    cornerRadius = CornerRadius(size.height / 2f),
                )
            },
    )
}

/** Rows hang from the bottom of the list, so More unfolding the rest moves the list up. */
private fun rowTop(i: Int, n: Int) = LIST_BOTTOM - (n - i) * ROW

private fun keyOf(row: InputRow) = when (row) {
    InputRow.More -> "more"
    is InputRow.Input -> row.input.id
    is InputRow.App -> "app/" + row.app.packageName
}

/** Where row [index] of [count] has its icon, in design units: an app opened from the menu zooms out of it. */
fun inputsIconRect(index: Int, count: Int): Rect {
    val top = rowTop(index, count) + (ROW - ICON) / 2f
    return Rect(LIST_LEFT + ICON_X, top, LIST_LEFT + ICON_X + ICON, top + ICON)
}

/**
 * Something in the list at [top], rising into place [delayMs] after the list starts coming in (or
 * after it first appears, unfolded by More) and sinking away when it goes.
 */
@Composable
private fun Rising(shown: Boolean, delayMs: Long, top: Float, modifier: Modifier, content: @Composable () -> Unit) {
    val reduced = LocalReducedMotion.current
    val appear = remember { Animatable(0f) }
    val y = remember { Animatable(top) }
    LaunchedEffect(shown, reduced) {
        if (shown) {
            if (!reduced && delayMs > 0L) delay(delayMs)
            if (reduced) appear.animateTo(1f, tween(150, easing = Motion.StrongEaseOut)) else appear.animateTo(1f, Motion.Rise)
        } else {
            appear.animateTo(0f, tween(140, easing = Motion.StrongEaseOut))
        }
    }
    LaunchedEffect(top, reduced) {
        if (reduced || !shown || appear.value < 0.01f) y.snapTo(top) else y.animateTo(top, Unfold)
    }
    Box(
        modifier
            .offset(LIST_LEFT.dp, 0.dp)
            .graphicsLayer {
                val p = appear.value
                val slide = if (shown) 18f else 12f
                translationY = (y.value + (if (reduced) 0f else (1f - p) * slide)).dp.toPx()
                alpha = p.coerceIn(0f, 1f)
                val s = if (reduced) 1f else 0.94f + 0.06f * p
                scaleX = s
                scaleY = s
                transformOrigin = TransformOrigin((ICON_X + ICON / 2f) / LIST_W, 0.5f)
                compositingStrategy = CompositingStrategy.ModulateAlpha
            },
    ) { content() }
}

/** A row that has just gone from the list, fading out and sinking a little where it was. */
@Composable
private fun Leaving(top: Float, content: @Composable () -> Unit) {
    val reduced = LocalReducedMotion.current
    val fade = remember { Animatable(1f) }
    LaunchedEffect(Unit) { fade.animateTo(0f, tween(160, easing = Motion.StrongEaseOut)) }
    Box(
        Modifier
            .offset(LIST_LEFT.dp, top.dp)
            .size(LIST_W.dp, ROW.dp)
            .graphicsLayer {
                alpha = fade.value
                translationY = if (reduced) 0f else (1f - fade.value) * 8.dp.toPx()
                compositingStrategy = CompositingStrategy.ModulateAlpha
            },
    ) { content() }
}

/** A row: its icon and label centred on the row's height, its width reported for the platter. */
@Composable
private fun MenuRow(
    row: InputRow,
    rowIndex: Int,
    focusedIndex: () -> Int,
    pressing: () -> Boolean,
    edgeShift: () -> Float,
    onWidth: (Float) -> Unit,
) {
    val strings = LocalStrings.current
    val density = LocalDensity.current.density
    val focused by remember(rowIndex, focusedIndex) { derivedStateOf { focusedIndex() == rowIndex } }
    val focus = animateFloatAsState(if (focused) 1f else 0f, Motion.Focus, label = "inputRowFocus")
    val press = animateFloatAsState(if (focused && pressing()) 1f else 0f, Motion.Press, label = "inputRowPress")
    val dim = row is InputRow.Input && !row.input.connected
    val labelBase = if (dim) Color.White.copy(alpha = 0.42f) else Color.White
    val labelFocused = if (dim) Ink.copy(alpha = 0.5f) else Ink
    val labelColor = { lerp(labelBase, labelFocused, focus.value.coerceIn(0f, 1f)) }
    val portColor = { lerp(Color.White.copy(alpha = 0.5f), Ink.copy(alpha = 0.45f), focus.value.coerceIn(0f, 1f)) }
    Row(
        Modifier
            .fillMaxHeight()
            .graphicsLayer {
                if (focused) {
                    translationY = edgeShift().dp.toPx()
                    val p = press.value
                    val s = 1f - 0.02f * p
                    scaleX = s
                    scaleY = s
                }
            }
            .onSizeChanged { onWidth(it.width / density) }
            .padding(start = ICON_X.dp, end = ROW_END.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MenuIcon(row, dim) { focus.value }
        Spacer(Modifier.width(15.dp))
        when (row) {
            InputRow.More -> BasicText(strings.more, style = LabelStyle, color = labelColor)
            is InputRow.App -> BasicText(
                row.app.label,
                Modifier.weight(1f, fill = false),
                style = LabelStyle,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                color = labelColor,
            )
            // The port sits on the name's baseline, the two centred on the row together.
            is InputRow.Input -> Row(Modifier.weight(1f, fill = false)) {
                BasicText(
                    row.input.name,
                    Modifier.alignByBaseline().weight(1f, fill = false),
                    style = LabelStyle,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    color = labelColor,
                )
                row.input.port?.let {
                    BasicText(it, Modifier.alignByBaseline().padding(start = 10.dp), style = PortStyle, maxLines = 1, color = portColor)
                }
            }
        }
    }
}

/** A round glass icon: the socket's symbol in white on its colour, lit from above, with a fine rim. */
@Composable
private fun MenuIcon(row: InputRow, dim: Boolean, focus: () -> Float) {
    if (row is InputRow.App) {
        AppIcon(row.app.packageName, focus)
        return
    }
    val reduced = LocalReducedMotion.current
    val (tint, glyph) = when (row) {
        is InputRow.App -> return
        InputRow.More -> Color(0xFF636366) to Glyph.ChevronDown
        is InputRow.Input -> when (row.input.kind) {
            InputKind.Tuner -> Color(0xFFFF9500) to Glyph.Antenna
            InputKind.Hdmi -> Color(0xFF0A84FF) to Glyph.Hdmi
            InputKind.Composite -> Color(0xFF30D158) to Glyph.Rca
            InputKind.Other -> Color(0xFF8E8E93) to Glyph.Television
        }
    }
    val fill = if (dim) lerp(tint, Color(0xFF48484A), 0.7f) else tint
    Spacer(
        Modifier
            .size(ICON.dp)
            .graphicsLayer {
                val s = if (reduced) 1f else 1f + 0.07f * focus().coerceIn(0f, 1f)
                scaleX = s
                scaleY = s
            }
            .drawWithCache {
                val r = size.minDimension / 2f
                val body = Brush.verticalGradient(listOf(lerp(fill, Color.White, 0.22f), fill, lerp(fill, Color.Black, 0.12f)))
                val gloss = Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.32f), Color.Transparent), startY = r * 0.1f, endY = r * 1.05f)
                val glossTopLeft = Offset(r * 0.28f, r * 0.1f)
                val glossSize = Size(r * 1.44f, r * 0.95f)
                val stroke = Stroke(1.dp.toPx())
                val rimRadius = r - 0.5.dp.toPx()
                val glyphColor = Color.White.copy(alpha = if (dim) 0.6f else 1f)
                onDrawBehind {
                    drawCircle(body)
                    // The light on the upper half of the glass.
                    drawOval(gloss, topLeft = glossTopLeft, size = glossSize)
                    drawCircle(Color.White.copy(alpha = 0.22f), radius = rimRadius, style = stroke)
                    inset(size.minDimension * 0.24f) { drawGlyph(glyph, glyphColor) }
                }
            },
    )
}

/** A recently opened app: its own icon in a circle, with the same fine rim as the inputs' glass icons. */
@Composable
private fun AppIcon(pkg: String, focus: () -> Float) {
    val reduced = LocalReducedMotion.current
    val density = LocalDensity.current.density
    val icon by produceState<ImageBitmap?>(null, pkg) {
        value = GlassApp.instance.recents.icon(pkg, (ICON * density).roundToInt())
    }
    Spacer(
        Modifier
            .size(ICON.dp)
            .graphicsLayer {
                val s = if (reduced) 1f else 1f + 0.07f * focus().coerceIn(0f, 1f)
                scaleX = s
                scaleY = s
            }
            .drawWithCache {
                val r = size.minDimension / 2f
                val stroke = Stroke(1.dp.toPx())
                val rimRadius = r - 0.5.dp.toPx()
                val dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt())
                onDrawBehind {
                    val image = icon
                    if (image == null) {
                        drawCircle(Color.White.copy(alpha = 0.16f))
                    } else {
                        drawImage(image, dstSize = dstSize, filterQuality = FilterQuality.Low)
                    }
                    drawCircle(Color.White.copy(alpha = 0.22f), radius = rimRadius, style = stroke)
                }
            },
    )
}

private val LabelStyle = TextStyle(fontFamily = TextFont, fontWeight = FontWeight.Medium, fontSize = 21.sp, color = Color.White)
private val PortStyle = TextStyle(fontFamily = TextFont, fontWeight = FontWeight.Medium, fontSize = 14.sp, color = Color.White)
private val HeaderStyle = TextStyle(
    fontFamily = TextFont,
    fontWeight = FontWeight.SemiBold,
    fontSize = 13.sp,
    letterSpacing = 1.6.sp,
    color = Color.White.copy(alpha = 0.6f),
)
