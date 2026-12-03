package com.bunch.global.security

/**
 * Who an admin request is from. Its text is what the request log shows as the user, so it is told apart from the
 * number of an app member and holds nothing of the token.
 */
class AdminPrincipal(
    val adminId: Long,
    val tokenHash: String
) {
    override fun toString(): String = "admin:$adminId"
}
