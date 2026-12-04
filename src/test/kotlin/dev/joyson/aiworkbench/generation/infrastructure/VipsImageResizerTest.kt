package dev.joyson.aiworkbench.generation.infrastructure

import java.awt.Color
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/**
 * 실제 libvips 로 줄인다. 설치돼 있어야 돈다 — 없으면 설치를 안내하는 메시지로 실패한다(macOS: `brew install vips`).
 *
 * 스프링을 띄우지 않는다. 여기서 볼 것은 명령어 프로그램에 건넨 옵션이 뜻대로 줄이는지다.
 */
class VipsImageResizerTest {

    private val resizer = VipsImageResizer()

    private fun png(width: Int, height: Int, transparent: Boolean = false): ByteArray {
        val image = BufferedImage(width, height, if (transparent) BufferedImage.TYPE_INT_ARGB else BufferedImage.TYPE_INT_RGB)
        image.createGraphics().apply {
            color = if (transparent) Color(255, 0, 0, 0) else Color(30, 120, 200)
            fillRect(0, 0, width, height)
            color = Color.ORANGE
            fillOval(width / 4, height / 4, width / 2, height / 2)
            dispose()
        }
        return ByteArrayOutputStream().also { ImageIO.write(image, "png", it) }.toByteArray()
    }

    /** WebP 는 RIFF 상자 안에 `WEBP` 표시를 둔다. */
    private fun isWebp(bytes: ByteArray) =
        String(bytes, 0, 4, Charsets.US_ASCII) == "RIFF" && String(bytes, 8, 4, Charsets.US_ASCII) == "WEBP"

    @Test
    fun `가로가 긴 그림은 세로를 짧은 변에 맞추고 비율을 지킨다`() {
        val resized = resizer.resize(png(2048, 1152), shortEdge = 512)

        assertEquals(512, resized.height)
        assertTrue(resized.width in 909..911, "16:9 는 가로 910 안팎이다: ${resized.width}")
        assertEquals("image/webp", resized.mimeType)
        assertTrue(isWebp(resized.content))
    }

    @Test
    fun `세로가 긴 그림은 가로를 짧은 변에 맞춘다`() {
        val resized = resizer.resize(png(1152, 2048), shortEdge = 512)

        assertEquals(512, resized.width)
        assertTrue(resized.height in 909..911, "세로 910 안팎이다: ${resized.height}")
    }

    @Test
    fun `짧은 변보다 작은 그림은 키우지 않는다`() {
        val resized = resizer.resize(png(300, 200), shortEdge = 512)

        assertEquals(300 to 200, resized.width to resized.height)
    }

    @Test
    fun `투명한 그림도 같은 형식으로 줄인다`() {
        val resized = resizer.resize(png(1024, 1024, transparent = true), shortEdge = 512)

        assertEquals(512 to 512, resized.width to resized.height)
        assertTrue(isWebp(resized.content))
    }

    @Test
    fun `이미지가 아닌 바이트는 예외다`() {
        assertFailsWith<IllegalStateException> { resizer.resize("그림이 아니다".toByteArray(), shortEdge = 512) }
    }
}
