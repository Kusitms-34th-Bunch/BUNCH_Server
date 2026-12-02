package com.bunch.member

import com.bunch.bunch.BunchIntegrationSupport
import com.bunch.global.redis.RefreshTokenRepository
import com.bunch.global.security.TokenPair
import com.bunch.global.security.TokenProvider
import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.http.HttpHeaders
import org.springframework.http.MediaType
import org.springframework.test.context.ActiveProfiles
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.ResultActions
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import java.sql.Timestamp
import java.time.Instant
import java.time.temporal.ChronoUnit

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class MemberSuspensionAccessIntegrationTest : BunchIntegrationSupport() {
    @Autowired
    private lateinit var mvc: MockMvc

    @Autowired
    private lateinit var mapper: ObjectMapper

    @Autowired
    private lateinit var tokens: TokenProvider

    @Autowired
    private lateinit var sessions: RefreshTokenRepository

    private val ownSessions = mutableListOf<Pair<String, Long>>()

    @AfterEach
    fun removeSessions() {
        ownSessions.forEach { (sessionId, memberId) -> sessions.delete(sessionId, memberId) }
        ownSessions.clear()
        jdbc.update("DELETE FROM member_suspensions")
    }

    @Test
    fun `a suspended member is refused with the reason and the end whatever is asked`() {
        val member = member()
        val pair = signIn(member)
        onboarding(pair).andExpect(status().isOk)
        val end = Instant.now().plus(7, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS)
        suspend(member, end)

        listOf(
            onboarding(pair),
            ask(pair, get("/api/v1/feed/advertisements/1")),
            ask(pair, post("/api/v1/auth/ws-token"))
        ).forEach {
            val error = refusal(it)
            assertThat(error["code"].asText()).isEqualTo("USER_008")
            assertThat(error["detail"]["reason"].asText()).isEqualTo("SPAM")
            assertThat(Instant.parse(error["detail"]["endsAt"].asText())).isEqualTo(end)
            assertThat(error["detail"].has("memo")).isFalse()
        }
    }

    @Test
    fun `a suspension for good has no end and another member is not touched`() {
        val suspended = member()
        val other = member()
        val pair = signIn(suspended)
        suspend(suspended, null)

        val detail = refusal(onboarding(pair))["detail"]

        assertThat(detail.has("endsAt")).isTrue()
        assertThat(detail["endsAt"].isNull).isTrue()
        onboarding(signIn(other)).andExpect(status().isOk)
    }

    @Test
    fun `the session is kept and works again once the suspension is over`() {
        val released = member()
        val expired = member()
        val pairs = listOf(released, expired).map { signIn(it) }
        suspend(released, null)
        suspend(expired, Instant.now().plus(1, ChronoUnit.DAYS))
        pairs.forEach { reissue(it).andExpect(status().isForbidden) }

        jdbc.update("UPDATE member_suspensions SET released_at = now() WHERE member_id = ?", released)
        jdbc.update(
            """UPDATE member_suspensions SET started_at = now() - interval '8 days',
                ends_at = now() - interval '1 day' WHERE member_id = ?""",
            expired
        )

        pairs.forEach {
            onboarding(it).andExpect(status().isOk)
            reissue(it).andExpect(status().isOk)
        }
    }

    @Test
    fun `a suspended member can still log out`() {
        val member = member()
        val pair = signIn(member)
        suspend(member, null)

        ask(pair, post("/api/v1/auth/logout")).andExpect(status().isOk)

        assertThat(sessions.isActive(tokens.getSessionId(pair.accessToken), member)).isFalse()
        // Once logged out the token is simply not accepted.
        onboarding(pair).andExpect(status().isUnauthorized)
    }

    private fun signIn(memberId: Long): TokenPair {
        val pair = tokens.generateToken(memberId, "ROLE_USER")
        val sessionId = tokens.getSessionId(pair.accessToken)
        sessions.save(sessionId, memberId, pair.refreshToken, tokens.getRefreshTokenValiditySeconds())
        ownSessions.add(sessionId to memberId)
        return pair
    }

    private fun suspend(
        memberId: Long,
        endsAt: Instant?
    ) {
        jdbc.update(
            """INSERT INTO member_suspensions (member_id, period, started_at, ends_at, reason, memo)
                VALUES (?, ?, now(), ?, 'SPAM', '내부 메모')""",
            memberId,
            if (endsAt == null) "PERMANENT" else "DAYS_7",
            endsAt?.let(Timestamp::from)
        )
    }

    private fun onboarding(pair: TokenPair): ResultActions = ask(pair, get("/api/v1/members/me/onboarding"))

    private fun ask(
        pair: TokenPair,
        request: MockHttpServletRequestBuilder
    ): ResultActions = mvc.perform(request.header(HttpHeaders.AUTHORIZATION, "Bearer ${pair.accessToken}"))

    private fun reissue(pair: TokenPair): ResultActions = mvc.perform(
        post("/api/v1/auth/reissue")
            .contentType(MediaType.APPLICATION_JSON)
            .content(mapper.writeValueAsString(mapOf("refreshToken" to pair.refreshToken)))
    )

    private fun refusal(result: ResultActions): JsonNode {
        val response = result.andExpect(status().isForbidden).andReturn().response
        return mapper.readTree(response.getContentAsString(Charsets.UTF_8))["error"]
    }
}
