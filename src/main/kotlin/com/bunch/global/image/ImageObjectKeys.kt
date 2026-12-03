package com.bunch.global.image

/** Storage layout is shared by uploads and the one-time migration; arbitrary URLs are never accepted. */
object ImageObjectKeys {
    private val image = Regex(
        "(?:photos/[A-Za-z0-9_-]+/(?:original|thumbnail)|profiles/[A-Za-z0-9_-]+/profile" +
            "|spots/[A-Za-z0-9_-]+/photo)\\.(?:jpg|webp)"
    )

    fun requireImage(key: String) {
        require(image.matches(key)) { "Invalid image object key" }
    }

    fun thumbnail(key: String): String {
        requireImage(key)
        return when {
            key.startsWith("photos/") && key.endsWith("/original.jpg") ->
                key.removeSuffix("/original.jpg") + "/thumbnail.jpg"
            key.startsWith("photos/") && key.endsWith("/original.webp") ->
                key.removeSuffix("/original.webp") + "/thumbnail.webp"
            else -> throw IllegalArgumentException("Invalid photo original object key")
        }
    }

    fun contentType(key: String): String {
        requireImage(key)
        return if (key.endsWith(".webp")) "image/webp" else "image/jpeg"
    }
}
