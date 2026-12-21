package com.andrej.glasstv.ui.home

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.andrej.glasstv.data.AppEntry
import com.andrej.glasstv.ui.DisplayFont
import com.andrej.glasstv.ui.Glyph
import com.andrej.glasstv.ui.GlyphIcon
import com.andrej.glasstv.ui.LocalReducedMotion
import com.andrej.glasstv.ui.LocalStrings
import com.andrej.glasstv.ui.Motion
import com.andrej.glasstv.ui.Palette
import com.andrej.glasstv.ui.TextFont
import com.andrej.glasstv.ui.Type
import com.andrej.glasstv.ui.damageBounds
import com.andrej.glasstv.ui.glass.LocalBackdrop
import com.andrej.glasstv.ui.glass.LocalBackdropTransition
import com.andrej.glasstv.ui.glass.liquidGlass
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.min
import kotlin.math.roundToInt

private const val SPLIT_H_PAD = 36f
private const val SPLIT_V_PAD = 32f
private const val LEFT_W = 508f
private const val SPLIT_GAP = 28f
private const val RIGHT_W = 352f

private const val SECTION_H = 26f
private const val ACTION_H = 44f
private const val ITEM_H = 44f
private const val ROW_FADE = 22f

private val SheetTint = Color(0xFF10131C).copy(alpha = 0.68f)
private val ActionTint = Color(0xFF0A84FF).copy(alpha = 0.30f)
private val ActionBorder = Color(0xFF66B3FF).copy(alpha = 0.55f)
private val CheckBlue = Color(0xFF0A84FF)

private fun itemHeight(item: SettingsItem): Float = when (item) {
    is SettingsItem.Section -> SECTION_H
    is SettingsItem.Action -> ACTION_H
    else -> ITEM_H
}

private fun smoothFade(x: Float): Float {
    val t = x.coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

/**
 * Apple tvOS 26 / macOS Sequoia-inspired floating two-column Liquid Glass Split View Settings menu.
 * Left pane: live 16:9 preview stage updating instantly for every focused option.
 * Right pane: clean, categorized Liquid Glass navigation sheet with symmetric push/pop transitions.
 */
@Composable
fun BoxScope.SettingsMenu(c: HomeController, onOpaque: (Boolean) -> Unit = {}) {
    val strings = LocalStrings.current
    val reduced = LocalReducedMotion.current
    val density = LocalDensity.current
    val open = c.panel == Panel.Settings
    val transition = LocalBackdropTransition.current
    val fallback = if (transition == null) LocalBackdrop.current else null
    val bd by remember(transition, fallback) { derivedStateOf { transition?.current ?: fallback } }

    // Pre-warm static HARDWARE bitmaps off the main thread so the first Settings open never stalls.
    var warmed by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(1200L)
        warmed = true
    }
    val buildAssets = open || warmed
    val focusPill by produceState<ImageBitmap?>(null, buildAssets, density) {
        if (!buildAssets) return@produceState
        value = withContext(Dispatchers.Default) { makeFocusPill(density, RIGHT_W - 28f, ITEM_H) }
    }
    val stageShadow by produceState<ImageBitmap?>(null, buildAssets) {
        if (!buildAssets) return@produceState
        value = withContext(Dispatchers.Default) { makeStageShadow() }
    }
    val stageBezel by produceState<ImageBitmap?>(null, buildAssets, density) {
        if (!buildAssets) return@produceState
        value = withContext(Dispatchers.Default) { makeStageBezel(density) }
    }
    val opaqueBg by produceState<ImageBitmap?>(null, buildAssets, bd?.id) {
        if (!buildAssets) return@produceState
        val cur = bd
        value = withContext(Dispatchers.Default) { makeOpaqueBackdrop(cur) }
    }

    val bgAlpha = remember { Animatable(if (open) 1f else 0f) }
    val sheetEnter = remember { Animatable(if (open) 1f else 0f) }
    val stageEnter = remember { Animatable(if (open) 1f else 0f) }
    DisposableEffect(Unit) {
        onDispose { onOpaque(false) }
    }
    LaunchedEffect(open, reduced) {
        if (open) {
            if (reduced) {
                coroutineScope {
                    launch { bgAlpha.animateTo(1f, tween(120, easing = Motion.StrongEaseOut)) }
                    launch { sheetEnter.animateTo(1f, tween(120, easing = Motion.StrongEaseOut)) }
                    launch { stageEnter.animateTo(1f, tween(120, easing = Motion.StrongEaseOut)) }
                }
            } else {
                coroutineScope {
                    launch { bgAlpha.animateTo(1f, tween(170, easing = Motion.StrongEaseOut)) }
                    launch {
                        sheetEnter.animateTo(1f, spring(dampingRatio = 0.92f, stiffness = 480f, visibilityThreshold = 0.002f))
                    }
                    launch {
                        delay(20L)
                        stageEnter.animateTo(1f, spring(dampingRatio = 0.92f, stiffness = 460f, visibilityThreshold = 0.002f))
                    }
                }
            }
            if (bgAlpha.value >= 0.995f) onOpaque(true)
        } else {
            onOpaque(false)
            val exitSpec = tween<Float>(130, easing = Motion.StrongEaseOut)
            coroutineScope {
                launch { bgAlpha.animateTo(0f, exitSpec) }
                launch { sheetEnter.animateTo(0f, exitSpec) }
                launch { stageEnter.animateTo(0f, exitSpec) }
            }
        }
    }

    // Single opaque HARDWARE backdrop blit (replaces 3 blended full-screen passes).
    Spacer(
        Modifier
            .fillMaxSize()
            .graphicsLayer {
                alpha = bgAlpha.value
                compositingStrategy = CompositingStrategy.ModulateAlpha
            }
            .drawBehind {
                if (bgAlpha.value <= 0.002f) return@drawBehind
                val img = opaqueBg
                if (img != null) {
                    drawImage(
                        image = img,
                        srcOffset = IntOffset.Zero,
                        srcSize = IntSize(img.width, img.height),
                        dstOffset = IntOffset.Zero,
                        dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()),
                        filterQuality = FilterQuality.Low,
                    )
                } else {
                    drawRect(Color(0xFF07090F).copy(alpha = 0.92f))
                }
            },
    )

    if (open || sheetEnter.value > 0.002f || stageEnter.value > 0.002f) {
        val state = c.settings
        val items by remember(state) { derivedStateOf { state.items() } }
        val pressing by remember(c, open) { derivedStateOf { c.pressing && open } }

        Row(
            Modifier
                .fillMaxSize()
                .padding(horizontal = SPLIT_H_PAD.dp, vertical = SPLIT_V_PAD.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // Left Pane — Large 16:9 Live Preview Stage (debounced on rapid scroll so left half stays idle).
            SettingsPreviewHost(
                state = state,
                items = items,
                apps = c.apps,
                stageShadow = stageShadow,
                stageBezel = stageBezel,
                modifier = Modifier
                    .width(LEFT_W.dp)
                    .fillMaxHeight()
                    .graphicsLayer {
                        val p = stageEnter.value
                        alpha = p.coerceIn(0f, 1f)
                        if (!reduced) {
                            translationY = 14.dp.toPx() * (1f - p)
                            translationX = -10.dp.toPx() * (1f - p)
                            val s = 0.955f + 0.045f * p
                            scaleX = s
                            scaleY = s
                        }
                        compositingStrategy = CompositingStrategy.ModulateAlpha
                    },
            )

            Spacer(Modifier.width(SPLIT_GAP.dp))

            // Right Pane — Narrow Floating Liquid Glass Sheet isolated in damageBounds.
            Box(
                Modifier
                    .width(RIGHT_W.dp)
                    .fillMaxHeight()
                    .damageBounds(0.dp, 0.dp, 0.dp, 0.dp)
                    .graphicsLayer {
                        val p = sheetEnter.value
                        alpha = p.coerceIn(0f, 1f)
                        if (!reduced) {
                            translationX = 32.dp.toPx() * (1f - p)
                            val s = 0.97f + 0.03f * p
                            scaleX = s
                            scaleY = s
                        }
                        compositingStrategy = CompositingStrategy.ModulateAlpha
                    },
            ) {
                Spacer(
                    Modifier
                        .matchParentSize()
                        .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                        .liquidGlass(
                            shape = RoundedCornerShape(26.dp),
                            tint = SheetTint,
                            restsAt = DpOffset((960f - SPLIT_H_PAD - RIGHT_W).dp, SPLIT_V_PAD.dp),
                        ),
                )

                Column(Modifier.matchParentSize().padding(horizontal = 14.dp, vertical = 18.dp)) {
                    val parent = state.parentTitle(strings)
                    val title = state.pageTitle(state.page, strings)

                    // Single active page push/pop motion across both header and list (zero dual offscreen buffers).
                    val pageEnter = remember { Animatable(1f) }
                    var lastPage by remember { mutableStateOf(state.page) }
                    LaunchedEffect(state.page) {
                        if (state.page == lastPage) return@LaunchedEffect
                        lastPage = state.page
                        pageEnter.snapTo(0f)
                        if (reduced) {
                            pageEnter.animateTo(1f, tween(100, easing = Motion.StrongEaseOut))
                        } else {
                            pageEnter.animateTo(1f, spring(dampingRatio = 0.92f, stiffness = 540f, visibilityThreshold = 0.002f))
                        }
                    }

                    // Breadcrumb + Page Title header
                    Column(
                        Modifier
                            .padding(start = 10.dp, end = 10.dp, bottom = 8.dp)
                            .graphicsLayer {
                                val p = pageEnter.value
                                if (!reduced) translationX = state.slideDir * 14.dp.toPx() * (1f - p)
                                alpha = if (reduced) p else (0.45f + 0.55f * p)
                                compositingStrategy = CompositingStrategy.ModulateAlpha
                            },
                    ) {
                        if (parent != null) {
                            BasicText(
                                text = "‹  $parent",
                                style = BreadcrumbStyle,
                                maxLines = 1,
                            )
                            Spacer(Modifier.height(2.dp))
                        }
                        BasicText(
                            text = title,
                            style = Type.Title.copy(fontSize = 25.sp),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }

                    Box(
                        Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .graphicsLayer {
                                val p = pageEnter.value
                                if (!reduced) translationX = state.slideDir * 24.dp.toPx() * (1f - p)
                                alpha = if (reduced) p else (0.35f + 0.65f * p)
                                compositingStrategy = CompositingStrategy.ModulateAlpha
                            },
                    ) {
                        SettingsPageList(
                            items = items,
                            focusPill = focusPill,
                            selectedIndex = { state.clampedIndex(items) },
                            pressing = { pressing },
                            nudge = { state.nudge },
                            clickNonce = { state.clickNonce },
                        )
                    }
                }
            }
        }
    }
}

/**
 * Isolated left-pane preview host: reads [SettingsState.index] only inside this scope and applies
 * a 70 ms scroll debounce on Up/Down moves so rapid navigation never recomposes or dirties the left half.
 */
@Composable
private fun SettingsPreviewHost(
    state: SettingsState,
    items: List<SettingsItem>,
    apps: List<AppEntry>,
    stageShadow: ImageBitmap?,
    stageBezel: ImageBitmap?,
    modifier: Modifier,
) {
    val rawPreview by remember(state, items) { derivedStateOf { state.activePreview(items) } }
    val page = state.page
    val confirmNonce = state.confirmNonce
    var displayed by remember { mutableStateOf(rawPreview) }
    var lastPage by remember { mutableStateOf(page) }
    var lastConfirm by remember { mutableIntStateOf(confirmNonce) }
    LaunchedEffect(rawPreview, page, confirmNonce) {
        val immediate = displayed == null || page != lastPage || confirmNonce != lastConfirm
        lastPage = page
        lastConfirm = confirmNonce
        if (immediate) {
            displayed = rawPreview
        } else {
            delay(70L)
            displayed = rawPreview
        }
    }
    SettingsPreviewPane(
        info = displayed,
        apps = apps,
        confirmNonce = confirmNonce,
        stageShadow = stageShadow,
        stageBezel = stageBezel,
        modifier = modifier,
    )
}

@Composable
private fun SettingsPageList(
    items: List<SettingsItem>,
    focusPill: ImageBitmap?,
    selectedIndex: () -> Int,
    pressing: () -> Boolean,
    nudge: () -> DirEvent,
    clickNonce: () -> Int,
) {
    val reduced = LocalReducedMotion.current
    val selected by remember(items, selectedIndex) { derivedStateOf { selectedIndex().coerceIn(0, (items.size - 1).coerceAtLeast(0)) } }
    val isPressing by remember(pressing) { derivedStateOf { pressing() } }
    val curNudge by remember(nudge) { derivedStateOf { nudge() } }
    val curClick by remember(clickNonce) { derivedStateOf { clickNonce() } }
    val valueShift = remember { Animatable(0f) }
    val clickPulse = remember { Animatable(0f) }

    LaunchedEffect(selected) { valueShift.snapTo(0f) }
    LaunchedEffect(curNudge, reduced) {
        if (!reduced && curNudge.dir != Dir.None && items.getOrNull(selected) is SettingsItem.Toggle) {
            valueShift.snapTo(curNudge.dir.x * 6f)
            valueShift.animateTo(0f, tween(140, easing = Motion.StrongEaseOut))
        } else if (reduced) {
            valueShift.snapTo(0f)
        }
    }
    LaunchedEffect(curClick, reduced) {
        if (!reduced && curClick > 0) {
            clickPulse.snapTo(1f)
            clickPulse.animateTo(0f, spring(dampingRatio = 0.58f, stiffness = 540f, visibilityThreshold = 0.002f))
        } else {
            clickPulse.snapTo(0f)
        }
    }

    // Precompute exact Y positions and total height for mixed Section/Action/Item rows.
    val offsets = remember(items) {
        FloatArray(items.size).also { arr ->
            var y = 0f
            for (i in items.indices) {
                arr[i] = y
                y += itemHeight(items[i])
            }
        }
    }
    val totalHeight = remember(items, offsets) {
        if (items.isEmpty()) 0f else offsets.last() + itemHeight(items.last())
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val viewport = maxHeight.value
        val maxScroll = (totalHeight - viewport).coerceAtLeast(0f)
        val selY = offsets.getOrElse(selected) { 0f }
        val selH = items.getOrNull(selected)?.let(::itemHeight) ?: ITEM_H
        val targetScroll = (selY + selH * 0.5f - viewport * 0.5f).coerceIn(0f, maxScroll)

        val scroll = animateFloatAsState(targetScroll, Motion.Scroll, visibilityThreshold = 0.5f, label = "settingsScroll")
        val hiY = animateFloatAsState(selY, Motion.Highlight, visibilityThreshold = 0.5f, label = "settingsHiY")
        val press = animateFloatAsState(if (isPressing) 1f else 0f, Motion.Press, label = "settingsPress")

        val selectedItem = items.getOrNull(selected)
        val showPill = selectedItem != null && selectedItem.isFocusable()

        Box(Modifier.fillMaxSize().clipToBounds().damageBounds(0.dp, 0.dp, 0.dp, 0.dp)) {
            val readScroll = remember(scroll) { { scroll.value } }
            val readValueShift = remember(valueShift) { { valueShift.value } }
            val readPressDip = remember(press, clickPulse, reduced) {
                { if (reduced) 0f else maxOf(press.value, clickPulse.value) }
            }
            if (showPill) {
                Spacer(
                    Modifier
                        .fillMaxWidth()
                        .height(ITEM_H.dp)
                        .graphicsLayer {
                            val d = readPressDip()
                            translationY = (hiY.value - scroll.value).dp.toPx()
                            scaleX = 1f - 0.024f * d
                            scaleY = 1f - 0.056f * d
                        }
                        .then(
                            if (focusPill != null) {
                                Modifier.drawBehind {
                                    drawImage(
                                        image = focusPill,
                                        srcOffset = IntOffset.Zero,
                                        srcSize = IntSize(focusPill.width, focusPill.height),
                                        dstOffset = IntOffset.Zero,
                                        dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()),
                                        filterQuality = FilterQuality.Low,
                                    )
                                }
                            } else {
                                Modifier.background(Color.White.copy(alpha = 0.96f), RoundedCornerShape(14.dp))
                            },
                        ),
                )
            }

            items.forEachIndexed { i, item ->
                val y = offsets[i]
                val h = itemHeight(item)
                SettingsRowItem(
                    item = item,
                    indexInPage = i,
                    focused = i == selected,
                    y = y,
                    h = h,
                    scroll = readScroll,
                    maxScroll = maxScroll,
                    viewport = viewport,
                    valueShift = readValueShift,
                    pressDip = readPressDip,
                )
            }
        }
    }
}

@Composable
private fun SettingsRowItem(
    item: SettingsItem,
    indexInPage: Int,
    focused: Boolean,
    y: Float,
    h: Float,
    scroll: () -> Float,
    maxScroll: Float,
    viewport: Float,
    valueShift: () -> Float,
    pressDip: () -> Float,
) {
    val reduced = LocalReducedMotion.current
    val rowModifier = Modifier
        .offset(0.dp, y.dp)
        .graphicsLayer {
            val s = scroll()
            if (y + h < s - 2f || y > s + viewport + 2f) {
                alpha = 0f
                return@graphicsLayer
            }
            val d = if (focused) pressDip() else 0f
            translationY = -s.dp.toPx()
            val sc = 1f - 0.022f * d
            scaleX = sc
            scaleY = sc
            val center = y + h * 0.5f - s
            val top = if (s > 2f) smoothFade(center / ROW_FADE) else 1f
            val bottom = if (maxScroll - s > 2f) smoothFade((viewport - center) / ROW_FADE) else 1f
            alpha = min(top, bottom)
            compositingStrategy = CompositingStrategy.ModulateAlpha
        }
        .fillMaxWidth()
        .height(h.dp)

    if (item is SettingsItem.Section) {
        Box(rowModifier.padding(start = 10.dp, end = 10.dp, top = 6.dp), contentAlignment = Alignment.CenterStart) {
            if (indexInPage > 0) {
                Box(
                    Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .height(0.8.dp)
                        .background(Color.White.copy(alpha = 0.08f)),
                )
            }
            BasicText(item.title, style = SectionHeaderStyle, maxLines = 1)
        }
        return
    }

    val rowColor = if (focused) Palette.OnFocus else Color.White
    val ink = { rowColor }

    when (item) {
        is SettingsItem.Action -> {
            Row(
                rowModifier
                    .then(
                        if (!focused) {
                            Modifier
                                .background(ActionTint, RoundedCornerShape(16.dp))
                                .border(0.9.dp, ActionBorder, RoundedCornerShape(16.dp))
                        } else {
                            Modifier
                        },
                    )
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
            ) {
                GlyphIcon(item.glyph, Modifier.size(18.dp), ink)
                Spacer(Modifier.width(9.dp))
                BasicText(
                    item.title,
                    style = Type.Body.copy(fontWeight = FontWeight.SemiBold),
                    maxLines = 1,
                    color = ink,
                )
            }
        }
        is SettingsItem.Nav -> {
            Row(rowModifier.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                if (item.glyph != null && item.badgeColor != null) {
                    Box(
                        Modifier
                            .size(28.dp)
                            .background(item.badgeColor, RoundedCornerShape(8.dp)),
                        contentAlignment = Alignment.Center,
                    ) {
                        GlyphIcon(item.glyph, Modifier.size(16.dp)) { Color.White }
                    }
                    Spacer(Modifier.width(12.dp))
                } else if (item.swatch != null) {
                    Box(
                        Modifier
                            .size(14.dp)
                            .background(item.swatch, CircleShape)
                            .border(0.8.dp, Color.White.copy(alpha = if (focused) 0.4f else 0.55f), CircleShape),
                    )
                    Spacer(Modifier.width(12.dp))
                }
                BasicText(
                    item.title,
                    Modifier.weight(1f),
                    style = Type.Body.copy(fontSize = 15.sp),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    color = ink,
                )
                if (item.value != null) {
                    BasicText(
                        item.value,
                        Modifier.padding(start = 8.dp),
                        style = ValueStyle,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        color = { ink().copy(alpha = 0.62f) },
                    )
                }
                BasicText(
                    "›",
                    Modifier.padding(start = 8.dp),
                    style = ChevronStyle,
                    color = { ink().copy(alpha = 0.45f) },
                )
            }
        }
        is SettingsItem.Choice -> {
            Row(rowModifier.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                if (item.gradient != null) {
                    Box(
                        Modifier
                            .size(width = 30.dp, height = 19.dp)
                            .background(
                                Brush.linearGradient(listOf(item.gradient.first, item.gradient.second)),
                                RoundedCornerShape(6.dp),
                            )
                            .border(0.6.dp, Color.White.copy(alpha = 0.35f), RoundedCornerShape(6.dp)),
                    )
                    Spacer(Modifier.width(12.dp))
                } else if (item.swatch != null) {
                    Box(
                        Modifier
                            .size(14.dp)
                            .background(item.swatch, CircleShape)
                            .border(0.9.dp, Color.White.copy(alpha = if (focused) 0.35f else 0.55f), CircleShape),
                    )
                    Spacer(Modifier.width(12.dp))
                }
                BasicText(
                    item.title,
                    Modifier.weight(1f),
                    style = Type.Body.copy(fontSize = 16.sp),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    color = ink,
                )
                if (item.selected) {
                    val pop = remember { Animatable(if (reduced) 1f else 0.62f) }
                    LaunchedEffect(item.selected, reduced) {
                        if (reduced) {
                            pop.snapTo(1f)
                        } else {
                            pop.snapTo(0.62f)
                            pop.animateTo(1f, spring(dampingRatio = 0.62f, stiffness = 500f))
                        }
                    }
                    GlyphIcon(
                        Glyph.Checkmark,
                        Modifier
                            .padding(start = 8.dp)
                            .size(15.dp)
                            .graphicsLayer {
                                val s = pop.value
                                scaleX = s
                                scaleY = s
                            },
                    ) {
                        if (focused) CheckBlue else Color.White.copy(alpha = 0.92f)
                    }
                }
            }
        }
        is SettingsItem.Toggle -> {
            Row(rowModifier.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                BasicText(
                    item.title,
                    Modifier.weight(1f),
                    style = Type.Body.copy(fontSize = 16.sp),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    color = ink,
                )
                BasicText(
                    "‹  ${item.value}  ›",
                    Modifier
                        .padding(start = 12.dp)
                        .graphicsLayer { translationX = if (focused) valueShift().dp.toPx() else 0f },
                    style = ValueStyle,
                    maxLines = 1,
                    color = { ink().copy(alpha = if (focused) 0.78f else 0.56f) },
                )
            }
        }
        is SettingsItem.Section -> Unit
    }
}

private val BreadcrumbStyle = TextStyle(
    fontFamily = TextFont,
    fontWeight = FontWeight.Medium,
    fontSize = 12.5.sp,
    color = Color.White.copy(alpha = 0.56f),
)

private val SectionHeaderStyle = TextStyle(
    fontFamily = TextFont,
    fontWeight = FontWeight.SemiBold,
    fontSize = 10.5.sp,
    letterSpacing = 0.8.sp,
    color = Color.White.copy(alpha = 0.44f),
)

private val ValueStyle = TextStyle(
    fontFamily = TextFont,
    fontWeight = FontWeight.Normal,
    fontSize = 13.5.sp,
)

private val ChevronStyle = TextStyle(
    fontFamily = TextFont,
    fontWeight = FontWeight.SemiBold,
    fontSize = 18.sp,
)
