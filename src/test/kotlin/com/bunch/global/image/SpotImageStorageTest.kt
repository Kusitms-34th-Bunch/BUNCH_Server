package com.bunch.global.image

import com.bunch.global.exception.BusinessException
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.mockito.Mockito
import org.springframework.mock.web.MockMultipartFile
import java.awt.Color
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO
import kotlin.math.abs

class SpotImageStorageTest {
    private val objects: R2ObjectStorage = Mockito.mock(R2ObjectStorage::class.java)
    private val storage = SpotImageStorage(objects)

    @Test
    fun `a jpeg is stored upright in every exif orientation`() {
        val jpeg = encoded(quadrants(), "jpeg")

        (1..8).forEach { orientation ->
            val source = oriented(jpeg, orientation)
            // The thumbnail of a photo turns the same file; at this size it does not resize it.
            val expected = decoded(PhotoThumbnail.create(source))
            val stored = decoded(stored(source))

            assertThat(stored.width to stored.height).isEqualTo(expected.width to expected.height)
            listOf(1 to 1, 3 to 1, 1 to 3, 3 to 3).forEach { (x, y) ->
                val atX = stored.width * x / 4
                val atY = stored.height * y / 4
                assertThat(near(Color(stored.getRGB(atX, atY)), Color(expected.getRGB(atX, atY))))
                    .describedAs("orientation $orientation at $x,$y")
                    .isTrue()
            }
        }
    }

    @Test
    fun `a png is stored whole as a jpeg and what is transparent becomes white`() {
        val image = BufferedImage(30, 50, BufferedImage.TYPE_INT_ARGB)

        val result = stored(encoded(image, "png"))

        assertThat(result[0]).isEqualTo(0xff.toByte())
        assertThat(result[1]).isEqualTo(0xd8.toByte())
        val stored = decoded(result)
        assertThat(stored.width to stored.height).isEqualTo(30 to 50)
        assertThat(near(Color(stored.getRGB(15, 25)), Color.WHITE)).isTrue()
    }

    @Test
    fun `what is not a jpg or png of a bounded size is not stored`() {
        listOf(
            encoded(quadrants(), "gif"),
            "not an image".toByteArray(),
            ByteArray(0),
            ByteArray(10 * 1024 * 1024 + 1),
            encoded(BufferedImage(4097, 1, BufferedImage.TYPE_INT_RGB), "png")
        ).forEach { bytes ->
            assertThatThrownBy { storage.upload(file(bytes)) }.isInstanceOf(BusinessException::class.java)
        }
        assertThat(Mockito.mockingDetails(objects).invocations).isEmpty()
    }

    private fun stored(bytes: ByteArray): ByteArray {
        Mockito.clearInvocations(objects)
        val result = storage.upload(file(bytes))
        val put = Mockito.mockingDetails(objects).invocations.single { it.method.name == "put" }
        assertThat(put.arguments[0]).isEqualTo(result.objectKey)
        assertThat(result.objectKey).matches("spots/[0-9a-f-]+/photo[.]jpg")
        ImageObjectKeys.requireImage(result.objectKey)
        return put.arguments[1] as ByteArray
    }

    private fun file(bytes: ByteArray) = MockMultipartFile("photo", "photo", "application/octet-stream", bytes)

    private fun quadrants(): BufferedImage {
        val image = BufferedImage(64, 32, BufferedImage.TYPE_INT_RGB)
        val graphics = image.createGraphics()
        listOf(Color.RED, Color.GREEN, Color.BLUE, Color.YELLOW).forEachIndexed { index, color ->
            graphics.color = color
            graphics.fillRect(index % 2 * 32, index / 2 * 16, 32, 16)
        }
        graphics.dispose()
        return image
    }

    private fun encoded(
        image: BufferedImage,
        format: String
    ): ByteArray = ByteArrayOutputStream().also { assertThat(ImageIO.write(image, format, it)).isTrue() }.toByteArray()

    private fun decoded(bytes: ByteArray): BufferedImage = requireNotNull(ImageIO.read(ByteArrayInputStream(bytes)))

    // An APP1 segment that holds nothing but the orientation tag, right after the start of the image.
    private fun oriented(
        jpeg: ByteArray,
        orientation: Int
    ): ByteArray {
        val exif = byteArrayOf(
            0x45, 0x78, 0x69, 0x66, 0, 0,
            0x4d, 0x4d, 0, 42, 0, 0, 0, 8,
            0, 1,
            0x01, 0x12, 0, 3, 0, 0, 0, 1, 0, orientation.toByte(), 0, 0,
            0, 0, 0, 0
        )
        val segment = byteArrayOf(0xff.toByte(), 0xe1.toByte(), 0, (exif.size + 2).toByte()) + exif
        return jpeg.copyOfRange(0, 2) + segment + jpeg.copyOfRange(2, jpeg.size)
    }

    private fun near(
        actual: Color,
        expected: Color
    ): Boolean = abs(actual.red - expected.red) < TOLERANCE &&
        abs(actual.green - expected.green) < TOLERANCE &&
        abs(actual.blue - expected.blue) < TOLERANCE

    private companion object {
        const val TOLERANCE = 40
    }
}
