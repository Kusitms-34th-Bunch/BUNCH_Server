package com.bunch.global.image

/** Metadata-free EXIF-oriented WebP original and thumbnail pair produced from a single decode. */
class EncodedPhotoPair(
    val original: ByteArray,
    val thumbnail: ByteArray
)
