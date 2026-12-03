package com.bunch.global.security

/**
 * Tells whether the account of an admin session is still there. The admin feature answers it, so the security code
 * does not depend on that feature.
 */
fun interface AdminAccountCheck {
    fun exists(adminId: Long): Boolean
}
