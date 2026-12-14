package cleaninglady.core.designsystem

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import cleaninglady.core.designsystem.resources.Res
import cleaninglady.core.designsystem.resources.ibm_plex_mono_medium
import cleaninglady.core.designsystem.resources.ibm_plex_mono_regular
import cleaninglady.core.designsystem.resources.ibm_plex_sans_medium
import cleaninglady.core.designsystem.resources.ibm_plex_sans_regular
import cleaninglady.core.designsystem.resources.ibm_plex_sans_semibold
import org.jetbrains.compose.resources.Font

/** IBM Plex Sans 400/500/600: all UI text. */
@Composable
fun plexSans(): FontFamily = FontFamily(
    Font(Res.font.ibm_plex_sans_regular, FontWeight.Normal),
    Font(Res.font.ibm_plex_sans_medium, FontWeight.Medium),
    Font(Res.font.ibm_plex_sans_semibold, FontWeight.SemiBold),
)

/** IBM Plex Mono 400/500: paths, hashes, MIME types. */
@Composable
fun plexMono(): FontFamily = FontFamily(
    Font(Res.font.ibm_plex_mono_regular, FontWeight.Normal),
    Font(Res.font.ibm_plex_mono_medium, FontWeight.Medium),
)

@Immutable
data class ClTypography(
    /** 32/40 semibold: scanner screen headline ("Scan complete"). */
    val display: TextStyle,
    /** 26/32 semibold, tabular figures: counter tile values. */
    val counter: TextStyle,
    /** 26/32 semibold: screen headline ("Choose an input folder"). */
    val headline: TextStyle,
    /** 15 semibold: app name, row titles. */
    val title: TextStyle,
    /** 16 semibold: a panel's or a side bar's own title. */
    val titleLarge: TextStyle,
    /** 15/22 regular: body copy, list rows. */
    val body: TextStyle,
    /** 14 regular: secondary lines. */
    val bodySmall: TextStyle,
    /** 13 regular: dates, hints. */
    val caption: TextStyle,
    /** 12.5 regular: detail panel labels and values, sidebar notes, key hints. */
    val captionSmall: TextStyle,
    /** 12 regular: the smallest notes (dry run lines, a file's size under its name). */
    val captionTiny: TextStyle,
    /** 15 semibold: button labels. */
    val button: TextStyle,
    /** 12 semibold, uppercase, wide tracking: section headers. */
    val sectionLabel: TextStyle,
    /** 12 semibold: tags and count pills. */
    val pill: TextStyle,
    /** Mono 20 medium: the selected folder path. */
    val monoTitle: TextStyle,
    /** Mono 14: paths in lists. */
    val mono: TextStyle,
    /** Mono 13: paths in the top bar. */
    val monoSmall: TextStyle,
    /** Mono 12.5: folder and hash details in lists. */
    val monoCaption: TextStyle,
    /** Mono 12: hash buttons. */
    val monoTiny: TextStyle,
)

/**
 * [terminal]: the terminal pages set everything in IBM Plex Mono (paths, headings and body alike), at the
 * same sizes and without the headings' tightened tracking.
 */
@Composable
internal fun clTypography(textColor: Color, terminal: Boolean = false): ClTypography {
    val mono = plexMono()
    val sans = if (terminal) mono else plexSans()
    val base = TextStyle(fontFamily = sans, color = textColor)
    val tight = if (terminal) 0.em else (-0.015).em
    val tighter = if (terminal) 0.em else (-0.01).em
    return ClTypography(
        display = base.copy(fontSize = 32.sp, lineHeight = 40.sp, fontWeight = FontWeight.SemiBold, letterSpacing = tight),
        counter = base.copy(fontSize = 26.sp, lineHeight = 32.sp, fontWeight = FontWeight.SemiBold, fontFeatureSettings = "tnum"),
        headline = base.copy(fontSize = 26.sp, lineHeight = 32.sp, fontWeight = FontWeight.SemiBold, letterSpacing = tighter),
        title = base.copy(fontSize = 15.sp, fontWeight = FontWeight.SemiBold),
        titleLarge = base.copy(fontSize = 16.sp, fontWeight = FontWeight.SemiBold),
        body = base.copy(fontSize = 15.sp, lineHeight = 22.sp),
        bodySmall = base.copy(fontSize = 14.sp),
        caption = base.copy(fontSize = 13.sp),
        captionSmall = base.copy(fontSize = 12.5.sp),
        captionTiny = base.copy(fontSize = 12.sp),
        button = base.copy(fontSize = 15.sp, fontWeight = FontWeight.SemiBold),
        sectionLabel = base.copy(fontSize = 12.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.08.em),
        pill = base.copy(fontSize = 12.sp, fontWeight = FontWeight.SemiBold),
        monoTitle = base.copy(fontFamily = mono, fontSize = 20.sp, fontWeight = FontWeight.Medium),
        mono = base.copy(fontFamily = mono, fontSize = 14.sp),
        monoSmall = base.copy(fontFamily = mono, fontSize = 13.sp),
        monoCaption = base.copy(fontFamily = mono, fontSize = 12.5.sp),
        monoTiny = base.copy(fontFamily = mono, fontSize = 12.sp),
    )
}
