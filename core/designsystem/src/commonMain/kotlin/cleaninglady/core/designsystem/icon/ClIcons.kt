package cleaninglady.core.designsystem.icon

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/**
 * Line icons from the design, drawn in black and tinted by the caller (`Icon(tint = …)`).
 * Path data is copied from the design's SVGs; stroke widths are in viewport units.
 */
object ClIcons {
    private const val FOLDER =
        "M3 6.5v12a.5.5 0 0 0 .5.5h17a.5.5 0 0 0 .5-.5v-10a.5.5 0 0 0-.5-.5H12L9.5 5.5h-6a.5.5 0 0 0-.5.5z"

    /** Woman with hair bun and bandana, plus sparkle. 30×30. */
    val Logo: ImageVector by lazy {
        lineIcon("Logo", 30f) {
            stroke(1.7f, circle(12f, 4.4f, 2f), circle(12f, 11.6f, 5f), "M7.3 10h9.4",
                "M16.7 10l2.4-1.7M16.7 10l2.2 1.5", "M3.5 28c0-5.2 3.8-9 8.5-9s8.5 3.8 8.5 9")
            stroke(1.3f, "M24 2.2c.3 2 1 2.7 3 3-2 .3-2.7 1-3 3-.3-2-1-2.7-3-3 2-.3 2.7-1 3-3z")
            stroke(1.5f, "M26.5 12v4M24.5 14h4")
        }
    }

    val Folder: ImageVector by lazy { lineIcon("Folder", 24f) { stroke(1.5f, FOLDER) } }

    val FolderUpload: ImageVector by lazy {
        lineIcon("FolderUpload", 24f) { stroke(1.6f, FOLDER, "M12 16.5v-6M9.5 13l2.5-2.5 2.5 2.5") }
    }

    val FolderSearch: ImageVector by lazy {
        lineIcon("FolderSearch", 24f) { stroke(1.6f, FOLDER, circle(11.5f, 13f, 2.6f), "M13.4 14.9l2.1 2.1") }
    }

    val Check: ImageVector by lazy { lineIcon("Check", 16f) { stroke(2.2f, "M3 8.5l3 3 7-7") } }

    val Rescan: ImageVector by lazy {
        lineIcon("Rescan", 16f) { stroke(1.6f, "M13 8a5 5 0 1 1-1.6-3.7", "M11.8 1.8v2.8H9") }
    }

    /** Turn a quarter clockwise; the same arrow as [Rescan]. */
    val RotateRight: ImageVector by lazy {
        lineIcon("RotateRight", 16f) { stroke(1.6f, "M13 8a5 5 0 1 1-1.6-3.7", "M11.8 1.8v2.8H9") }
    }

    val RotateLeft: ImageVector by lazy {
        lineIcon("RotateLeft", 16f) { stroke(1.6f, "M3 8a5 5 0 1 0 1.6-3.7", "M4.2 1.8v2.8H7") }
    }

    val Close: ImageVector by lazy { lineIcon("Close", 16f) { stroke(1.7f, "M4 4l8 8M12 4l-8 8") } }

    val ArrowRight: ImageVector by lazy { lineIcon("ArrowRight", 16f) { stroke(1.7f, "M3 8h10M9 4l4 4-4 4") } }

    /** Two corner arrows pointing out: "Full size". */
    val Expand: ImageVector by lazy {
        lineIcon("Expand", 16f) { stroke(1.6f, "M10 2.5h3.5V6M6 13.5H2.5V10M13.5 2.5 9 7M2.5 13.5 7 9") }
    }

    /** Cog: Settings. 24×24, drawn at 18dp in the top bar. */
    val Gear: ImageVector by lazy {
        lineIcon("Gear", 24f) {
            stroke(
                1.6f,
                circle(12f, 12f, 3f),
                "M19.4 15a1.7 1.7 0 0 0 .3 1.8l.1.1a2 2 0 1 1-2.8 2.8l-.1-.1a1.7 1.7 0 0 0-1.8-.3 1.7 1.7 0 0 0-1 1.5V21a2 2 0 1 1-4 0v-.1a1.7 1.7 0 0 0-1.1-1.5 1.7 1.7 0 0 0-1.8.3l-.1.1a2 2 0 1 1-2.8-2.8l.1-.1a1.7 1.7 0 0 0 .3-1.8 1.7 1.7 0 0 0-1.5-1H3a2 2 0 1 1 0-4h.1a1.7 1.7 0 0 0 1.5-1.1 1.7 1.7 0 0 0-.3-1.8l-.1-.1a2 2 0 1 1 2.8-2.8l.1.1a1.7 1.7 0 0 0 1.8.3H9a1.7 1.7 0 0 0 1-1.5V3a2 2 0 1 1 4 0v.1a1.7 1.7 0 0 0 1 1.5 1.7 1.7 0 0 0 1.8-.3l.1-.1a2 2 0 1 1 2.8 2.8l-.1.1a1.7 1.7 0 0 0-.3 1.8V9a1.7 1.7 0 0 0 1.5 1H21a2 2 0 1 1 0 4h-.1a1.7 1.7 0 0 0-1.5 1z",
            )
        }
    }

    /** Sun: switch to the light theme. 24×24, drawn at 18dp in the top bar. */
    val Sun: ImageVector by lazy {
        lineIcon("Sun", 24f) {
            stroke(1.6f, circle(12f, 12f, 4f), "M12 2.5v2M12 19.5v2M2.5 12h2M19.5 12h2M5.3 5.3l1.4 1.4M17.3 17.3l1.4 1.4M5.3 18.7l1.4-1.4M17.3 6.7l1.4-1.4")
        }
    }

    /** Crescent moon: switch to the dark theme. 24×24, drawn at 18dp in the top bar. */
    val Moon: ImageVector by lazy { lineIcon("Moon", 24f) { stroke(1.6f, "M20 14.5A8 8 0 1 1 9.5 4a6.5 6.5 0 0 0 10.5 10.5z") } }

    /** A prompt in a window: switch to the terminal look. 24×24, drawn at 18dp in the top bar. */
    val Terminal: ImageVector by lazy {
        lineIcon("Terminal", 24f) { stroke(1.6f, "M3.5 4.5h17v15h-17z", "M7 9.5l3 2.5-3 2.5", "M12.5 15h4.5") }
    }

    /** Down chevron: a dropdown. */
    val ChevronDown: ImageVector by lazy { lineIcon("ChevronDown", 16f) { stroke(1.6f, "M4 6l4 4 4-4") } }

    /** Points right; rotated 90° it shows an open section. */
    val ChevronRight: ImageVector by lazy { lineIcon("ChevronRight", 16f) { stroke(1.6f, "M6 3.5l4.5 4.5L6 12.5") } }

    /** "i" in a circle, for a note. */
    val Info: ImageVector by lazy { lineIcon("Info", 24f) { stroke(1.6f, circle(12f, 12f, 9f), "M12 11v5.5M12 7.8v.2") } }

    /** Two overlapping sheets. 16×16, drawn at 12dp in hash buttons. */
    val Copy: ImageVector by lazy {
        lineIcon("Copy", 16f) {
            stroke(1.4f, "M7 5.5h5a1.5 1.5 0 0 1 1.5 1.5v5a1.5 1.5 0 0 1-1.5 1.5H7a1.5 1.5 0 0 1-1.5-1.5V7A1.5 1.5 0 0 1 7 5.5z",
                "M10.5 3.5V3a1 1 0 0 0-1-1H3.5a1 1 0 0 0-1 1v6a1 1 0 0 0 1 1H4")
        }
    }

    /** Magnifier: the Cleaning screen's dry run. */
    val Search: ImageVector by lazy { lineIcon("Search", 24f) { stroke(1.7f, circle(11f, 11f, 6.5f), "M16 16l4.5 4.5") } }

    /** Eye: the Duplicates tab's Preview button. */
    val Eye: ImageVector by lazy { lineIcon("Eye", 24f) { stroke(1.8f, "M2 12s3.6-7 10-7 10 7 10 7-3.6 7-10 7S2 12 2 12z", circle(12f, 12f, 3f)) } }

    /** Two overlapping squares: the Cleaning screen's conflicts (the same content twice). */
    val Conflict: ImageVector by lazy {
        lineIcon("Conflict", 24f) {
            stroke(1.8f, "M10 8h8a2 2 0 0 1 2 2v8a2 2 0 0 1-2 2h-8a2 2 0 0 1-2-2v-8a2 2 0 0 1 2-2z",
                "M16 8V5.5A1.5 1.5 0 0 0 14.5 4h-9A1.5 1.5 0 0 0 4 5.5v9A1.5 1.5 0 0 0 5.5 16H8")
        }
    }

    /** Big and small four-point star: content extraction. */
    val Sparkle: ImageVector by lazy {
        lineIcon("Sparkle", 24f) {
            stroke(1.7f, "M12 3l1.9 5.6L19.5 10.5l-5.6 1.9L12 18l-1.9-5.6L4.5 10.5l5.6-1.9z", "M19 16l.7 2 2 .7-2 .7-.7 2-.7-2-2-.7 2-.7z")
        }
    }

    /** Circle with a slash: a file left out of every step. */
    val LeftOut: ImageVector by lazy {
        lineIcon("LeftOut", 24f) { stroke(1.8f, circle(12f, 12f, 8f), "M6.5 17.5l11-11") }
    }

    /** Pencil: something the user corrected. */
    val Pencil: ImageVector by lazy {
        lineIcon("Pencil", 24f) { stroke(1.8f, "M4 20h4L19 9l-4-4L4 16z", "M13.5 6.5l4 4") }
    }

    /** Triangle with exclamation mark. */
    val Warning: ImageVector by lazy {
        lineIcon("Warning", 24f) { stroke(1.7f, "M12 3.5l9.5 16.5h-19z", "M12 10v4.5M12 17.2v.3") }
    }

    /**
     * White page with a folded corner, grey outline (not tinted: draw with `Image`).
     * 22×26, the base of the file-type icon.
     */
    val FilePage: ImageVector by lazy { filePage("FilePage", Color.White) }

    /** [FilePage] for the dark theme: a dark grey page. */
    val FilePageDark: ImageVector by lazy { filePage("FilePageDark", Color(0xFF2C2B27)) }

    private fun filePage(name: String, page: Color): ImageVector =
        ImageVector.Builder(name, 22.dp, 26.dp, 22f, 26f).apply {
            val outline = SolidColor(Color(0xFF8C887E))
            addPath(addPathNodes("M2.5 1.5h11l6 6v17h-17z"), fill = SolidColor(page), stroke = outline,
                strokeLineWidth = 1.3f, strokeLineJoin = StrokeJoin.Round)
            addPath(addPathNodes("M13.5 1.5v6h6"), stroke = outline, strokeLineWidth = 1.3f, strokeLineJoin = StrokeJoin.Round)
        }.build()
}

private class LineIconScope(val builder: ImageVector.Builder) {
    fun stroke(width: Float, vararg paths: String) {
        for (d in paths) {
            builder.addPath(
                pathData = addPathNodes(d),
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = width,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            )
        }
    }
}

private inline fun lineIcon(name: String, viewport: Float, block: LineIconScope.() -> Unit): ImageVector {
    val builder = ImageVector.Builder(
        name = name,
        defaultWidth = viewport.dp,
        defaultHeight = viewport.dp,
        viewportWidth = viewport,
        viewportHeight = viewport,
    )
    LineIconScope(builder).block()
    return builder.build()
}

/** SVG `<circle>` as path data (two arcs). */
private fun circle(cx: Float, cy: Float, r: Float): String =
    "M${cx - r} ${cy}a$r $r 0 1 0 ${2 * r} 0a$r $r 0 1 0 ${-2 * r} 0"
