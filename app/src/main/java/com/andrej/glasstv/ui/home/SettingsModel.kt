package com.andrej.glasstv.ui.home

import android.os.Bundle
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import com.andrej.glasstv.GlassApp
import com.andrej.glasstv.data.IDLE_MINUTES
import com.andrej.glasstv.data.Prefs
import com.andrej.glasstv.screensaver.DYNAMIC_ALL
import com.andrej.glasstv.screensaver.SAVERS
import com.andrej.glasstv.screensaver.SaverClockFace
import com.andrej.glasstv.screensaver.SaverClockMaterial
import com.andrej.glasstv.screensaver.SaverColors
import com.andrej.glasstv.ui.Glyph
import com.andrej.glasstv.ui.Strings
import com.andrej.glasstv.ui.glass.WALLPAPERS
import com.andrej.glasstv.ui.stringsFor

/** Navigation pages of the split-view Apple-like Settings menu. */
enum class SettingsPage {
    Root,
    Home,
    Wallpaper,
    ScreenSaver,
    SaverStyle,
    SaverColor,
    DynamicWallpaper,
    Clock,
    General,
}

/** What the left-hand 16:9 TV preview stage renders for the currently focused item. */
sealed interface PreviewTarget {
    data class Home(
        val homeStyle: String,
        val clockStyle: String,
        val wallpaperId: String,
    ) : PreviewTarget

    data class Wallpaper(val wallpaperId: String) : PreviewTarget

    data class Saver(
        val mode: String,
        val color: String,
        val clock: String,
        val face: String,
        val material: String,
        val dynamicId: String,
        val quality: String,
    ) : PreviewTarget

    data class Clock(
        val clock: String,
        val face: String,
        val material: String,
        val saverMode: String,
    ) : PreviewTarget

    data class General(
        val sounds: Boolean,
        val language: String,
        val wallpaperId: String,
    ) : PreviewTarget

    data object AndroidSettings : PreviewTarget
}

/** Preview payload accompanying every focusable Settings row. */
data class PreviewInfo(
    val target: PreviewTarget,
    val title: String,
    val subtitle: String?,
    val isActive: Boolean = false,
    val saverModeForSwatches: String? = null,
    val activeColorId: String? = null,
    val keyHint: String,
)

/** Renderable entries inside a Settings page list. */
sealed interface SettingsItem {
    val key: String

    data class Section(
        override val key: String,
        val title: String,
    ) : SettingsItem

    data class Action(
        override val key: String,
        val title: String,
        val glyph: Glyph,
        val preview: PreviewInfo,
        val onSelect: () -> Unit,
    ) : SettingsItem

    data class Nav(
        override val key: String,
        val title: String,
        val value: String?,
        val glyph: Glyph? = null,
        val badgeColor: Color? = null,
        val swatch: Color? = null,
        val preview: PreviewInfo,
        val onOpen: () -> Unit,
    ) : SettingsItem

    data class Choice(
        override val key: String,
        val title: String,
        val selected: Boolean,
        val swatch: Color? = null,
        val gradient: Pair<Color, Color>? = null,
        val preview: PreviewInfo,
        val onSelect: () -> Unit,
    ) : SettingsItem

    data class Toggle(
        override val key: String,
        val title: String,
        val value: String,
        val preview: PreviewInfo,
        val onChange: (Int) -> Unit,
    ) : SettingsItem
}

fun SettingsItem.isFocusable(): Boolean = this !is SettingsItem.Section

fun SettingsItem.previewInfo(): PreviewInfo? = when (this) {
    is SettingsItem.Section -> null
    is SettingsItem.Action -> preview
    is SettingsItem.Nav -> preview
    is SettingsItem.Choice -> preview
    is SettingsItem.Toggle -> preview
}

private data class StackFrame(val page: SettingsPage, val index: Int)

private val BadgeBlue = Color(0xFF0A84FF)
private val BadgeCyan = Color(0xFF30B0C7)
private val BadgeIndigo = Color(0xFF5E5CE6)
private val BadgeAmber = Color(0xFFFF9F0A)
private val BadgeGray = Color(0xFF8E8E93)
private val BadgeSlate = Color(0xFF636366)

fun wallpaperGradient(id: String): Pair<Color, Color> = when (id) {
    "aerial" -> Color(0xFF1F5D99) to Color(0xFF65B2F0)
    "tahoe" -> Color(0xFF0E2F8F) to Color(0xFF6FD0FF)
    "dusk" -> Color(0xFF4B33C9) to Color(0xFFFF8AD8)
    "sunrise" -> Color(0xFF8C1D56) to Color(0xFFFFA45C)
    "aurora" -> Color(0xFF05606A) to Color(0xFF5EF0A0)
    "graphite" -> Color(0xFF262A33) to Color(0xFF8D96A8)
    "midnight" -> Color(0xFF030712) to Color(0xFF1D4FD8)
    else -> Color(0xFF1F5D99) to Color(0xFF65B2F0)
}

/**
 * Navigation state & hierarchy builder for the Apple-like split-view Settings menu.
 * Every focusable row supplies a [PreviewInfo] so hovering any option updates the left 16:9 stage
 * immediately without requiring a click.
 */
@Stable
class SettingsState(
    private val prefs: Prefs,
    private val actions: HomeActions,
) {
    var page by mutableStateOf(SettingsPage.Root)
        private set

    var index by mutableIntStateOf(0)
        private set

    /** +1 when pushing into a sub-page, -1 when popping back, used for symmetric slide transitions. */
    var slideDir by mutableIntStateOf(1)
        private set

    var nudge by mutableStateOf(DirEvent.None)
        private set

    /** Incremented on every OK click to drive tactile spring pill/row pulse feedback. */
    var clickNonce by mutableIntStateOf(0)
        private set

    /** Incremented when a Choice or Toggle commits a change, driving preview confirm bloom. */
    var confirmNonce by mutableIntStateOf(0)
        private set

    private val backStack = mutableStateListOf<StackFrame>()
    private var nonce = 0

    val canGoBack: Boolean get() = backStack.isNotEmpty()

    fun parentTitle(s: Strings): String? = backStack.lastOrNull()?.let { pageTitle(it.page, s) }

    fun pageTitle(page: SettingsPage, s: Strings): String = when (page) {
        SettingsPage.Root -> s.settings
        SettingsPage.Home -> s.home
        SettingsPage.Wallpaper -> s.wallpaper
        SettingsPage.ScreenSaver -> s.screensaver
        SettingsPage.SaverStyle -> s.saverStyle
        SettingsPage.SaverColor -> SaverColors.title(s, prefs.saver).ifEmpty { s.chooseColor }
        SettingsPage.DynamicWallpaper -> s.dynamicWallpaper
        SettingsPage.Clock -> s.clock
        SettingsPage.General -> s.general
    }

    fun reset() {
        backStack.clear()
        page = SettingsPage.Root
        slideDir = 1
        index = firstFocusableIndex(items(SettingsPage.Root))
        nudge = DirEvent.None
        clickNonce = 0
        confirmNonce = 0
    }

    fun items(forPage: SettingsPage = page): List<SettingsItem> {
        val s = stringsFor(prefs.language)
        return when (forPage) {
            SettingsPage.Root -> buildRoot(s)
            SettingsPage.Home -> buildHome(s)
            SettingsPage.Wallpaper -> buildWallpaper(s)
            SettingsPage.ScreenSaver -> buildScreenSaver(s)
            SettingsPage.SaverStyle -> buildSaverStyle(s)
            SettingsPage.SaverColor -> buildSaverColor(s)
            SettingsPage.DynamicWallpaper -> buildDynamicWallpaper(s)
            SettingsPage.Clock -> buildClock(s)
            SettingsPage.General -> buildGeneral(s)
        }
    }

    fun clampedIndex(list: List<SettingsItem>): Int {
        if (list.isEmpty()) return 0
        val clamped = index.coerceIn(0, list.lastIndex)
        if (list[clamped].isFocusable()) return clamped
        for (i in clamped..list.lastIndex) if (list[i].isFocusable()) return i
        for (i in clamped - 1 downTo 0) if (list[i].isFocusable()) return i
        return 0
    }

    fun activePreview(list: List<SettingsItem>): PreviewInfo? =
        list.getOrNull(clampedIndex(list))?.previewInfo()

    fun move(d: Dir) {
        val list = items()
        val cur = clampedIndex(list)
        if (cur != index) index = cur
        when (d) {
            Dir.Up -> {
                val next = (cur - 1 downTo 0).firstOrNull { list[it].isFocusable() }
                if (next != null) {
                    index = next
                    actions.tick()
                }
            }
            Dir.Down -> {
                val next = (cur + 1..list.lastIndex).firstOrNull { list[it].isFocusable() }
                if (next != null) {
                    index = next
                    actions.tick()
                }
            }
            Dir.Right -> when (val item = list.getOrNull(cur)) {
                is SettingsItem.Toggle -> {
                    item.onChange(1)
                    index = clampedIndex(items())
                    nudge = DirEvent(Dir.Right, ++nonce)
                    confirmNonce++
                    actions.tick()
                }
                is SettingsItem.Nav -> {
                    actions.tick()
                    item.onOpen()
                }
                else -> Unit
            }
            Dir.Left -> when (val item = list.getOrNull(cur)) {
                is SettingsItem.Toggle -> {
                    item.onChange(-1)
                    index = clampedIndex(items())
                    nudge = DirEvent(Dir.Left, ++nonce)
                    confirmNonce++
                    actions.tick()
                }
                else -> if (canGoBack) {
                    pop()
                    actions.tick()
                }
            }
            Dir.None -> Unit
        }
    }

    fun select() {
        val list = items()
        val cur = clampedIndex(list)
        val item = list.getOrNull(cur) ?: return
        actions.select()
        clickNonce++
        when (item) {
            is SettingsItem.Section -> Unit
            is SettingsItem.Action -> item.onSelect()
            is SettingsItem.Nav -> item.onOpen()
            is SettingsItem.Choice -> {
                item.onSelect()
                confirmNonce++
            }
            is SettingsItem.Toggle -> {
                item.onChange(1)
                index = clampedIndex(items())
                nudge = DirEvent(Dir.Right, ++nonce)
                confirmNonce++
            }
        }
    }

    /** Returns true if a sub-page was popped, false when already at Root (so Settings closes). */
    fun back(): Boolean {
        if (!canGoBack) return false
        pop()
        return true
    }

    private fun push(target: SettingsPage) {
        backStack.add(StackFrame(page, clampedIndex(items())))
        slideDir = 1
        page = target
        val targetItems = items(target)
        index = defaultFocusIndex(target, targetItems)
        nudge = DirEvent.None
    }

    private fun pop() {
        val prev = backStack.removeAt(backStack.lastIndex)
        slideDir = -1
        page = prev.page
        val prevItems = items(prev.page)
        index = prev.index.coerceIn(0, (prevItems.size - 1).coerceAtLeast(0))
        index = clampedIndex(prevItems)
        nudge = DirEvent.None
    }

    private fun defaultFocusIndex(target: SettingsPage, list: List<SettingsItem>): Int {
        val preferredKey = when (target) {
            SettingsPage.Home -> "home:${prefs.homeStyle}"
            SettingsPage.Wallpaper -> "wp:${prefs.wallpaper}"
            SettingsPage.SaverStyle -> "saver:${prefs.saver}"
            SettingsPage.SaverColor -> "color:${SaverColors.current(prefs, prefs.saver)}"
            SettingsPage.DynamicWallpaper -> "dyn:${prefs.dynamicWallpaper}"
            else -> null
        }
        if (preferredKey != null) {
            val found = list.indexOfFirst { it.key == preferredKey }
            if (found >= 0) return found
        }
        return firstFocusableIndex(list)
    }

    private fun firstFocusableIndex(list: List<SettingsItem>): Int =
        list.indexOfFirst { it.isFocusable() }.coerceAtLeast(0)

    fun saveState(out: Bundle) {
        out.putStringArrayList(STATE_STACK_PAGES, ArrayList(backStack.map { it.page.name }))
        out.putIntArray(STATE_STACK_INDICES, backStack.map { it.index }.toIntArray())
        out.putString(STATE_PAGE, page.name)
        out.putInt(STATE_INDEX, clampedIndex(items()))
    }

    fun restoreState(saved: Bundle) {
        backStack.clear()
        val stackPages = saved.getStringArrayList(STATE_STACK_PAGES).orEmpty()
        val stackIndices = saved.getIntArray(STATE_STACK_INDICES) ?: IntArray(0)
        for (i in stackPages.indices) {
            val p = runCatching { SettingsPage.valueOf(stackPages[i]) }.getOrNull() ?: continue
            val idx = stackIndices.getOrElse(i) { 0 }
            backStack.add(StackFrame(p, idx))
        }
        val restoredPage = saved.getString(STATE_PAGE)?.let {
            runCatching { SettingsPage.valueOf(it) }.getOrNull()
        } ?: SettingsPage.Root
        page = restoredPage
        index = saved.getInt(STATE_INDEX, 0)
        index = clampedIndex(items(restoredPage))
    }

    // region page builders

    private fun buildRoot(s: Strings): List<SettingsItem> {
        val wpName = WALLPAPERS.firstOrNull { it.id == prefs.wallpaper }?.name ?: WALLPAPERS[0].name
        val saverName = s.savers[prefs.saver] ?: prefs.saver
        val faceName = s.clockFaces[prefs.saverClockFace] ?: prefs.saverClockFace
        val materialName = if (prefs.saverClockMaterial == "solid") s.clockSolid else s.clockGlass
        val clockSummary = if (prefs.saverClock == "off") s.off else "$faceName · $materialName"
        val homeSummary = if (prefs.homeStyle == "clock") s.homeClock else s.homeTvos
        val langLabel = if (prefs.language == "en") "English" else "Македонски"
        val activeColor = SaverColors.current(prefs, prefs.saver)

        return listOf(
            SettingsItem.Section("sec_app", s.sectionAppearance),
            SettingsItem.Nav(
                key = "root_home",
                title = s.home,
                value = homeSummary,
                glyph = Glyph.Television,
                badgeColor = BadgeBlue,
                preview = PreviewInfo(
                    target = PreviewTarget.Home(prefs.homeStyle, prefs.clockStyle, prefs.wallpaper),
                    title = s.home,
                    subtitle = if (prefs.homeStyle == "clock") s.descHomeClock else s.descHomeTvos,
                    isActive = true,
                    keyHint = s.settingsHintRoot,
                ),
                onOpen = { push(SettingsPage.Home) },
            ),
            SettingsItem.Nav(
                key = "root_wp",
                title = s.wallpaper,
                value = wpName,
                glyph = Glyph.Screensaver,
                badgeColor = BadgeCyan,
                preview = PreviewInfo(
                    target = PreviewTarget.Wallpaper(prefs.wallpaper),
                    title = wpName,
                    subtitle = s.descWallpaper,
                    isActive = true,
                    keyHint = s.settingsHintRoot,
                ),
                onOpen = { push(SettingsPage.Wallpaper) },
            ),
            SettingsItem.Section("sec_saver", s.sectionSaver),
            SettingsItem.Nav(
                key = "root_saver",
                title = s.screensaver,
                value = saverName,
                glyph = Glyph.Sparkles,
                badgeColor = BadgeIndigo,
                preview = PreviewInfo(
                    target = saverPreviewTarget(prefs.saver, activeColor),
                    title = saverName,
                    subtitle = s.saverDescriptions[prefs.saver],
                    isActive = true,
                    saverModeForSwatches = prefs.saver.takeIf { SaverColors.hasColors(it) },
                    activeColorId = activeColor.takeIf { SaverColors.hasColors(prefs.saver) },
                    keyHint = s.settingsHintRoot,
                ),
                onOpen = { push(SettingsPage.ScreenSaver) },
            ),
            SettingsItem.Nav(
                key = "root_clock",
                title = s.clock,
                value = clockSummary,
                glyph = Glyph.Clock,
                badgeColor = BadgeAmber,
                preview = PreviewInfo(
                    target = clockPreviewTarget(prefs.saverClock, prefs.saverClockFace, prefs.saverClockMaterial),
                    title = if (prefs.saverClock == "off") s.off else faceName,
                    subtitle = s.clockFaceDescriptions[prefs.saverClockFace] ?: s.descClockOverlayNote,
                    isActive = true,
                    keyHint = s.settingsHintRoot,
                ),
                onOpen = { push(SettingsPage.Clock) },
            ),
            SettingsItem.Section("sec_sys", s.sectionSystem),
            SettingsItem.Nav(
                key = "root_gen",
                title = s.general,
                value = langLabel,
                glyph = Glyph.Sliders,
                badgeColor = BadgeGray,
                preview = PreviewInfo(
                    target = PreviewTarget.General(prefs.sounds, prefs.language, prefs.wallpaper),
                    title = s.general,
                    subtitle = s.descGeneral,
                    keyHint = s.settingsHintRoot,
                ),
                onOpen = { push(SettingsPage.General) },
            ),
            SettingsItem.Nav(
                key = "root_android",
                title = s.systemSettings,
                value = null,
                glyph = Glyph.Gear,
                badgeColor = BadgeSlate,
                preview = PreviewInfo(
                    target = PreviewTarget.AndroidSettings,
                    title = s.systemSettings,
                    subtitle = s.descAndroidSettings,
                    keyHint = s.settingsHintRoot,
                ),
                onOpen = { actions.openAndroidSettings() },
            ),
        )
    }

    private fun buildHome(s: Strings): List<SettingsItem> = buildList {
        add(SettingsItem.Section("sec_layout", s.sectionStyle))
        add(
            SettingsItem.Choice(
                key = "home:tvos",
                title = s.homeTvos,
                selected = prefs.homeStyle != "clock",
                preview = PreviewInfo(
                    target = PreviewTarget.Home("tvos", prefs.clockStyle, prefs.wallpaper),
                    title = s.homeTvos,
                    subtitle = s.descHomeTvos,
                    isActive = prefs.homeStyle != "clock",
                    keyHint = s.settingsHintSelect,
                ),
                onSelect = { prefs.homeStyle = "tvos" },
            ),
        )
        add(
            SettingsItem.Choice(
                key = "home:clock",
                title = s.homeClock,
                selected = prefs.homeStyle == "clock",
                preview = PreviewInfo(
                    target = PreviewTarget.Home("clock", prefs.clockStyle, prefs.wallpaper),
                    title = s.homeClock,
                    subtitle = s.descHomeClock,
                    isActive = prefs.homeStyle == "clock",
                    keyHint = s.settingsHintSelect,
                ),
                onSelect = { prefs.homeStyle = "clock" },
            ),
        )
        if (prefs.homeStyle == "clock") {
            add(SettingsItem.Section("sec_home_clock", s.clock))
            add(
                SettingsItem.Choice(
                    key = "hclock:glass",
                    title = s.clockGlass,
                    selected = prefs.clockStyle == "glass",
                    preview = PreviewInfo(
                        target = PreviewTarget.Home("clock", "glass", prefs.wallpaper),
                        title = "${s.clock} · ${s.clockGlass}",
                        subtitle = s.descClockOverlayNote,
                        isActive = prefs.clockStyle == "glass",
                        keyHint = s.settingsHintSelect,
                    ),
                    onSelect = { prefs.clockStyle = "glass" },
                ),
            )
            add(
                SettingsItem.Choice(
                    key = "hclock:solid",
                    title = s.clockSolid,
                    selected = prefs.clockStyle == "solid",
                    preview = PreviewInfo(
                        target = PreviewTarget.Home("clock", "solid", prefs.wallpaper),
                        title = "${s.clock} · ${s.clockSolid}",
                        subtitle = s.descHomeClock,
                        isActive = prefs.clockStyle == "solid",
                        keyHint = s.settingsHintSelect,
                    ),
                    onSelect = { prefs.clockStyle = "solid" },
                ),
            )
        }
    }

    private fun buildWallpaper(s: Strings): List<SettingsItem> = buildList {
        add(SettingsItem.Section("sec_wp", s.sectionChoose))
        for (wp in WALLPAPERS) {
            val active = prefs.wallpaper == wp.id
            add(
                SettingsItem.Choice(
                    key = "wp:${wp.id}",
                    title = wp.name,
                    selected = active,
                    gradient = wallpaperGradient(wp.id),
                    preview = PreviewInfo(
                        target = PreviewTarget.Wallpaper(wp.id),
                        title = wp.name,
                        subtitle = s.descWallpaper,
                        isActive = active,
                        keyHint = s.settingsHintSelect,
                    ),
                    onSelect = { prefs.wallpaper = wp.id },
                ),
            )
        }
    }

    private fun buildScreenSaver(s: Strings): List<SettingsItem> {
        val saverName = s.savers[prefs.saver] ?: prefs.saver
        val activeColor = SaverColors.current(prefs, prefs.saver)
        val hasColors = SaverColors.hasColors(prefs.saver)
        val dynamic = GlassApp.instance.dynamic.list.orEmpty()
        val dynName = dynamic.firstOrNull { it.id == prefs.dynamicWallpaper }?.name ?: s.allInTurn
        val idleLabel = if (prefs.idleMinutes == 0) s.never else "${prefs.idleMinutes} ${s.minutes}"
        val qualityLabel = if (prefs.aerialQuality == "uhd") "4K" else "1080p"

        return buildList {
            add(
                SettingsItem.Action(
                    key = "act_saver_preview",
                    title = s.fullScreenPreview,
                    glyph = Glyph.Eye,
                    preview = PreviewInfo(
                        target = saverPreviewTarget(prefs.saver, activeColor),
                        title = saverName,
                        subtitle = s.saverDescriptions[prefs.saver],
                        isActive = true,
                        saverModeForSwatches = prefs.saver.takeIf { hasColors },
                        activeColorId = activeColor.takeIf { hasColors },
                        keyHint = s.settingsHintPreview,
                    ),
                    onSelect = { actions.startScreensaver(preview = true) },
                ),
            )
            add(SettingsItem.Section("sec_saver_opts", s.sectionOptions))
            add(
                SettingsItem.Nav(
                    key = "nav_saver_style",
                    title = s.saverStyle,
                    value = saverName,
                    swatch = if (hasColors) SaverColors.swatch(prefs.saver, activeColor) else null,
                    preview = PreviewInfo(
                        target = saverPreviewTarget(prefs.saver, activeColor),
                        title = saverName,
                        subtitle = s.saverDescriptions[prefs.saver],
                        isActive = true,
                        saverModeForSwatches = prefs.saver.takeIf { hasColors },
                        activeColorId = activeColor.takeIf { hasColors },
                        keyHint = s.settingsHintRoot,
                    ),
                    onOpen = { push(SettingsPage.SaverStyle) },
                ),
            )
            if (hasColors) {
                add(
                    SettingsItem.Nav(
                        key = "nav_saver_color",
                        title = s.lightColor,
                        value = SaverColors.label(s, prefs.saver, activeColor),
                        swatch = SaverColors.swatch(prefs.saver, activeColor),
                        preview = PreviewInfo(
                            target = saverPreviewTarget(prefs.saver, activeColor),
                            title = SaverColors.label(s, prefs.saver, activeColor),
                            subtitle = s.descSaverColor,
                            isActive = true,
                            saverModeForSwatches = prefs.saver,
                            activeColorId = activeColor,
                            keyHint = s.settingsHintRoot,
                        ),
                        onOpen = { push(SettingsPage.SaverColor) },
                    ),
                )
            }
            if (prefs.saver == "dynamic" && dynamic.isNotEmpty()) {
                add(
                    SettingsItem.Nav(
                        key = "nav_dynamic",
                        title = s.dynamicWallpaper,
                        value = dynName,
                        preview = PreviewInfo(
                            target = saverPreviewTarget("dynamic", ""),
                            title = dynName,
                            subtitle = s.descDynamic,
                            isActive = true,
                            keyHint = s.settingsHintRoot,
                        ),
                        onOpen = { push(SettingsPage.DynamicWallpaper) },
                    ),
                )
            }
            if (prefs.saver == "aerial") {
                add(
                    SettingsItem.Toggle(
                        key = "tog_quality",
                        title = s.quality,
                        value = qualityLabel,
                        preview = PreviewInfo(
                            target = saverPreviewTarget("aerial", ""),
                            title = "${s.quality} · $qualityLabel",
                            subtitle = s.descQuality,
                            isActive = true,
                            keyHint = s.settingsHintAdjust,
                        ),
                        onChange = { d -> prefs.aerialQuality = cycle(listOf("hd", "uhd"), prefs.aerialQuality, d) },
                    ),
                )
            }
            add(
                SettingsItem.Toggle(
                    key = "tog_idle",
                    title = s.startAfter,
                    value = idleLabel,
                    preview = PreviewInfo(
                        target = saverPreviewTarget(prefs.saver, activeColor),
                        title = "${s.startAfter} · $idleLabel",
                        subtitle = s.descStartAfter,
                        isActive = true,
                        keyHint = s.settingsHintAdjust,
                    ),
                    onChange = { d -> prefs.idleMinutes = cycle(IDLE_MINUTES, prefs.idleMinutes, d) },
                ),
            )
        }
    }

    private fun buildSaverStyle(s: Strings): List<SettingsItem> = buildList {
        val activeColor = SaverColors.current(prefs, prefs.saver)
        add(
            SettingsItem.Action(
                key = "act_style_preview",
                title = s.fullScreenPreview,
                glyph = Glyph.Eye,
                preview = PreviewInfo(
                    target = saverPreviewTarget(prefs.saver, activeColor),
                    title = s.savers[prefs.saver] ?: prefs.saver,
                    subtitle = s.saverDescriptions[prefs.saver],
                    isActive = true,
                    saverModeForSwatches = prefs.saver.takeIf { SaverColors.hasColors(it) },
                    activeColorId = activeColor.takeIf { SaverColors.hasColors(prefs.saver) },
                    keyHint = s.settingsHintPreview,
                ),
                onSelect = { actions.startScreensaver(preview = true) },
            ),
        )
        add(SettingsItem.Section("sec_choose_saver", s.sectionChoose))
        for (id in SAVERS) {
            val active = prefs.saver == id
            val colorForSaver = SaverColors.current(prefs, id)
            val hasColors = SaverColors.hasColors(id)
            add(
                SettingsItem.Choice(
                    key = "saver:$id",
                    title = s.savers[id] ?: id,
                    selected = active,
                    swatch = null,
                    preview = PreviewInfo(
                        target = saverPreviewTarget(id, colorForSaver),
                        title = s.savers[id] ?: id,
                        subtitle = s.saverDescriptions[id],
                        isActive = active,
                        saverModeForSwatches = id.takeIf { hasColors },
                        activeColorId = colorForSaver.takeIf { hasColors },
                        keyHint = s.settingsHintSelect,
                    ),
                    onSelect = { prefs.saver = id },
                ),
            )
        }
    }

    private fun buildSaverColor(s: Strings): List<SettingsItem> = buildList {
        val mode = prefs.saver
        val ids = SaverColors.ids(mode)
        val current = SaverColors.current(prefs, mode)
        add(
            SettingsItem.Action(
                key = "act_color_preview",
                title = s.fullScreenPreview,
                glyph = Glyph.Eye,
                preview = PreviewInfo(
                    target = saverPreviewTarget(mode, current),
                    title = SaverColors.label(s, mode, current),
                    subtitle = s.descSaverColor,
                    isActive = true,
                    saverModeForSwatches = mode,
                    activeColorId = current,
                    keyHint = s.settingsHintPreview,
                ),
                onSelect = { actions.startScreensaver(preview = false, colorPicker = true) },
            ),
        )
        add(SettingsItem.Section("sec_choose_color", s.sectionChoose))
        for (cid in ids) {
            val active = current == cid
            val label = SaverColors.label(s, mode, cid)
            add(
                SettingsItem.Choice(
                    key = "color:$cid",
                    title = label,
                    selected = active,
                    swatch = SaverColors.swatch(mode, cid),
                    preview = PreviewInfo(
                        target = saverPreviewTarget(mode, cid),
                        title = label,
                        subtitle = s.saverDescriptions[mode],
                        isActive = active,
                        saverModeForSwatches = mode,
                        activeColorId = cid,
                        keyHint = s.settingsHintSelect,
                    ),
                    onSelect = { SaverColors.save(prefs, mode, cid) },
                ),
            )
        }
    }

    private fun buildDynamicWallpaper(s: Strings): List<SettingsItem> = buildList {
        val dynamic = GlassApp.instance.dynamic.list.orEmpty()
        add(SettingsItem.Section("sec_dyn", s.sectionChoose))
        val allActive = prefs.dynamicWallpaper == DYNAMIC_ALL
        add(
            SettingsItem.Choice(
                key = "dyn:$DYNAMIC_ALL",
                title = s.allInTurn,
                selected = allActive,
                preview = PreviewInfo(
                    target = saverPreviewTarget("dynamic", "", dynamicOverride = DYNAMIC_ALL),
                    title = s.allInTurn,
                    subtitle = s.descDynamic,
                    isActive = allActive,
                    keyHint = s.settingsHintSelect,
                ),
                onSelect = { prefs.dynamicWallpaper = DYNAMIC_ALL },
            ),
        )
        for (wp in dynamic) {
            val active = prefs.dynamicWallpaper == wp.id
            add(
                SettingsItem.Choice(
                    key = "dyn:${wp.id}",
                    title = wp.name,
                    selected = active,
                    preview = PreviewInfo(
                        target = saverPreviewTarget("dynamic", "", dynamicOverride = wp.id),
                        title = wp.name,
                        subtitle = s.descDynamic,
                        isActive = active,
                        keyHint = s.settingsHintSelect,
                    ),
                    onSelect = { prefs.dynamicWallpaper = wp.id },
                ),
            )
        }
    }

    private fun buildClock(s: Strings): List<SettingsItem> = buildList {
        val sizeLabel = when (prefs.saverClock) {
            "small" -> s.clockSmall
            "off" -> s.off
            else -> s.clockBig
        }
        val materialLabel = if (prefs.saverClockMaterial == "solid") s.clockSolid else s.clockGlass
        val faceName = s.clockFaces[prefs.saverClockFace] ?: prefs.saverClockFace

        add(
            SettingsItem.Action(
                key = "act_clock_preview",
                title = s.fullScreenPreview,
                glyph = Glyph.Eye,
                preview = PreviewInfo(
                    target = clockPreviewTarget(prefs.saverClock, prefs.saverClockFace, prefs.saverClockMaterial),
                    title = if (prefs.saverClock == "off") s.off else "$faceName · $materialLabel",
                    subtitle = s.descClockOverlayNote,
                    isActive = true,
                    keyHint = s.settingsHintPreview,
                ),
                onSelect = { actions.startScreensaver(clockPreview = true) },
            ),
        )
        add(SettingsItem.Section("sec_clock_disp", s.sectionDisplay))
        add(
            SettingsItem.Toggle(
                key = "tog_clock_size",
                title = s.clockDisplay,
                value = sizeLabel,
                preview = PreviewInfo(
                    target = clockPreviewTarget(prefs.saverClock, prefs.saverClockFace, prefs.saverClockMaterial),
                    title = "${s.clockDisplay} · $sizeLabel",
                    subtitle = s.descClockOverlayNote,
                    isActive = true,
                    keyHint = s.settingsHintAdjust,
                ),
                onChange = { d -> prefs.saverClock = cycle(listOf("big", "small", "off"), prefs.saverClock, d) },
            ),
        )
        if (prefs.saverClock != "off") {
            add(
                SettingsItem.Toggle(
                    key = "tog_clock_mat",
                    title = s.clockMaterialShort,
                    value = materialLabel,
                    preview = PreviewInfo(
                        target = clockPreviewTarget(prefs.saverClock, prefs.saverClockFace, prefs.saverClockMaterial),
                        title = "$faceName · $materialLabel",
                        subtitle = s.descClockOverlayNote,
                        isActive = true,
                        keyHint = s.settingsHintAdjust,
                    ),
                    onChange = { d -> prefs.saverClockMaterial = cycle(SaverClockMaterial.IDS, prefs.saverClockMaterial, d) },
                ),
            )
            add(SettingsItem.Section("sec_clock_face", s.saverClockFace.uppercase(s.locale)))
            for (face in SaverClockFace.entries) {
                val active = prefs.saverClockFace == face.id
                val label = s.clockFaces[face.id] ?: face.id
                add(
                    SettingsItem.Choice(
                        key = "face:${face.id}",
                        title = label,
                        selected = active,
                        preview = PreviewInfo(
                            target = clockPreviewTarget(prefs.saverClock, face.id, prefs.saverClockMaterial),
                            title = "$label · $materialLabel",
                            subtitle = s.clockFaceDescriptions[face.id] ?: s.descClockOverlayNote,
                            isActive = active,
                            keyHint = s.settingsHintSelect,
                        ),
                        onSelect = { prefs.saverClockFace = face.id },
                    ),
                )
            }
        }
    }

    private fun buildGeneral(s: Strings): List<SettingsItem> = listOf(
        SettingsItem.Section("sec_gen", s.general),
        SettingsItem.Toggle(
            key = "tog_sounds",
            title = s.sounds,
            value = if (prefs.sounds) s.on else s.off,
            preview = PreviewInfo(
                target = PreviewTarget.General(prefs.sounds, prefs.language, prefs.wallpaper),
                title = "${s.sounds} · ${if (prefs.sounds) s.on else s.off}",
                subtitle = s.descSounds,
                isActive = true,
                keyHint = s.settingsHintAdjust,
            ),
            onChange = { prefs.sounds = !prefs.sounds },
        ),
        SettingsItem.Toggle(
            key = "tog_lang",
            title = s.language,
            value = if (prefs.language == "en") "English" else "Македонски",
            preview = PreviewInfo(
                target = PreviewTarget.General(prefs.sounds, prefs.language, prefs.wallpaper),
                title = if (prefs.language == "en") "English" else "Македонски",
                subtitle = s.descLanguage,
                isActive = true,
                keyHint = s.settingsHintAdjust,
            ),
            onChange = { d -> prefs.language = cycle(listOf("mk", "en"), prefs.language, d) },
        ),
    )

    private fun saverPreviewTarget(
        mode: String,
        color: String,
        dynamicOverride: String = prefs.dynamicWallpaper,
    ) = PreviewTarget.Saver(
        mode = mode,
        color = color,
        clock = prefs.saverClock,
        face = prefs.saverClockFace,
        material = prefs.saverClockMaterial,
        dynamicId = dynamicOverride,
        quality = prefs.aerialQuality,
    )

    private fun clockPreviewTarget(clock: String, face: String, material: String) = PreviewTarget.Clock(
        clock = clock,
        face = face,
        material = material,
        saverMode = prefs.saver,
    )

    private fun <T> cycle(values: List<T>, current: T, delta: Int): T {
        val i = values.indexOf(current).coerceAtLeast(0)
        return values[((i + delta) % values.size + values.size) % values.size]
    }

    // endregion

    private companion object {
        const val STATE_STACK_PAGES = "settingsStackPages"
        const val STATE_STACK_INDICES = "settingsStackIndices"
        const val STATE_PAGE = "settingsPage"
        const val STATE_INDEX = "settingsIndex"
    }
}
