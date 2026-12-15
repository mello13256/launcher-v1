package com.hexa.core.model

import kotlinx.serialization.Serializable

/** Number of regular hives in the default composition (ids 0..14). */
const val REGULAR_HIVE_COUNT = 15

/** Id of the hive placed in the middle of the default composition (a little larger than the others). */
const val CENTER_HIVE_ID = 15

/** Hives in the default composition (15 regular + centre). Users can add and delete hives freely. */
const val TOTAL_HIVES = 16

/** Upper bound for the number of hives, to keep the home screen fast. */
const val MAX_HIVES = 60

/** Slot of the centre in the version 1 presets (still read when migrating old files). */
const val CENTER_SLOT = 0

/**
 * 1: hives in fixed preset slots. 2: hives anywhere on a free hexagonal grid ([HiveConfig.q],
 * [HiveConfig.r]); version 1 files are migrated when read. 3: hives never overlap (larger hives
 * push their neighbours away), optional free-hand positions and groups; older files are settled
 * when read.
 */
const val CONFIG_VERSION = 3

/**
 * The full, persisted launcher configuration. Everything the user can customise lives here,
 * so a single atomic write keeps the configuration consistent.
 */
@Serializable
data class LauncherConfig(
    val version: Int = CONFIG_VERSION,
    val hives: List<HiveConfig> = DefaultConfig.hives(),
    val layout: LayoutConfig = LayoutConfig(),
    val combos: List<ComboConfig> = emptyList(),
    val comboSettings: ComboSettings = ComboSettings(),
    val search: SearchSettings = SearchSettings(),
    val music: MusicSettings = MusicSettings(),
    val animation: AnimationSettings = AnimationSettings(),
    val interaction: InteractionSettings = InteractionSettings(),
    val background: BackgroundConfig = BackgroundConfig(),
    val widgets: List<WidgetConfig> = emptyList(),
    val widgetStyle: WidgetStyle = WidgetStyle(),
) {
    fun hive(id: Int): HiveConfig = hives.first { it.id == id }

    fun hiveOrNull(id: Int): HiveConfig? = hives.firstOrNull { it.id == id }

    /** The hive occupying grid cell ([q], [r]), if any. */
    fun hiveAt(q: Int, r: Int): HiveConfig? = hives.firstOrNull { it.q == q && it.r == r }

    fun combo(id: String): ComboConfig? = combos.firstOrNull { it.id == id }

    fun withHive(id: Int, transform: (HiveConfig) -> HiveConfig): LauncherConfig =
        copy(hives = hives.map { if (it.id == id) transform(it) else it })
}

@Serializable
enum class HiveVisual {
    /** Coloured hexagon with the original app icon. */
    ICON,

    /** Custom image filling the hexagon, no icon. */
    IMAGE,

    /** Custom image with the app icon on top. */
    IMAGE_WITH_ICON,

    /** Plain colour, no icon or image (recognised by colour/position only). */
    COLOR,

    /** Coloured hexagon with one of the launcher's own symbols ([HiveConfig.symbol]). */
    SYMBOL,
}

@Serializable
enum class ImageFit { COVER, CONTAIN, STRETCH }

/**
 * A custom image stored in the launcher's private storage. [path] is a file name relative to the
 * launcher image directory, never a content URI, so it survives reboots without URI grants.
 */
@Serializable
data class ImageConfig(
    val path: String,
    val fit: ImageFit = ImageFit.COVER,
    /** Extra zoom applied after fitting, 1..4. */
    val zoom: Float = 1f,
    /** Horizontal focus point, -1 (left) .. 1 (right). */
    val offsetX: Float = 0f,
    /** Vertical focus point, -1 (top) .. 1 (bottom). */
    val offsetY: Float = 0f,
)

@Serializable
data class HiveConfig(
    val id: Int,
    /** Version 1 preset slot. Only read when migrating; -1 in version 2 files. */
    val slot: Int = -1,
    /**
     * Axial coordinates of the hive's cell on the home grid (pointy-top hexagons; q grows to the
     * right, r downwards; (0, 0) is the middle of the home screen). Null only before migration.
     */
    val q: Int? = null,
    val r: Int? = null,
    val tapAction: LauncherAction = LauncherAction.None,
    val longPressAction: LauncherAction = LauncherAction.None,
    /** ARGB colour of the hexagon fill. Alpha is controlled separately by [opacity]. */
    val color: Long = 0xFF2B2F45,
    /** Opacity of the fill (colour and image), 0..1. Icons stay opaque for legibility. */
    val opacity: Float = 0.85f,
    val visual: HiveVisual = HiveVisual.ICON,
    val image: ImageConfig? = null,
    /** Icon size relative to the hexagon, 0.3..0.9. */
    val iconScale: Float = 0.56f,
    /** Hexagon size relative to its cell, 0.5..1.8. Larger hives push their neighbours away. */
    val sizeScale: Float = 1f,
    /** Outline width in dp, 0 disables it. */
    val outlineWidth: Float = 0f,
    val outlineColor: Long = 0xFFFFFFFF,
    /** Optional small caption; off by default because hives are recognised visually. */
    val showLabel: Boolean = false,
    /**
     * Free-hand position (centre, in cell radii from the middle of the field). Used when
     * [LayoutConfig.freeHand] is on; [q]/[r] then hold the nearest cell.
     */
    val fx: Float? = null,
    val fy: Float? = null,
    /** Hives with the same group id move together. Null: not grouped. */
    val group: Int? = null,
    /** Name of a built-in symbol, drawn when [visual] is [HiveVisual.SYMBOL]. */
    val symbol: String? = null,
)

@Serializable
enum class LayoutPreset { HONEYCOMB, TOWER, RING }

@Serializable
data class LayoutConfig(
    /** Version 1 preset; positions now live in each hive. Kept to migrate old files. */
    val preset: LayoutPreset = LayoutPreset.HONEYCOMB,
    /** Gap between hexagons relative to the hexagon radius, 0..0.3. */
    val gap: Float = 0.07f,
    /** Version 1 size of the centre hive (now each hive has its own size). Kept to migrate old files. */
    val centerScale: Float = 1.2f,
    /** Corner rounding relative to the radius, 0..0.35. */
    val cornerRadius: Float = 0.14f,
    /** User scale applied after fitting to the screen, 0.6..1. */
    val scale: Float = 1f,
    /** Vertical placement of the composition in the free space, -1 (top) .. 1 (bottom). */
    val verticalBias: Float = 0f,
    /** Maximum hexagon radius in dp, prevents giant hexagons on tablets. */
    val maxRadiusDp: Float = 72f,
    /**
     * Size of one grid cell (hexagon radius including its share of the gap) in dp. The whole
     * composition shrinks automatically when it would not fit the screen.
     */
    val cellDp: Float = 44f,
    /**
     * Free-hand placement: no grid; hives go anywhere, never overlap, and snap to each other's
     * edges when dropped close by.
     */
    val freeHand: Boolean = false,
)

@Serializable
enum class ComboInput {
    /** Separate taps within the time window. */
    TAPS,

    /** Sliding the finger across hives without lifting it. Single taps never wait. */
    SWIPE,
    BOTH,
}

@Serializable
data class ComboConfig(
    val id: String,
    /** Hive ids in the order they were defined. May contain repeats (e.g. a double tap). */
    val hives: List<Int>,
    /** When true the order of [hives] matters; otherwise any order matches. */
    val ordered: Boolean = false,
    val action: LauncherAction,
    val enabled: Boolean = true,
    val name: String = "",
)

@Serializable
data class ComboSettings(
    /** Maximum interval between taps of a combination, in ms. */
    val windowMs: Int = 300,
    val input: ComboInput = ComboInput.BOTH,
    val hapticFeedback: Boolean = true,
    /** Highlight hives already tapped while a combination is pending. */
    val showPending: Boolean = true,
) {
    companion object {
        const val MIN_WINDOW_MS = 100
        const val MAX_WINDOW_MS = 1000
        const val FAST_WINDOW_MS = 180
        const val BALANCED_WINDOW_MS = 300
        const val COMFORT_WINDOW_MS = 480
    }
}

@Serializable
enum class SearchPosition {
    BOTTOM,
    TOP,

    /** Anywhere: [SearchSettings.freeY] gives the vertical position. */
    FREE,
}

@Serializable
data class SearchSettings(
    val position: SearchPosition = SearchPosition.BOTTOM,
    val autoKeyboard: Boolean = true,
    /** The IME action key opens the first result. */
    val enterOpensFirst: Boolean = true,
    /** Open the app as soon as the query leaves exactly one result. */
    val autoLaunchSingle: Boolean = false,
    val showCombos: Boolean = true,
    val matchPackageName: Boolean = false,
    val rankByUsage: Boolean = true,
    val swipeUpOpensSearch: Boolean = true,
    val maxResults: Int = 12,
    /** False removes the search bar from the home screen (swipe up still opens search). */
    val barVisible: Boolean = true,
    /** Opacity of the bar, 0 (invisible, still tappable) .. 1. */
    val barOpacity: Float = 1f,
    /** Vertical position with [SearchPosition.FREE]: 0 top .. 1 bottom of the screen. */
    val freeY: Float = 0.9f,
)

@Serializable
enum class Corner { TOP_START, TOP_END, BOTTOM_START, BOTTOM_END }

@Serializable
enum class MusicTapAction { EXPAND, PLAY_PAUSE }

@Serializable
data class MusicSettings(
    /** Still in development: off by default. */
    val enabled: Boolean = false,
    val corner: Corner = Corner.TOP_END,
    val tapAction: MusicTapAction = MusicTapAction.EXPAND,
    val color: Long = 0xFF1E1B2E,
    val opacity: Float = 0.9f,
    /** App opened from the widget when nothing is playing. */
    val preferredPlayerKey: String? = null,
)

@Serializable
enum class LaunchAnimation { SYSTEM, REVEAL_FROM_HIVE, NONE }

@Serializable
data class AnimationSettings(
    val enabled: Boolean = true,
    /** Multiplier for UI animation durations, 0.5..1.5. */
    val speed: Float = 1f,
    val launchAnimation: LaunchAnimation = LaunchAnimation.REVEAL_FROM_HIVE,
    /** Hives glide to their new cell when moved, added or removed (never delays a touch). */
    val moves: Boolean = true,
    /** Cross-fades between settings tabs and edit-mode panels. */
    val transitions: Boolean = true,
    /** Soft glow on the selected hives in edit mode. */
    val selectionGlow: Boolean = true,
)

@Serializable
data class InteractionSettings(
    /**
     * Fire on finger-down instead of finger-up. Saves the tap duration, but disables long-press
     * actions on hives.
     */
    val triggerOnPress: Boolean = false,
    /** Long press on empty space enters edit mode. */
    val longPressEdits: Boolean = true,
    /** Blocks entering edit mode from the home screen (only from settings). */
    val lockLayout: Boolean = false,
    val haptics: Boolean = true,
    /**
     * How long a finger must stay down to count as a long press, in ms. Never shorter than the
     * system value: some phones report very short times, which turned plain taps into long presses.
     */
    val holdMs: Int = 600,
    /** Long press on a hive without its own long-press action opens the hive editor. */
    val hiveLongPressEdits: Boolean = false,
) {
    companion object {
        const val MIN_HOLD_MS = 400
        const val MAX_HOLD_MS = 1500
    }
}

@Serializable
enum class BackgroundMode { WALLPAPER, COLOR, IMAGE }

@Serializable
data class BackgroundConfig(
    val mode: BackgroundMode = BackgroundMode.WALLPAPER,
    val color: Long = 0xFF0E0F17,
    val image: ImageConfig? = null,
    /** Darkening over the background, 0..0.8, helps hive legibility. */
    val dim: Float = 0.15f,
)

/**
 * An Android widget placed on the home screen. The rectangle is in fractions of the home area
 * (0..1), so it adapts to rotation and other screen sizes.
 */
@Serializable
data class WidgetConfig(
    val id: String,
    /** AppWidgetHost id; only valid on the device that created it (re-added after a restore). */
    val appWidgetId: Int,
    /** Flattened ComponentName of the provider. */
    val provider: String,
    val label: String = "",
    val x: Float = 0.05f,
    val y: Float = 0.05f,
    val w: Float = 0.9f,
    val h: Float = 0.2f,
)

@Serializable
data class WidgetStyle(
    /** Blurred glass behind widgets. */
    val blur: Boolean = true,
    /** Blur strength in dp, 4..40. */
    val blurRadiusDp: Float = 18f,
    /** Tint of the glass, 0..1. */
    val glassOpacity: Float = 0.35f,
    val cornerDp: Float = 22f,
)
