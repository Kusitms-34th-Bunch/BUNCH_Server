package com.bunch.global.image

import com.bunch.global.exception.BusinessException
import com.bunch.global.exception.ErrorCode
import org.springframework.stereotype.Service
import org.springframework.web.multipart.MultipartFile
import java.awt.Color
import java.awt.geom.AffineTransform
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.UUID
import javax.imageio.ImageIO

/**
 * The photo of a BUNCH SPOT (admin specification 9.4.6): one JPG or PNG of 10MB or less, kept whole. It is written
 * again as a JPEG, upright, so that nothing else the file carried is shown to the members.
 */
@Service
class SpotImageStorage(
    private val objects: R2ObjectStorage
) {
    fun upload(file: MultipartFile): StoredImage = ImageUploadLimiter.withPermit {
        val bytes = jpeg(file)
        val key = "spots/${UUID.randomUUID()}/photo.jpg"
        try {
            objects.put(key, bytes)
            StoredImage(key)
        } catch (_: Exception) {
            // The put may have succeeded before its answer was lost.
            objects.deleteImage(key)
            throw BusinessException(ErrorCode.PHOTO_IMAGE_STORAGE_FAILED)
        }
    }

    fun delete(objectKey: String) = objects.deleteImage(objectKey)

    private fun jpeg(file: MultipartFile): ByteArray {
        if (file.size !in 1..MAX_BYTES) reject()
        return try {
            val bytes = file.inputStream.use { it.readAllBytes() }
            ImageDecodeLimiter.withPermit { encode(upright(bytes)) }
        } catch (_: IOException) {
            reject()
        } catch (_: IllegalArgumentException) {
            reject()
        } catch (_: IndexOutOfBoundsException) {
            reject()
        }
    }

    // The picture as an RGB image the way it is to be seen. What is transparent in a PNG becomes white.
    private fun upright(bytes: ByteArray): BufferedImage {
        val input = requireNotNull(ImageIO.createImageInputStream(ByteArrayInputStream(bytes)))
        return input.use {
            val reader = requireNotNull(ImageIO.getImageReaders(input).asSequence().firstOrNull())
            try {
                val format = reader.formatName.lowercase()
                require(format == "jpeg" || format == "png")
                reader.input = input
                // The size is read from the header, before the pixels are decoded.
                require(reader.getWidth(0) in 1..MAX_DIMENSION && reader.getHeight(0) in 1..MAX_DIMENSION)
                val orientation = if (format == "jpeg") JpegOrientation.read(bytes) else 1
                draw(reader.read(0), orientation)
            } finally {
                reader.dispose()
            }
        }
    }

    private fun draw(
        source: BufferedImage,
        orientation: Int
    ): BufferedImage {
        val width = source.width.toDouble()
        val height = source.height.toDouble()
        // The eight EXIF orientations, as the transform from the stored pixels to the picture as it is seen.
        val transform = when (orientation) {
            2 -> AffineTransform(-1.0, 0.0, 0.0, 1.0, width, 0.0)
            3 -> AffineTransform(-1.0, 0.0, 0.0, -1.0, width, height)
            4 -> AffineTransform(1.0, 0.0, 0.0, -1.0, 0.0, height)
            5 -> AffineTransform(0.0, 1.0, 1.0, 0.0, 0.0, 0.0)
            6 -> AffineTransform(0.0, 1.0, -1.0, 0.0, height, 0.0)
            7 -> AffineTransform(0.0, -1.0, -1.0, 0.0, height, width)
            8 -> AffineTransform(0.0, -1.0, 1.0, 0.0, 0.0, width)
            else -> AffineTransform()
        }
        val turned = orientation >= FIRST_TURNED
        val result = BufferedImage(
            if (turned) source.height else source.width,
            if (turned) source.width else source.height,
            BufferedImage.TYPE_INT_RGB
        )
        val graphics = result.createGraphics()
        try {
            graphics.color = Color.WHITE
            graphics.fillRect(0, 0, result.width, result.height)
            graphics.drawImage(source, transform, null)
        } finally {
            graphics.dispose()
        }
        return result
    }

    private fun encode(image: BufferedImage): ByteArray {
        val output = ByteArrayOutputStream()
        require(ImageIO.write(image, "jpeg", output))
        return output.toByteArray()
    }

    private fun reject(): Nothing = throw BusinessException(ErrorCode.INVALID_INPUT, mapOf("field" to "photo"))

    private companion object {
        const val MAX_BYTES = 10L * 1024 * 1024
        const val MAX_DIMENSION = 4096
        const val FIRST_TURNED = 5
    }
}
