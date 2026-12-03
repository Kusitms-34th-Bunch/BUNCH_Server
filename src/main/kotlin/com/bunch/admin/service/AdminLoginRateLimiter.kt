package com.bunch.admin.service

import com.bunch.global.exception.BusinessException
import com.bunch.global.exception.ErrorCode
import com.bunch.global.security.AdminTokens
import org.springframework.beans.factory.annotation.Value
import org.springframework.data.redis.core.StringRedisTemplate
import org.springframework.data.redis.core.script.DefaultRedisScript
import org.springframework.stereotype.Component
import java.time.Duration

/**
 * Limits the tries to log in to BUNCH Admin (admin specification 9.1.3 logic 3). A try is counted before the password
 * is looked at, so tries that run at the same time cannot get past the limit. The tries are counted for one address
 * whatever the username, for the username from one address, and for the username from anywhere, in case the address
 * cannot be told apart.
 */
@Component
class AdminLoginRateLimiter(
    private val redis: StringRedisTemplate,
    @Value("\${admin.login.attempts-per-ip:30}")
    private val ipLimit: Int,
    @Value("\${admin.login.attempts-per-address:5}")
    private val addressLimit: Int,
    @Value("\${admin.login.attempts-per-username:20}")
    private val usernameLimit: Int,
    @Value("\${admin.login.window:PT10M}")
    private val window: Duration
) {
    init {
        require(ipLimit > 0 && addressLimit > 0 && usernameLimit > 0 && window.seconds > 0)
    }

    fun consume(
        username: String,
        address: String
    ) {
        // Changing the username must not give new tries, each of which costs a password hash.
        consumeKey(ipKey(address), ipLimit)
        // The address first: a try it refuses must not use up the tries of the username.
        consumeKey(addressKey(username, address), addressLimit)
        consumeKey(usernameKey(username), usernameLimit)
    }

    /** Forgets the tries of the username after a login that succeeded, and gives that try back to the address. */
    fun reset(
        username: String,
        address: String
    ) {
        redis.delete(listOf(addressKey(username, address), usernameKey(username)))
        // The other tries of the address stay: one account must not clear the tries on the others.
        redis.execute(GIVE_BACK, listOf(ipKey(address)))
    }

    private fun consumeKey(
        key: String,
        limit: Int
    ) {
        if (redis.execute(CONSUME, listOf(key), limit.toString(), window.seconds.toString()) != 1L) {
            throw BusinessException(ErrorCode.RATE_LIMITED)
        }
    }

    private fun ipKey(address: String) = "admin:login:ip:${AdminTokens.hash(address)}"

    private fun addressKey(
        username: String,
        address: String
    ) = "admin:login:address:${AdminTokens.hash("$username\n$address")}"

    private fun usernameKey(username: String) = "admin:login:username:${AdminTokens.hash(username)}"

    private companion object {
        val CONSUME = DefaultRedisScript(
            """local count = tonumber(redis.call('GET', KEYS[1]) or '0')
               if count >= tonumber(ARGV[1]) then return 0 end
               count = redis.call('INCR', KEYS[1])
               if count == 1 then redis.call('EXPIRE', KEYS[1], ARGV[2]) end
               return 1""".trimIndent(), Long::class.java
        )
        val GIVE_BACK = DefaultRedisScript(
            """if tonumber(redis.call('GET', KEYS[1]) or '0') > 0 then return redis.call('DECR', KEYS[1]) end
               return 0""".trimIndent(), Long::class.java
        )
    }
}
