package cleaninglady.core.designsystem

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/**
 * Every colour of the app for one theme. [LightPalette] holds the design spec's colours, [DarkPalette]
 * the design's dark mode ("Cleaning Lady — dark mode" artboards), [TerminalPalette] the terminal pages
 * ("— terminal"). Read through [ClColors].
 * [isTerminal]: the terminal look, which also squares corners ([corner]) and sets all text in mono.
 */
@Immutable
class ClPalette(
    val isDark: Boolean,
    val isTerminal: Boolean = false,
    val background: Color,
    val surface: Color,
    val surfaceSubtle: Color,
    val surfaceSubtleAlt: Color,
    val border: Color,
    val divider: Color,
    val borderStrong: Color,
    val text: Color,
    val textSecondary: Color,
    val textMuted: Color,
    val iconMuted: Color,
    val accent: Color,
    val accentDark: Color,
    val accentTint: Color,
    val accentTintLight: Color,
    val accentFill: Color,
    val accentFillHover: Color,
    val accentDisabled: Color,
    /** An accent outline: a checked box's, a chosen card's, the Accent button's. [accent] but in the terminal look. */
    val accentLine: Color,
    val onAccent: Color,
    val warning: Color,
    val warningDark: Color,
    val warningDot: Color,
    val warningTint: Color,
    val warningBorder: Color,
    val warningHover: Color,
    val duplicate: Color,
    val duplicateDark: Color,
    val duplicateText: Color,
    val duplicateTint: Color,
    val duplicateTintHover: Color,
    val duplicateBorder: Color,
    val duplicatePill: Color,
    val danger: Color,
    val dangerHover: Color,
    val dangerText: Color,
    val dangerTint: Color,
    val dangerTintStrong: Color,
    val dangerBorder: Color,
    val dangerRing: Color,
    val neutralPill: Color,
    val neutralTint: Color,
    val info: Color,
    val infoDark: Color,
    val infoTint: Color,
    val success: Color,
    val successText: Color,
    val successTint: Color,
    val successTintHover: Color,
    val hoverStrong: Color,
    val hoverOverlay: Color,
    val imageBackdrop: Color,
    val openRow: Color,
    val accentTintHover: Color,
    val switchOffHover: Color,
    val scrim: Color,
    val dialogScrim: Color,
    val scrollbar: Color,
    val scrollbarHover: Color,
    val filePage: Color,
)

val LightPalette = ClPalette(
    isDark = false,
    background = Color(0xFFF3F2EE),
    surface = Color(0xFFFFFFFF),
    surfaceSubtle = Color(0xFFF8F7F4),
    surfaceSubtleAlt = Color(0xFFFBFAF8),
    border = Color(0xFFE2E0D9),
    divider = Color(0xFFEFEDE7),
    borderStrong = Color(0xFFC9C6BC),
    text = Color(0xFF1B1A17),
    textSecondary = Color(0xFF5F5C54),
    textMuted = Color(0xFF3A3833),
    iconMuted = Color(0xFF8C887E),
    accent = Color(0xFF0F6B62),
    accentDark = Color(0xFF0A4F48),
    accentTint = Color(0xFFE3F0EE),
    accentTintLight = Color(0xFFF4FAF9),
    accentFill = Color(0xFF0F6B62),
    accentFillHover = Color(0xFF0A4F48),
    accentDisabled = Color(0xFF9DBFBA),
    accentLine = Color(0xFF0F6B62),
    onAccent = Color(0xFFFFFFFF),
    warning = Color(0xFF9A4A06),
    warningDark = Color(0xFF6E3504),
    warningDot = Color(0xFFC9822B),
    warningTint = Color(0xFFFBEEDC),
    warningBorder = Color(0xFFE9C48F),
    warningHover = Color(0xFFFFF8EE),
    duplicate = Color(0xFF8A5CC2),
    duplicateDark = Color(0xFF4A2275),
    duplicateText = Color(0xFF5B2E8C),
    duplicateTint = Color(0xFFF3ECFA),
    duplicateTintHover = Color(0xFFECE1F7),
    duplicateBorder = Color(0xFFC9B4E3),
    duplicatePill = Color(0xFF7A4BB0),
    danger = Color(0xFFB42318),
    dangerHover = Color(0xFF961D14),
    dangerText = Color(0xFFA1261B),
    dangerTint = Color(0xFFFDF3F2),
    dangerTintStrong = Color(0xFFFBE4E1),
    dangerBorder = Color(0xFFE8B7AC),
    dangerRing = Color(0xFFF6E1DC),
    neutralPill = Color(0xFFECEAE4),
    neutralTint = Color(0xFFEFEDE7),
    info = Color(0xFF2B5797),
    infoDark = Color(0xFF1F4E8C),
    infoTint = Color(0xFFE7EEF8),
    success = Color(0xFF5B8A1F),
    successText = Color(0xFF3F6212),
    successTint = Color(0xFFEAF2E3),
    successTintHover = Color(0xFFDDEBD2),
    hoverStrong = Color(0xFFEAE8E2),
    hoverOverlay = Color.Black.copy(alpha = 0.02f),
    imageBackdrop = Color(0xFFDAD7CF),
    openRow = Color(0xFFFCF8F2),
    accentTintHover = Color(0xFFD3E8E4),
    switchOffHover = Color(0xFFB3AFA4),
    scrim = Color(0xFF1B1A17).copy(alpha = 0.28f),
    dialogScrim = Color(0xFF1B1A17).copy(alpha = 0.32f),
    scrollbar = Color.Black.copy(alpha = 0.12f),
    scrollbarHover = Color.Black.copy(alpha = 0.5f),
    filePage = Color(0xFFFFFFFF),
)

/** The design's dark mode; colours it doesn't show are picked to sit between its neighbours. */
val DarkPalette = ClPalette(
    isDark = true,
    background = Color(0xFF141412),
    surface = Color(0xFF1E1D1B),
    surfaceSubtle = Color(0xFF1A1917),
    surfaceSubtleAlt = Color(0xFF1B1A18),
    border = Color(0xFF33312D),
    divider = Color(0xFF2A2926),
    borderStrong = Color(0xFF4A4741),
    text = Color(0xFFECEAE4),
    textSecondary = Color(0xFFA9A59B),
    textMuted = Color(0xFFCFCBC2),
    iconMuted = Color(0xFF8C887E),
    accent = Color(0xFF4FBFB0),
    accentDark = Color(0xFF7FD3C6),
    accentTint = Color(0xFF16302C),
    accentTintLight = Color(0xFF1A2624),
    accentFill = Color(0xFF16796E),
    accentFillHover = Color(0xFF1C8C80),
    accentDisabled = Color(0xFF2A4A46),
    accentLine = Color(0xFF4FBFB0),
    onAccent = Color(0xFFFFFFFF),
    warning = Color(0xFFE9A35A),
    warningDark = Color(0xFFF2C08A),
    warningDot = Color(0xFFC77A1A),
    warningTint = Color(0xFF3A2A16),
    warningBorder = Color(0xFF6B4B22),
    warningHover = Color(0xFF2E2416),
    duplicate = Color(0xFFA983DA),
    duplicateDark = Color(0xFFD8C2F2),
    duplicateText = Color(0xFFC3A6E8),
    duplicateTint = Color(0xFF2A2036),
    duplicateTintHover = Color(0xFF332844),
    duplicateBorder = Color(0xFF5A4675),
    duplicatePill = Color(0xFF7A4BB0),
    danger = Color(0xFFB42318),
    dangerHover = Color(0xFFC92E22),
    dangerText = Color(0xFFF08A7E),
    dangerTint = Color(0xFF33201E),
    dangerTintStrong = Color(0xFF3D2421),
    dangerBorder = Color(0xFF6B302A),
    dangerRing = Color(0xFF4A2420),
    neutralPill = Color(0xFF2A2926),
    neutralTint = Color(0xFF2A2926),
    info = Color(0xFF7FA6DE),
    infoDark = Color(0xFFA9C4EC),
    infoTint = Color(0xFF1D2836),
    success = Color(0xFF7FAE45),
    successText = Color(0xFFA6CF7A),
    successTint = Color(0xFF1F2A17),
    successTintHover = Color(0xFF26341C),
    hoverStrong = Color(0xFF2A2926),
    hoverOverlay = Color.White.copy(alpha = 0.03f),
    imageBackdrop = Color(0xFF2A2926),
    openRow = Color(0xFF221F1A),
    accentTintHover = Color(0xFF1E3A35),
    switchOffHover = Color(0xFF5A5750),
    scrim = Color.Black.copy(alpha = 0.5f),
    dialogScrim = Color.Black.copy(alpha = 0.55f),
    scrollbar = Color.White.copy(alpha = 0.16f),
    scrollbarHover = Color.White.copy(alpha = 0.45f),
    filePage = Color(0xFF2C2B27),
)

/**
 * The terminal pages: near-black glass, cyan text, square corners. Colours are the design's; where its
 * conversion left text unreadable (a red fill under light text, a dark focus ring) a shade from the same
 * page is used instead. Strong fills ([accentFill], [danger], [duplicatePill]) are light, under dark [onAccent].
 */
val TerminalPalette = ClPalette(
    isDark = true,
    isTerminal = true,
    background = Color(0xFF0E1314),
    surface = Color(0xFF090D0E),
    surfaceSubtle = Color(0xFF0C1011),
    surfaceSubtleAlt = Color(0xFF0B0F10),
    border = Color(0xFF1F3539),
    divider = Color(0xFF1A2C2F),
    borderStrong = Color(0xFF29474C),
    text = Color(0xFFCBDFE3),
    textSecondary = Color(0xFF8AB7C0),
    textMuted = Color(0xFFADCDD3),
    iconMuted = Color(0xFF5E9CA8),
    accent = Color(0xFF94E3F0),
    accentDark = Color(0xFF94E3F0),
    accentTint = Color(0xFF101516),
    accentTintLight = Color(0xFF0C1011),
    accentFill = Color(0xFF90D4DF),
    accentFillHover = Color(0xFFA4DEEA),
    accentDisabled = Color(0xFF2A737E),
    accentLine = Color(0xFF2A737E),
    onAccent = Color(0xFF08181C),
    warning = Color(0xFFF0BE94),
    warningDark = Color(0xFFF0BE94),
    warningDot = Color(0xFFE9C69A),
    warningTint = Color(0xFF281E10),
    warningBorder = Color(0xFF7E5C2A),
    warningHover = Color(0xFF0C1011),
    duplicate = Color(0xFFBFA3E0),
    duplicateDark = Color(0xFFC1A0E3),
    duplicateText = Color(0xFFC0A3E1),
    duplicateTint = Color(0xFF0D1212),
    duplicateTintHover = Color(0xFF0F1415),
    duplicateBorder = Color(0xFF502A7E),
    duplicatePill = Color(0xFFBFA3E0),
    danger = Color(0xFFF09A94),
    dangerHover = Color(0xFFF5B2AD),
    dangerText = Color(0xFFED9D96),
    dangerTint = Color(0xFF0C1011),
    dangerTintStrong = Color(0xFF281310),
    dangerBorder = Color(0xFF7E3A2A),
    dangerRing = Color(0xFF281510),
    neutralPill = Color(0xFF101617),
    neutralTint = Color(0xFF0F1516),
    info = Color(0xFFA0BBE4),
    infoDark = Color(0xFF9BBCE9),
    infoTint = Color(0xFF0E1314),
    success = Color(0xFFC7E99B),
    successText = Color(0xFFC7EC98),
    successTint = Color(0xFF0F1516),
    successTintHover = Color(0xFF131A1B),
    hoverStrong = Color(0xFF111718),
    hoverOverlay = Color(0xFF9FE3EE).copy(alpha = 0.04f),
    imageBackdrop = Color(0xFF161E1F),
    openRow = Color(0xFF0D1112),
    accentTintHover = Color(0xFF131A1B),
    switchOffHover = Color(0xFF212E30),
    scrim = Color.Black.copy(alpha = 0.42f),
    dialogScrim = Color.Black.copy(alpha = 0.48f),
    scrollbar = Color(0xFF9FE3EE).copy(alpha = 0.25f),
    scrollbarHover = Color(0xFF9FE3EE).copy(alpha = 0.5f),
    filePage = Color(0xFF101617),
)

val LocalClPalette = staticCompositionLocalOf { LightPalette }

/**
 * The full-size page view and its side panel (design `rotFullOn`): dark whichever theme, so these
 * come from [LightPalette] and don't follow it.
 */
object ClOnDark {
    /** The panel over the page: the light theme's text colour, nearly opaque. */
    val Panel: Color = LightPalette.text.copy(alpha = 0.88f)
    val Text: Color = LightPalette.surfaceSubtle
    val TextSecondary: Color = LightPalette.borderStrong
    /** rgba(248,247,244,0.24): the outline of its buttons. */
    val Line: Color = LightPalette.surfaceSubtle.copy(alpha = 0.24f)
    val Hover: Color = LightPalette.surfaceSubtle.copy(alpha = 0.1f)
}

/**
 * Color tokens of the current theme ([CleaningLadyTheme] picks light or dark). Read them only while
 * composing; a colour needed elsewhere is read in the composable and passed along.
 */
object ClColors {
    val isDark: Boolean @Composable @ReadOnlyComposable get() = LocalClPalette.current.isDark
    val isTerminal: Boolean @Composable @ReadOnlyComposable get() = LocalClPalette.current.isTerminal

    val Background: Color @Composable @ReadOnlyComposable get() = LocalClPalette.current.background
    val Surface: Color @Composable @ReadOnlyComposable get() = LocalClPalette.current.surface
    val SurfaceSubtle: Color @Composable @ReadOnlyComposable get() = LocalClPalette.current.surfaceSubtle
    val SurfaceSubtleAlt: Color @Composable @ReadOnlyComposable get() = LocalClPalette.current.surfaceSubtleAlt

    val Border: Color @Composable @ReadOnlyComposable get() = LocalClPalette.current.border
    val Divider: Color @Composable @ReadOnlyComposable get() = LocalClPalette.current.divider
    val BorderStrong: Color @Composable @ReadOnlyComposable get() = LocalClPalette.current.borderStrong

    val Text: Color @Composable @ReadOnlyComposable get() = LocalClPalette.current.text
    val TextSecondary: Color @Composable @ReadOnlyComposable get() = LocalClPalette.current.textSecondary
    val TextMuted: Color @Composable @ReadOnlyComposable get() = LocalClPalette.current.textMuted
    val IconMuted: Color @Composable @ReadOnlyComposable get() = LocalClPalette.current.iconMuted

    /** Accent for text, icons, outlines and rings. Filled shapes take [AccentFill]. */
    val Accent: Color @Composable @ReadOnlyComposable get() = LocalClPalette.current.accent
    val AccentDark: Color @Composable @ReadOnlyComposable get() = LocalClPalette.current.accentDark
    val AccentTint: Color @Composable @ReadOnlyComposable get() = LocalClPalette.current.accentTint
    val AccentTintLight: Color @Composable @ReadOnlyComposable get() = LocalClPalette.current.accentTintLight
    val AccentTintHover: Color @Composable @ReadOnlyComposable get() = LocalClPalette.current.accentTintHover
    /** A filled accent shape (primary button, checked box, progress) under [OnAccent] text. */
    val AccentFill: Color @Composable @ReadOnlyComposable get() = LocalClPalette.current.accentFill
    val AccentFillHover: Color @Composable @ReadOnlyComposable get() = LocalClPalette.current.accentFillHover
    /** A primary button with nothing to do ("Save" without changes). */
    val AccentDisabled: Color @Composable @ReadOnlyComposable get() = LocalClPalette.current.accentDisabled
    /** An accent outline (checked box, chosen card, Accent button); [Accent] except in the terminal look. */
    val AccentLine: Color @Composable @ReadOnlyComposable get() = LocalClPalette.current.accentLine
    /** Text and icons on [AccentFill], [Danger] and other strong fills: white in both themes. */
    val OnAccent: Color @Composable @ReadOnlyComposable get() = LocalClPalette.current.onAccent

    val Warning: Color @Composable @ReadOnlyComposable get() = LocalClPalette.current.warning
    val WarningDark: Color @Composable @ReadOnlyComposable get() = LocalClPalette.current.warningDark
    val WarningDot: Color @Composable @ReadOnlyComposable get() = LocalClPalette.current.warningDot
    val WarningTint: Color @Composable @ReadOnlyComposable get() = LocalClPalette.current.warningTint
    val WarningBorder: Color @Composable @ReadOnlyComposable get() = LocalClPalette.current.warningBorder
    val WarningHover: Color @Composable @ReadOnlyComposable get() = LocalClPalette.current.warningHover

    val Duplicate: Color @Composable @ReadOnlyComposable get() = LocalClPalette.current.duplicate
    val DuplicateDark: Color @Composable @ReadOnlyComposable get() = LocalClPalette.current.duplicateDark
    val DuplicateText: Color @Composable @ReadOnlyComposable get() = LocalClPalette.current.duplicateText
    val DuplicateTint: Color @Composable @ReadOnlyComposable get() = LocalClPalette.current.duplicateTint
    val DuplicateTintHover: Color @Composable @ReadOnlyComposable get() = LocalClPalette.current.duplicateTintHover
    val DuplicateBorder: Color @Composable @ReadOnlyComposable get() = LocalClPalette.current.duplicateBorder
    val DuplicatePill: Color @Composable @ReadOnlyComposable get() = LocalClPalette.current.duplicatePill

    /** Red fill (Delete buttons, marked files) under [OnAccent]; red text takes [DangerText]. */
    val Danger: Color @Composable @ReadOnlyComposable get() = LocalClPalette.current.danger
    val DangerHover: Color @Composable @ReadOnlyComposable get() = LocalClPalette.current.dangerHover
    val DangerText: Color @Composable @ReadOnlyComposable get() = LocalClPalette.current.dangerText
    val DangerTint: Color @Composable @ReadOnlyComposable get() = LocalClPalette.current.dangerTint
    val DangerTintStrong: Color @Composable @ReadOnlyComposable get() = LocalClPalette.current.dangerTintStrong
    val DangerBorder: Color @Composable @ReadOnlyComposable get() = LocalClPalette.current.dangerBorder
    /** The soft ring around a field with an error. */
    val DangerRing: Color @Composable @ReadOnlyComposable get() = LocalClPalette.current.dangerRing

    val NeutralPill: Color @Composable @ReadOnlyComposable get() = LocalClPalette.current.neutralPill
    val NeutralTint: Color @Composable @ReadOnlyComposable get() = LocalClPalette.current.neutralTint

    /** Blue: page rotation (suggested turns, the Rotated pages tile), "Edited" tags. */
    val Info: Color @Composable @ReadOnlyComposable get() = LocalClPalette.current.info
    val InfoDark: Color @Composable @ReadOnlyComposable get() = LocalClPalette.current.infoDark
    val InfoTint: Color @Composable @ReadOnlyComposable get() = LocalClPalette.current.infoTint

    /** Green: confirmed, filed, identical. */
    val Success: Color @Composable @ReadOnlyComposable get() = LocalClPalette.current.success
    val SuccessText: Color @Composable @ReadOnlyComposable get() = LocalClPalette.current.successText
    val SuccessTint: Color @Composable @ReadOnlyComposable get() = LocalClPalette.current.successTint
    val SuccessTintHover: Color @Composable @ReadOnlyComposable get() = LocalClPalette.current.successTintHover

    /** A hovered filter or category row on the [Background]. */
    val HoverStrong: Color @Composable @ReadOnlyComposable get() = LocalClPalette.current.hoverStrong
    /** Laid over a hovered row: a touch darker in light, a touch lighter in dark. */
    val HoverOverlay: Color @Composable @ReadOnlyComposable get() = LocalClPalette.current.hoverOverlay
    /** Behind a page or picture preview. */
    val ImageBackdrop: Color @Composable @ReadOnlyComposable get() = LocalClPalette.current.imageBackdrop
    /** A list row whose choice panel is open. */
    val OpenRow: Color @Composable @ReadOnlyComposable get() = LocalClPalette.current.openRow
    val SwitchOffHover: Color @Composable @ReadOnlyComposable get() = LocalClPalette.current.switchOffHover
    /** Dims the screen behind an overlay. */
    val Scrim: Color @Composable @ReadOnlyComposable get() = LocalClPalette.current.scrim
    /** Dims the window behind a dialog. */
    val DialogScrim: Color @Composable @ReadOnlyComposable get() = LocalClPalette.current.dialogScrim
    val Scrollbar: Color @Composable @ReadOnlyComposable get() = LocalClPalette.current.scrollbar
    val ScrollbarHover: Color @Composable @ReadOnlyComposable get() = LocalClPalette.current.scrollbarHover
    /** The page of the file-type icon. */
    val FilePage: Color @Composable @ReadOnlyComposable get() = LocalClPalette.current.filePage
}
