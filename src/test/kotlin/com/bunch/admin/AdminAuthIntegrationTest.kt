package com.bunch.admin

import com.bunch.admin.domain.AdminAccount
import com.bunch.admin.domain.AdminAccountRepository
import com.bunch.admin.service.AdminAccountBootstrap
import com.bunch.global.config.AdminSecurityConfig
import com.bunch.global.exception.ErrorCode
import com.bunch.global.redis.AdminSessionRedisRepository
import com.bunch.global.security.AdminTokens
import com.bunch.global.security.TokenProvider
import com.fasterxml.jackson.databind.ObjectMapper
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.data.redis.core.StringRedisTemplate
import org.springframework.http.HttpHeaders
import org.springframework.http.MediaType
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder
import org.springframework.test.context.ActiveProfiles
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.ResultActions
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.header
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import java.util.UUID
import java.util.concurrent.TimeUnit

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class AdminAuthIntegrationTest @Autowired constructor(
    private val mvc: MockMvc,
    private val accounts: AdminAccountRepository,
    private val redis: StringRedisTemplate,
    private val tokenProvider: TokenProvider,
    private val mapper: ObjectMapper
) {
    private val encoder = BCryptPasswordEncoder(4)
    private val made = mutableListOf<String>()

    @AfterEach
    fun removeOwnData() {
        made.forEach { name -> accounts.findByUsername(name)?.let(accounts::delete) }
        redis.keys("admin:*").takeIf { it.isNotEmpty() }?.let(redis::delete)
    }

    @Test
    fun `an administrator logs in and reads their profile`() {
        val name = account()

        val token = login(name)
            .andExpect(status().isOk)
            .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
            .andExpect(jsonPath("$.data.username").value(name))
            .andExpect(jsonPath("$.data.profileImageUrl").isEmpty)
            .token()

        me(token)
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.data.username").value(name))
        // The token itself is not stored.
        assertThat(redis.hasKey("admin:session:$token")).isFalse()
        assertThat(redis.hasKey(sessionKey(token))).isTrue()
    }

    @Test
    fun `a wrong password and an unknown username give the same answer`() {
        val name = account()

        login(name, "wrong-password").expectError(ErrorCode.ADMIN_LOGIN_FAILED)
        login("nobody-${UUID.randomUUID()}").expectError(ErrorCode.ADMIN_LOGIN_FAILED)
        login(name, "가".repeat(30)).expectError(ErrorCode.ADMIN_LOGIN_FAILED)
    }

    @Test
    fun `blank and missing values are refused`() {
        login("   ").expectError(ErrorCode.INVALID_INPUT)
        login(account(), "   ").expectError(ErrorCode.INVALID_INPUT)
        postJson("""{"username":"admin"}""").expectError(ErrorCode.INVALID_JSON)
    }

    @Test
    fun `logout ends that session only`() {
        val name = account()
        val first = login(name).token()
        val second = login(name).token()

        mvc.perform(post("/api/v1/admin/auth/logout").bearer(first)).andExpect(status().isOk)

        me(first).expectError(ErrorCode.UNAUTHORIZED)
        mvc.perform(post("/api/v1/admin/auth/logout").bearer(first)).andExpect(status().isUnauthorized)
        me(second).andExpect(status().isOk)
    }

    @Test
    fun `a request starts the idle hour again and an expired session is refused`() {
        val token = login(account()).token()
        redis.expire(sessionKey(token), 10, TimeUnit.SECONDS)

        me(token).andExpect(status().isOk)
        assertThat(redis.getExpire(sessionKey(token))).isBetween(3500L, 3600L)

        // What the expiry of the key does after an idle hour.
        redis.delete(sessionKey(token))
        me(token).expectError(ErrorCode.UNAUTHORIZED)
    }

    @Test
    fun `app tokens and admin tokens do not work on each other's API`() {
        val adminToken = login(account()).token()
        val appToken = tokenProvider.createAccessToken(1, "ROLE_USER", UUID.randomUUID().toString())

        me(appToken).expectError(ErrorCode.UNAUTHORIZED)
        mvc.perform(get("/api/v1/members/me").bearer(adminToken)).andExpect(status().isUnauthorized)
        mvc.perform(get("/api/v1/admin/me")).andExpect(status().isUnauthorized)
        mvc.perform(get("/api/v1/admin/anything-else")).andExpect(status().isUnauthorized)
    }

    @Test
    fun `too many tries from one address are refused even with the right password`() {
        val name = account()
        repeat(5) { login(name, "wrong-password").expectError(ErrorCode.ADMIN_LOGIN_FAILED) }

        login(name).expectError(ErrorCode.RATE_LIMITED)
        // Another address has its own tries.
        login(name, address = "203.0.113.9").andExpect(status().isOk)
    }

    @Test
    fun `too many tries on one username from many addresses are refused`() {
        val name = account()
        repeat(20) { login(name, "wrong-password", address = "198.51.100.${it + 1}") }

        login(name, address = "203.0.113.10").expectError(ErrorCode.RATE_LIMITED)
    }

    @Test
    fun `changing the username does not get past the limit of an address`() {
        val name = account()
        repeat(30) { login("nobody-$it", "wrong-password").expectError(ErrorCode.ADMIN_LOGIN_FAILED) }

        login("nobody-again", "wrong-password").expectError(ErrorCode.RATE_LIMITED)
        login(name).expectError(ErrorCode.RATE_LIMITED)
        login(name, address = "203.0.113.9").andExpect(status().isOk)
    }

    @Test
    fun `logins that succeed do not use up the tries of an address`() {
        val name = account()

        repeat(31) { login(name).andExpect(status().isOk) }
    }

    @Test
    fun `a removed account loses its sessions at once`() {
        val name = account()
        val token = login(name).token()
        me(token).andExpect(status().isOk)

        accounts.delete(accounts.findByUsername(name)!!)

        me(token).expectError(ErrorCode.UNAUTHORIZED)
        assertThat(redis.hasKey(sessionKey(token))).isFalse()
    }

    @Test
    fun `a login that succeeds forgets the tries before it`() {
        val name = account()
        repeat(4) { login(name, "wrong-password") }
        login(name).andExpect(status().isOk)

        repeat(5) { login(name, "wrong-password").expectError(ErrorCode.ADMIN_LOGIN_FAILED) }
    }

    @Test
    fun `the account of the settings is made once and a wrong setting makes none`() {
        val name = "boot-${UUID.randomUUID()}"
        made += name
        val hash = encoder.encode(PASSWORD)

        AdminAccountBootstrap(accounts, name, "not-a-hash").createAtStart()
        AdminAccountBootstrap(accounts, name, "").createAtStart()
        assertThat(accounts.findByUsername(name)).isNull()

        AdminAccountBootstrap(accounts, " $name ", hash).createAtStart()
        AdminAccountBootstrap(accounts, name, encoder.encode("another-password")).createAtStart()

        assertThat(accounts.findByUsername(name)!!.passwordHash).isEqualTo(hash)
        login(name).andExpect(status().isOk)
    }

    @Test
    fun `admin CORS allows configured origin without credentials and rejects disallowed origins`() {
        val allowedOrigin = "http://localhost:5173"
        val disallowedOrigin = "https://evil.example.com"
        val token = login(account()).token()

        mvc.perform(
            options("/api/v1/admin/me")
                .header(HttpHeaders.ORIGIN, allowedOrigin)
                .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "GET")
                .header(HttpHeaders.ACCESS_CONTROL_REQUEST_HEADERS, "Authorization, Content-Type")
        )
            .andExpect(status().isOk)
            .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, allowedOrigin))
            .andExpect(header().doesNotExist(HttpHeaders.ACCESS_CONTROL_ALLOW_CREDENTIALS))

        mvc.perform(
            get("/api/v1/admin/me")
                .header(HttpHeaders.ORIGIN, allowedOrigin)
                .bearer(token)
        )
            .andExpect(status().isOk)
            .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, allowedOrigin))
            .andExpect(header().doesNotExist(HttpHeaders.ACCESS_CONTROL_ALLOW_CREDENTIALS))

        mvc.perform(
            options("/api/v1/admin/me")
                .header(HttpHeaders.ORIGIN, disallowedOrigin)
                .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "GET")
        )
            .andExpect(status().isForbidden)
            .andExpect(header().doesNotExist(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN))

        mvc.perform(
            options("/api/v1/members/me")
                .header(HttpHeaders.ORIGIN, allowedOrigin)
                .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "GET")
        )
            .andExpect(header().doesNotExist(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN))

        assertThat(
            AdminSecurityConfig.parseAllowedOrigins("https://admin.bunch.kr/, http://localhost:5173/ , ")
        ).containsExactly("https://admin.bunch.kr", "http://localhost:5173")
    }

    private fun account(): String {
        val name = "admin-${UUID.randomUUID()}"
        accounts.saveAndFlush(AdminAccount(username = name, passwordHash = encoder.encode(PASSWORD)))
        made += name
        return name
    }

    private fun login(
        username: String,
        password: String = PASSWORD,
        address: String = "203.0.113.1"
    ): ResultActions =
        postJson(mapper.writeValueAsString(mapOf("username" to username, "password" to password)), address)

    // The test request comes from the loopback address, which stands for the Tunnel.
    private fun postJson(
        body: String,
        address: String = "203.0.113.1"
    ): ResultActions =
        mvc.perform(
            post("/api/v1/admin/auth/login")
                .header("CF-Connecting-IP", address)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body)
        )

    private fun me(token: String): ResultActions = mvc.perform(get("/api/v1/admin/me").bearer(token))

    private fun MockHttpServletRequestBuilder.bearer(token: String) =
        header(HttpHeaders.AUTHORIZATION, "Bearer $token")

    private fun ResultActions.token(): String =
        mapper.readTree(andReturn().response.contentAsString).path("data").path("accessToken").asText()

    private fun ResultActions.expectError(error: ErrorCode) {
        andExpect(status().`is`(error.status)).andExpect(jsonPath("$.error.code").value(error.code))
    }

    private fun sessionKey(token: String) = "admin:session:${AdminTokens.hash(token)}"

    private companion object {
        const val PASSWORD = "correct-password"
    }
}
