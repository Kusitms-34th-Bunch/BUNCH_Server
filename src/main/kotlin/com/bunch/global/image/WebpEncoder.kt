package com.bunch.global.image

import java.awt.Color
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import javax.imageio.IIOImage
import javax.imageio.ImageIO
import javax.imageio.ImageWriteParam

/** Encodes sanitized RGB images into metadata-free lossy WebP bytes. */
internal object WebpEncoder {
    const val DEFAULT_QUALITY = 0.85f
    const val ORIGINAL_QUALITY = 0.90f

    private const val MIN_WEBP_BYTES = 12

    fun encode(
        image: BufferedImage,
        quality: Float = DEFAULT_QUALITY
    ): ByteArray {
        require(quality in 0f..1f) { "WebP quality must be between 0.0 and 1.0" }
        val rgb = toOpaqueRgb(image)
        val writer = ImageIO.getImageWritersByMIMEType("image/webp").asSequence().firstOrNull()
            ?: throw IllegalStateException("WebP ImageWriter is not available")
        val output = ByteArrayOutputStream()
        try {
            val stream = ImageIO.createImageOutputStream(output)
                ?: throw IllegalStateException("WebP output could not be created")
            stream.use { imageOutput ->
                writer.output = imageOutput
                val parameter = writer.defaultWriteParam.apply {
                    compressionMode = ImageWriteParam.MODE_EXPLICIT
                    val lossyType = compressionTypes?.firstOrNull { it.equals("Lossy", ignoreCase = true) }
                        ?: throw IllegalStateException("WebP lossy compression type is not available")
                    compressionType = lossyType
                    compressionQuality = quality
                }
                writer.write(null, IIOImage(rgb, null, null), parameter)
            }
        } finally {
            writer.dispose()
        }
        val bytes = output.toByteArray()
        check(isWebp(bytes)) { "Encoded output is not a valid WebP container" }
        return bytes
    }

    fun isWebp(bytes: ByteArray): Boolean {
        if (bytes.size < MIN_WEBP_BYTES) return false
        return matchesAscii(bytes, 0, "RIFF") && matchesAscii(bytes, 8, "WEBP")
    }

    fun toOpaqueRgb(image: BufferedImage): BufferedImage {
        if (image.type == BufferedImage.TYPE_INT_RGB) return image
        val rgb = BufferedImage(image.width, image.height, BufferedImage.TYPE_INT_RGB)
        val graphics = rgb.createGraphics()
        try {
            graphics.color = Color.WHITE
            graphics.fillRect(0, 0, rgb.width, rgb.height)
            graphics.drawImage(image, 0, 0, null)
        } finally {
            graphics.dispose()
        }
        return rgb
    }

    private fun matchesAscii(
        bytes: ByteArray,
        offset: Int,
        expected: String
    ): Boolean = expected.indices.all { index ->
        bytes[offset + index].toInt() == expected[index].code
    }
}
