package app.bilume.feature.login

import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import org.junit.Test

class QrEncoderTest {

    private val content = "https://passport.bilibili.com/h5-app/passport/login/scan?qrcode_key=abc123"
    private val black = 0xFF000000.toInt()

    @Test
    fun `encodes opaque square bitmap within size budget`() {
        val image = QrEncoder.encode(content)

        assertEquals(image.width, image.height)
        assertTrue(image.width in 200..QrEncoder.MAX_OUTPUT_SIZE_PX)
        assertTrue(image.pixels.all { (it ushr 24) == 0xFF })
        assertEquals(setOf(0xFFFFFFFF.toInt(), black), image.pixels.toSet())
    }

    @Test
    fun `quiet zone is four modules on every side`() {
        val image = QrEncoder.encode(content)
        val firstBlack = image.pixels.indexOfFirst { it == black }
        val lastBlack = image.pixels.indexOfLast { it == black }
        assertTrue(firstBlack >= 0 && lastBlack > firstBlack)

        val firstX = firstBlack % image.width
        val firstY = firstBlack / image.width
        val lastX = lastBlack % image.width
        val lastY = lastBlack / image.width

        val module = firstX / 4
        assertTrue(module >= 1)
        assertEquals(module * 4, firstX)
        assertEquals(module * 4, firstY)
        assertEquals(firstX, image.width - 1 - lastX)
        assertEquals(firstY, image.height - 1 - lastY)
        assertEquals(0, (image.width - firstX * 2) % module)
        assertTrue(image.pixels.take(firstY * image.width).all { it != black })
    }

    @Test
    fun `maximum supported content still fits the bitmap budget`() {
        val image = QrEncoder.encode("x".repeat(QrEncoder.MAX_CONTENT_BYTES))

        assertTrue(image.width <= QrEncoder.MAX_OUTPUT_SIZE_PX)
        assertTrue(image.width >= 200)
        assertEquals(image.width, image.height)
    }

    @Test
    fun `encoding is deterministic`() {
        assertEquals(QrEncoder.encode(content), QrEncoder.encode(content))
    }

    @Test
    fun `blank and oversized content are rejected`() {
        assertFailsWith<IllegalArgumentException> { QrEncoder.encode("") }
        assertFailsWith<IllegalArgumentException> { QrEncoder.encode("   ") }
        assertFailsWith<IllegalArgumentException> {
            QrEncoder.encode("x".repeat(QrEncoder.MAX_CONTENT_BYTES + 1))
        }
    }
}
