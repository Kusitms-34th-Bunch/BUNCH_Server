package com.bunch.global.security

import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64

/**
 * The tokens of admin sessions: random values that mean nothing by themselves, kept only as their hashes. The hash is
 * also how the login limiter keeps a username and an address out of the names of its keys.
 */
object AdminTokens {
    private const val TOKEN_BYTES = 32
    private val random = SecureRandom()

    fun generate(): String {
        val bytes = ByteArray(TOKEN_BYTES).also(random::nextBytes)
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    }

    fun hash(token: String): String =
        MessageDigest.getInstance("SHA-256").digest(token.toByteArray())
            .joinToString("") { "%02x".format(it) }
}
