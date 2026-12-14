package cleaninglady.core.extraction

import java.awt.Color
import java.awt.image.BufferedImage
import kotlin.math.abs
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DeskewTest {

    @Test
    fun aTiltedPageIsFoundUpToTheLimitEitherWay() {
        val page = textPage()
        for (tilt in listOf(0.7, -1.5, 3.0, -5.0, 10.0, -10.0, 20.0, -25.0, 35.0, -40.0, 43.0, -43.0)) {
            val found = assertNotNull(Deskew.tilt(Deskew.turned(page, tilt, 2000)), "tilted $tilt°")
            assertTrue(abs(found + tilt) <= 0.2, "tilted $tilt°, found $found°")
        }
    }

    @Test
    fun aStraightPageIsLeftAsItIs() {
        assertNull(Deskew.tilt(textPage()))
        assertNull(Deskew.tilt(Deskew.turned(textPage(), 0.3, 2000)), "too little to bother")
    }

    @Test
    fun anUpsideDownPageIsNeverTurnedOver() {
        assertNull(Deskew.tilt(Deskew.turned(textPage(), 180.0, 2000)))
        // Upside down and tilted: only the tilt is taken out, it stays upside down for the Rotation tab.
        assertEquals(-10.0, assertNotNull(Deskew.tilt(Deskew.turned(textPage(), 190.0, 2000))), 0.2)
    }

    @Test
    fun aSidewaysPageIsLeftToTheRotationTab() {
        assertNull(Deskew.tilt(Deskew.turned(textPage(), 90.0, 2000)))
        assertNull(Deskew.tilt(Deskew.turned(textPage(), -80.0, 2000)))
    }

    @Test
    fun aBlankOrDarkImageHasNoTilt() {
        assertNull(Deskew.tilt(filled(Color.WHITE)))
        assertNull(Deskew.tilt(filled(Color.BLACK)))
    }

    @Test
    fun theTurnedPageFitsTheMaximumSizeOnWhite() {
        val turned = Deskew.turned(textPage(), 30.0, 1000)
        assertEquals(1000, maxOf(turned.width, turned.height))
        // The corners outside the page are paper, not black.
        assertEquals(Color.WHITE.rgb, turned.getRGB(0, 0))
        assertEquals(Color.WHITE.rgb, turned.getRGB(turned.width - 1, turned.height - 1))
    }

    private fun filled(color: Color) = BufferedImage(600, 800, BufferedImage.TYPE_INT_RGB).apply {
        createGraphics().apply {
            this.color = color
            fillRect(0, 0, width, height)
            dispose()
        }
    }

    companion object {
        /** An A4 page at 150 dpi with 35 lines of "words": dark bars of random length. */
        fun textPage(): BufferedImage {
            val image = BufferedImage(1240, 1754, BufferedImage.TYPE_INT_RGB)
            val random = Random(1)
            image.createGraphics().apply {
                color = Color.WHITE
                fillRect(0, 0, image.width, image.height)
                color = Color.BLACK
                for (line in 0 until 35) {
                    val y = 150 + line * 42
                    var x = 120
                    while (true) {
                        val word = random.nextInt(30, 140)
                        if (x + word > 1120) break
                        fillRect(x, y, word, 18)
                        x += word + 14
                    }
                }
                dispose()
            }
            return image
        }
    }
}
