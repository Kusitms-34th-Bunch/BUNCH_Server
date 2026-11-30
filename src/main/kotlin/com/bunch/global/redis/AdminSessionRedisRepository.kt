package com.bunch.global.redis

import org.springframework.beans.factory.annotation.Value
import org.springframework.data.redis.core.StringRedisTemplate
import org.springframework.stereotype.Repository
import java.time.Duration

/**
 * The admin sessions. A session lives for the idle time after its last request (admin specification 9.2.1 logic 2),
 * which is what the expiry of its key keeps.
 */
@Repository
class AdminSessionRedisRepository(
    private val redis: StringRedisTemplate,
    @Value("\${admin.session.idle-timeout:PT1H}")
    private val idleTimeout: Duration
) {
    fun create(tokenHash: String, adminId: Long) {
        redis.opsForValue().set(key(tokenHash), adminId.toString(), idleTimeout)
    }

    /** The administrator of a live session, whose idle time starts again; null when there is none. */
    fun touch(tokenHash: String): Long? =
        redis.opsForValue().getAndExpire(key(tokenHash), idleTimeout)?.toLongOrNull()

    fun delete(tokenHash: String) {
        redis.delete(key(tokenHash))
    }

    private fun key(tokenHash: String) = "admin:session:$tokenHash"
}
