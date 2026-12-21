package com.andrej.glasstv.ui.home

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.andrej.glasstv.data.AppEntry
import com.andrej.glasstv.ui.Glyph
import com.andrej.glasstv.ui.GlyphIcon
import com.andrej.glasstv.ui.Link
import com.andrej.glasstv.ui.LocalReducedMotion
import com.andrej.glasstv.ui.LocalStrings
import com.andrej.glasstv.ui.Motion
import com.andrej.glasstv.ui.Palette
import com.andrej.glasstv.ui.Strings
import com.andrej.glasstv.ui.Type
import com.andrej.glasstv.ui.drawEthernet
import com.andrej.glasstv.ui.drawWifi
import com.andrej.glasstv.ui.formatTime
import com.andrej.glasstv.ui.glass.LocalBackdrop
import com.andrej.glasstv.ui.glass.LocalBackdropTransition
import com.andrej.glasstv.ui.glass.liquidGlass
import com.andrej.glasstv.ui.rememberMinute
import com.andrej.glasstv.ui.rememberNetwork

private val ShadowColor = Color.Black.copy(alpha = 0.45f)
private val SoftShadow = Color.Black.copy(alpha = 0.25f)

/** tvOS menus and sheets use the darker glass variant so text stays readable on any wallpaper. */
private val DarkGlass = Color(0xFF0B0B12).copy(alpha = 0.42f)

/**
 * Fades an AnimatedVisibility's content in and out without the offscreen buffer a layer's alpha
 * needs (AnimatedVisibility's own fadeIn uses one): each draw fades on its own instead. On the TV's
 * tile-based GPU every offscreen buffer flushes and reloads the whole screen, and these fades were
 * the costliest frames of all.
 */
@Composable
private fun AnimatedVisibilityScope.fade(inMs: Int, outMs: Int = inMs): Modifier {
    val alpha by transition.animateFloat(
        transitionSpec = { tween(if (targetState == EnterExitState.Visible) inMs else outMs, easing = Motion.StrongEaseOut) },
        label = "fade",
    ) { if (it == EnterExitState.Visible) 1f else 0f }
    return Modifier.graphicsLayer {
        this.alpha = alpha
        compositingStrategy = CompositingStrategy.ModulateAlpha
    }
}

// region top-right status capsule

/**
 * tvOS 26 status capsule: time and the Wi-Fi signal in a glass pill at the top right. Moving up
 * into it opens it sideways into the controls (screen saver, inputs, settings).
 */
@Composable
fun StatusCapsule(c: HomeController, modifier: Modifier) {
    val context = LocalContext.current
    val strings = LocalStrings.current
    val reduced = LocalReducedMotion.current
    val now by rememberMinute()
    // Through derived state, so the capsule recomposes only when the focus comes into it, moves in
    // it or leaves it, not on every move along the dock.
    val focused by remember(c) { derivedStateOf { (c.focus as? Focus.Control)?.index ?: -1 } }
    val open = focused >= 0
    val transition = LocalBackdropTransition.current
    val fallback = if (transition == null) LocalBackdrop.current else null
    val light by remember(transition, fallback) {
        derivedStateOf { (transition?.current ?: fallback)?.isBright(0.72f, 0.02f, 0.99f, 0.16f) == true }
    }
    val lightness = animateFloatAsState(if (light) 1f else 0f, tween(480), label = "capsuleLight")
    // Read only where it is drawn: read here, the colour change recomposed the capsule on each of its frames.
    val contentColor = animateColorAsState(if (light) Palette.OnFocus else Color.White, tween(480), label = "capsuleContent")
    val content = { contentColor.value }
    val timeStyle = remember { Type.Body.copy(fontWeight = FontWeight.SemiBold, fontFeatureSettings = "tnum") }
    Column(modifier, horizontalAlignment = Alignment.End) {
        Row(
            Modifier
                .height(40.dp)
                .shadow(8.dp, CircleShape, ambientColor = SoftShadow, spotColor = SoftShadow)
                .liquidGlass(
                    RoundedCornerShape(20.dp),
                    tintOf = { lerp(Color.White.copy(alpha = 0.1f), Color.White.copy(alpha = 0.45f), lightness.value) },
                    restsEndTop = DpOffset((960f - 40f).dp, 30.dp),
                )
                .padding(start = 2.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AnimatedVisibility(
                open,
                enter = if (reduced) EnterTransition.None else expandHorizontally(spring(0.84f, 480f, IntSize.VisibilityThreshold), expandFrom = Alignment.End),
                exit = if (reduced) ExitTransition.None else shrinkHorizontally(tween(170, easing = Motion.StrongEaseOut), shrinkTowards = Alignment.End),
            ) {
                // AnimatedVisibility clips to its bounds: the padding gives the focused button room to
                // grow, or its circle came out flattened at the top and bottom and cut on the left.
                Row(Modifier.then(fade(150, 130)).padding(start = 2.dp, top = 3.dp, bottom = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                    c.controls.forEachIndexed { i, id ->
                        CapsuleButton(glyphOf(id), i == focused, i == focused && c.pressing && c.panel == Panel.None, content)
                    }
                    Spacer(Modifier.width(4.dp))
                }
            }
            BasicText(
                remember(now) { formatTime(context, now) },
                Modifier.padding(start = 14.dp, end = 8.dp),
                style = timeStyle,
                color = content,
            )
            NetworkIcon(Modifier.size(32.dp), content)
        }
        val label = c.controls.getOrNull(focused)?.let { labelOf(it, strings) }
        val lastLabel = remember { arrayOf("") }
        if (label != null) lastLabel[0] = label
        val labelAlpha by animateFloatAsState(if (label != null) 1f else 0f, tween(150, easing = Motion.StrongEaseOut), label = "capsuleLabel")
        BasicText(
            lastLabel[0],
            Modifier
                .padding(top = 10.dp, end = 8.dp)
                .graphicsLayer {
                    val a = labelAlpha.coerceIn(0f, 1f)
                    alpha = a
                    translationY = if (reduced) 0f else (1f - a) * -4.dp.toPx()
                    compositingStrategy = CompositingStrategy.ModulateAlpha
                },
            style = Type.Caption,
            maxLines = 1,
            color = content,
        )
    }
}

@Composable
private fun CapsuleButton(glyph: Glyph, focused: Boolean, pressed: Boolean, content: () -> Color) {
    val f = animateFloatAsState(if (focused) 1f else 0f, Motion.Focus, label = "capsule")
    val p = animateFloatAsState(if (pressed) 1f else 0f, Motion.Press, label = "capsulePress")
    Box(
        Modifier
            .size(34.dp)
            .graphicsLayer {
                val s = (1f + 0.08f * f.value) * (1f - 0.08f * p.value)
                scaleX = s
                scaleY = s
            }
            .drawBehind { drawCircle(Color.White.copy(alpha = 0.94f * f.value.coerceIn(0f, 1f))) },
        contentAlignment = Alignment.Center,
    ) {
        GlyphIcon(glyph, Modifier.size(18.dp)) { lerp(content(), Palette.OnFocus, f.value.coerceIn(0f, 1f)) }
    }
}

/** Wi-Fi with its signal bars (or an Ethernet port), following the connection as it changes. */
@Composable
private fun NetworkIcon(modifier: Modifier, color: () -> Color) {
    val network by rememberNetwork()
    Canvas(modifier.padding(6.dp)) {
        when (network.link) {
            Link.Ethernet -> drawEthernet(color())
            Link.Wifi -> drawWifi(online = true, bars = network.bars, color = color())
            Link.None -> drawWifi(online = false, bars = 0, color = color())
        }
    }
}

private fun glyphOf(id: ControlId) = when (id) {
    ControlId.Screensaver -> Glyph.Screensaver
    ControlId.Inputs -> Glyph.Television
    ControlId.Settings -> Glyph.Sliders
    ControlId.AndroidSettings -> Glyph.Gear
    ControlId.ControlCenter -> Glyph.Toggles
}

private fun labelOf(id: ControlId, s: Strings) = when (id) {
    ControlId.Screensaver -> s.screensaver
    ControlId.Inputs -> s.inputs
    ControlId.Settings -> s.settings
    ControlId.AndroidSettings -> s.systemSettings
    ControlId.ControlCenter -> s.controlCenter
}

// endregion

// region context menu

private const val MENU_W = 290f
private const val MENU_ROW = 48f
private const val MENU_PAD = 8f

/** tvOS 26 context menu: a glass sheet that grows out of the held icon. */
@Composable
fun BoxScope.AppMenu(c: HomeController) {
    val strings = LocalStrings.current
    val reduced = LocalReducedMotion.current
    val open = c.apps.firstOrNull { it.key == c.menuKey }
    // Plain (non-state) memory of the last app, so the menu keeps its content while animating out.
    val last = remember { arrayOfNulls<AppEntry>(1) }
    if (open != null) last[0] = open
    val app = last[0] ?: return

    val index = c.apps.indexOfFirst { it.key == app.key }.coerceAtLeast(0)
    val items = c.menuItems(app)
    val tile = Grid.tileRect(index)
    val height = MENU_PAD * 2 + MENU_ROW * items.size
    val above = tile.center.y > 270f
    val top = if (above) tile.top - 18f - height else tile.bottom + 40f
    val left = (tile.center.x - MENU_W / 2f).coerceIn(45f, 960f - 45f - MENU_W)
    val origin = TransformOrigin(((tile.center.x - left) / MENU_W).coerceIn(0f, 1f), if (above) 1f else 0f)

    AnimatedVisibility(
        open != null,
        modifier = Modifier.offset(left.dp, top.dp),
        enter = scaleIn(Motion.Menu, initialScale = if (reduced) 0.98f else 0.84f, transformOrigin = origin),
        exit = scaleOut(tween(150, easing = Motion.StrongEaseOut), targetScale = if (reduced) 0.98f else 0.90f, transformOrigin = origin),
    ) {
        Box(
            Modifier
                .then(fade(130, 150))
                .size(MENU_W.dp, height.dp)
                .shadow(14.dp, RoundedCornerShape(26.dp), ambientColor = ShadowColor, spotColor = ShadowColor),
        ) {
            // The glass in a layer of its own, as on the settings sheet: it stays as it is while the
            // menu scales in and the highlight moves.
            Spacer(
                Modifier
                    .matchParentSize()
                    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                    .liquidGlass(RoundedCornerShape(26.dp), tint = DarkGlass, restsAt = DpOffset(left.dp, top.dp)),
            )
            val hi = animateFloatAsState(c.menuIndex.toFloat(), Motion.Highlight, label = "menuHighlight")
            val press = animateFloatAsState(if (c.pressing && open != null) 1f else 0f, Motion.Press, label = "menuPress")
            Box(
                Modifier
                    .offset(MENU_PAD.dp, MENU_PAD.dp)
                    .graphicsLayer {
                        translationY = (hi.value * MENU_ROW).dp.toPx()
                        scaleX = 1f - 0.025f * press.value
                        scaleY = 1f - 0.04f * press.value
                    }
                    .size((MENU_W - MENU_PAD * 2).dp, MENU_ROW.dp)
                    .background(Color.White.copy(alpha = 0.94f), RoundedCornerShape(20.dp)),
            )
            items.forEachIndexed { i, item ->
                val focused = i == c.menuIndex
                val destructive = item == MenuAction.Uninstall
                val colorState = animateColorAsState(
                    when {
                        destructive -> Palette.Destructive
                        focused -> Palette.OnFocus
                        else -> Color.White
                    },
                    tween(120, easing = Motion.StrongEaseOut),
                    label = "menuText",
                )
                val color = { colorState.value }
                Row(
                    Modifier
                        .offset(MENU_PAD.dp, (MENU_PAD + i * MENU_ROW).dp)
                        .size((MENU_W - MENU_PAD * 2).dp, MENU_ROW.dp)
                        .padding(horizontal = 18.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    BasicText(menuLabel(item, strings), Modifier.weight(1f), style = Type.Body, maxLines = 1, color = color)
                    GlyphIcon(menuGlyph(item), Modifier.size(19.dp), color)
                }
            }
        }
    }
}

private fun menuLabel(a: MenuAction, s: Strings) = when (a) {
    MenuAction.Move -> s.move
    MenuAction.Info -> s.info
    MenuAction.Uninstall -> s.uninstall
}

private fun menuGlyph(a: MenuAction) = when (a) {
    MenuAction.Move -> Glyph.Move
    MenuAction.Info -> Glyph.Info
    MenuAction.Uninstall -> Glyph.Trash
}

// endregion

/** Glass capsule shown while an icon is being moved. */
@Composable
fun BoxScope.MoveHint(visible: Boolean) {
    val reduced = LocalReducedMotion.current
    AnimatedVisibility(
        visible,
        modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 22.dp),
        enter = slideInVertically(spring(0.82f, 440f, IntOffset.VisibilityThreshold)) { if (reduced) 0 else it * 2 },
        exit = slideOutVertically(tween(170, easing = Motion.StrongEaseOut)) { if (reduced) 0 else it * 2 },
    ) {
        Row(
            Modifier
                .then(fade(160, 150))
                .height(42.dp)
                .shadow(14.dp, RoundedCornerShape(21.dp), ambientColor = ShadowColor, spotColor = ShadowColor)
                .liquidGlass(RoundedCornerShape(21.dp), tint = DarkGlass)
                .padding(horizontal = 22.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            GlyphIcon(Glyph.Move, Modifier.size(17.dp)) { Color.White }
            Spacer(Modifier.width(10.dp))
            BasicText(LocalStrings.current.moveHint, style = Type.Caption)
        }
    }
}
