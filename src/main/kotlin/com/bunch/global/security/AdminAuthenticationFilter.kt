package com.bunch.global.security

import com.bunch.global.common.ApiResponse
import com.bunch.global.exception.ErrorCode
import com.bunch.global.redis.AdminSessionRedisRepository
import com.fasterxml.jackson.databind.ObjectMapper
import jakarta.servlet.FilterChain
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.slf4j.MDC
import org.springframework.dao.DataAccessException
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken
import org.springframework.security.core.authority.SimpleGrantedAuthority
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.web.filter.OncePerRequestFilter

/**
 * Authenticates an admin request by its session token. It is not a bean on purpose: it belongs to the admin filter
 * chain only, and a bean would also be put in front of every request.
 */
class AdminAuthenticationFilter(
    private val sessions: AdminSessionRedisRepository,
    private val objectMapper: ObjectMapper
) : OncePerRequestFilter() {
    override fun doFilterInternal(
        request: HttpServletRequest,
        response: HttpServletResponse,
        filterChain: FilterChain
    ) {
        val token = request.getHeader("Authorization")
            ?.takeIf { it.startsWith(BEARER) }
            ?.removePrefix(BEARER)
        // The login does not read a token, so an old one sent with it does not keep a session alive.
        if (token != null && request.requestURI != LOGIN_PATH) {
            val tokenHash = AdminTokens.hash(token)
            val adminId = try {
                sessions.touch(tokenHash)
            } catch (_: DataAccessException) {
                unavailable(response)
                return
            }
            if (adminId != null) {
                val principal = AdminPrincipal(adminId, tokenHash)
                SecurityContextHolder.getContext().authentication = UsernamePasswordAuthenticationToken(
                    principal,
                    null,
                    listOf(SimpleGrantedAuthority(ADMIN_AUTHORITY))
                )
                if (MDC.get("traceId") != null) MDC.put("userId", principal.toString())
            }
        }
        filterChain.doFilter(request, response)
    }

    private fun unavailable(response: HttpServletResponse) {
        val error = ErrorCode.AUTH_SESSION_UNAVAILABLE
        response.status = error.status
        response.contentType = "application/json;charset=UTF-8"
        objectMapper.writeValue(response.writer, ApiResponse.fail(error.code, error.messageKey))
    }

    companion object {
        const val ADMIN_AUTHORITY = "ROLE_ADMIN"
        const val LOGIN_PATH = "/api/v1/admin/auth/login"
        private const val BEARER = "Bearer "
    }
}
