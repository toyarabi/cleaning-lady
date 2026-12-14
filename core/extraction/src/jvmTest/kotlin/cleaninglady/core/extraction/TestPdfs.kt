package cleaninglady.core.extraction

import org.apache.pdfbox.Loader
import org.apache.pdfbox.cos.COSName
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.PDPage
import org.apache.pdfbox.pdmodel.PDPageContentStream
import org.apache.pdfbox.pdmodel.encryption.AccessPermission
import org.apache.pdfbox.pdmodel.encryption.StandardProtectionPolicy
import org.apache.pdfbox.pdmodel.font.PDType0Font
import org.apache.pdfbox.pdmodel.font.PDType1Font
import org.apache.pdfbox.pdmodel.font.Standard14Fonts
import org.apache.pdfbox.pdmodel.graphics.image.LosslessFactory
import java.awt.Color
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.nio.file.Path
import java.nio.file.Paths
import kotlin.io.path.createDirectories

/** Writes a PDF with one page per entry of [pages]; each line of a page becomes a text line. "" is a page without text. */
fun writePdf(path: Path, vararg pages: String, userPassword: String? = null) {
    path.parent.createDirectories()
    PDDocument().use { document ->
        val font = PDType1Font(Standard14Fonts.FontName.HELVETICA)
        for (text in pages) {
            val page = PDPage()
            document.addPage(page)
            if (text.isEmpty()) continue
            PDPageContentStream(document, page).use { stream ->
                stream.beginText()
                stream.setFont(font, 12f)
                stream.setLeading(16f)
                stream.newLineAtOffset(72f, 700f)
                text.lines().forEach {
                    stream.showText(it)
                    stream.newLine()
                }
                stream.endText()
            }
        }
        if (userPassword != null) {
            document.protect(StandardProtectionPolicy("owner", userPassword, AccessPermission()).apply { encryptionKeyLength = 128 })
        }
        document.save(path.toFile())
    }
}

/**
 * One page of [writeImagePdf]: an image covering [imageShare] of the page (0 = none), centred, and
 * [text] drawn over it as a text layer (a "searchable" scan when both are there).
 */
class ImagePage(val imageShare: Float = 1f, val text: String = "")

/** Writes a PDF of [pages], like a scanner does: page-sized images, optionally with a text layer. */
fun writeImagePdf(path: Path, vararg pages: ImagePage) {
    path.parent.createDirectories()
    PDDocument().use { document ->
        val font = PDType1Font(Standard14Fonts.FontName.HELVETICA)
        val scan = BufferedImage(170, 220, BufferedImage.TYPE_INT_RGB).apply {
            createGraphics().run {
                color = Color.WHITE
                fillRect(0, 0, width, height)
                color = Color.DARK_GRAY
                for (y in 20 until 200 step 12) fillRect(15, y, 140, 4)
                dispose()
            }
        }
        val image = LosslessFactory.createFromImage(document, scan)
        for (spec in pages) {
            val page = PDPage()
            document.addPage(page)
            PDPageContentStream(document, page).use { stream ->
                if (spec.imageShare > 0f) {
                    val box = page.mediaBox
                    val side = kotlin.math.sqrt(spec.imageShare)
                    val w = box.width * side
                    val h = box.height * side
                    stream.drawImage(image, (box.width - w) / 2, (box.height - h) / 2, w, h)
                }
                if (spec.text.isNotEmpty()) {
                    stream.beginText()
                    stream.setFont(font, 10f)
                    stream.setLeading(13f)
                    stream.newLineAtOffset(72f, 700f)
                    spec.text.lines().forEach {
                        stream.showText(it)
                        stream.newLine()
                    }
                    stream.endText()
                }
            }
        }
        document.save(path.toFile())
    }
}

/**
 * Writes a one-page PDF of [text] in an embedded font without a character map (no ToUnicode), as
 * some generators do: the page shows the text, but its glyphs can't be turned back into characters.
 */
fun writeUnmappedFontPdf(path: Path, text: String) {
    path.parent.createDirectories()
    val bytes = ByteArrayOutputStream().also { out ->
        PDDocument().use { document ->
            val page = PDPage()
            document.addPage(page)
            val font = PDType0Font.load(document, PLEX_SANS.toFile())
            PDPageContentStream(document, page).use { stream ->
                stream.beginText()
                stream.setFont(font, 12f)
                stream.setLeading(16f)
                stream.newLineAtOffset(72f, 700f)
                text.lines().forEach {
                    stream.showText(it)
                    stream.newLine()
                }
                stream.endText()
            }
            document.save(out)
        }
    }.toByteArray()
    // The map is written on save; take it out of the saved file's fonts.
    Loader.loadPDF(bytes).use { document ->
        for (page in document.pages) {
            val resources = page.resources
            for (name in resources.fontNames) resources.getFont(name).cosObject.removeItem(COSName.TO_UNICODE)
        }
        document.save(path.toFile())
    }
}

/** A TrueType font of the app's design system; tests run in the module's folder. */
private val PLEX_SANS: Path = Paths.get("../designsystem/src/commonMain/composeResources/font/ibm_plex_sans_regular.ttf")
