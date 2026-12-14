package cleaninglady.core.designsystem.component

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import cleaninglady.core.designsystem.ClColors
import cleaninglady.core.designsystem.LocalClPalette
import cleaninglady.core.model.DocumentType
import cleaninglady.core.model.DocumentTypes

/** A document type's colours: the square dot, the pill's background and its text. */
class TypeColors(val dot: Color, val tint: Color, val text: Color)

/**
 * The colour the document types file gives the type (one of [cleaninglady.core.model.TYPE_COLORS]); a type
 * the file doesn't have is grey, as Unclassified. The colours are the design's and those added in its style.
 * Dark theme: the same dot, a pill of the dot sunk into the surface and light text of the dot's hue.
 */
val DocumentType.colors: TypeColors
    @Composable @ReadOnlyComposable get() {
        if (this == DocumentType.UNCLASSIFIED) return TypeColors(ClColors.IconMuted, ClColors.NeutralTint, ClColors.TextSecondary)
        val light = lightColors
        val palette = LocalClPalette.current
        if (!palette.isDark) return light
        return TypeColors(
            dot = light.dot,
            tint = lerp(palette.surface, light.dot, 0.22f),
            text = lerp(light.dot, Color.White, 0.5f),
        )
    }

private val DocumentType.lightColors: TypeColors
    get() = LIGHT[DocumentTypes.current.definition(this)?.color] ?: LIGHT.getValue("grey")

private val LIGHT: Map<String, TypeColors> = mapOf(
    "red" to TypeColors(Color(0xFFC4302B), Color(0xFFFDECEA), Color(0xFFA1261B)),
    "blue" to TypeColors(Color(0xFF2B5797), Color(0xFFE7EEF8), Color(0xFF1F4E8C)),
    "ochre" to TypeColors(Color(0xFFB0690A), Color(0xFFFBF1DE), Color(0xFF8A4F06)),
    "green" to TypeColors(Color(0xFF5B8A1F), Color(0xFFEAF2E3), Color(0xFF3F6212)),
    "violet" to TypeColors(Color(0xFF7A4BB0), Color(0xFFF3ECFA), Color(0xFF5B2E8C)),
    "teal" to TypeColors(Color(0xFF0F7C86), Color(0xFFE2F4F4), Color(0xFF085C63)),
    "magenta" to TypeColors(Color(0xFFA8327A), Color(0xFFF9E8F2), Color(0xFF84205E)),
    "brown" to TypeColors(Color(0xFF8A5A2B), Color(0xFFF5ECE2), Color(0xFF6B4420)),
    "slate" to TypeColors(Color(0xFF4A6275), Color(0xFFE9EEF2), Color(0xFF33495A)),
    "coral" to TypeColors(Color(0xFFD9653B), Color(0xFFFCEEE7), Color(0xFFA4461F)),
    "indigo" to TypeColors(Color(0xFF4B5BB8), Color(0xFFEAECF8), Color(0xFF323F8F)),
    "grey" to TypeColors(Color(0xFF8C887E), Color(0xFFEFEDE7), Color(0xFF5F5C54)),
)
