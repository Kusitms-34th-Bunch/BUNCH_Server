package com.bunch.admin.controller

import com.bunch.admin.dto.AdminLoginRequest
import com.bunch.admin.dto.AdminLoginResponse
import com.bunch.admin.dto.AdminProfileResponse
import com.bunch.admin.service.AdminAuthService
import com.bunch.global.common.ApiResponse
import com.bunch.global.security.AdminPrincipal
import jakarta.servlet.http.HttpServletRequest
import jakarta.validation.Valid
import org.springframework.http.CacheControl
import org.springframework.http.ResponseEntity
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

@RestController
@RequestMapping("/api/v1/admin")
class AdminAuthController(
    private val auth: AdminAuthService
) {
    @PostMapping("/auth/login")
    fun login(
        @Valid
        @RequestBody
        body: AdminLoginRequest,
        request: HttpServletRequest
    ): ResponseEntity<ApiResponse<AdminLoginResponse>> =
        noStore(auth.login(body.username, body.password, AdminClientAddress.of(request)))

    @PostMapping("/auth/logout")
    fun logout(
        @AuthenticationPrincipal
        admin: AdminPrincipal
    ): ResponseEntity<ApiResponse<Unit?>> {
        auth.logout(admin.tokenHash)
        return noStore(null)
    }

    @GetMapping("/me")
    fun me(
        @AuthenticationPrincipal
        admin: AdminPrincipal
    ): ResponseEntity<ApiResponse<AdminProfileResponse>> = noStore(auth.profile(admin.adminId))

    private fun <T> noStore(data: T): ResponseEntity<ApiResponse<T>> =
        ResponseEntity.ok()
            .cacheControl(CacheControl.noStore())
            .body(ApiResponse.ok(data))
}
