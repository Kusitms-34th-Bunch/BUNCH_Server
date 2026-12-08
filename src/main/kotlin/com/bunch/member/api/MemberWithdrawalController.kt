package com.bunch.member.api

import com.bunch.global.common.ApiResponse
import com.bunch.member.api.dto.WithdrawalRequest
import com.bunch.member.application.MemberWithdrawalCoordinator
import com.bunch.member.application.MemberWithdrawalService
import jakarta.validation.Valid
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

@RestController
@RequestMapping("/api/v1/members/me/withdrawal")
class MemberWithdrawalController(
    private val withdrawals: MemberWithdrawalService,
    private val coordinator: MemberWithdrawalCoordinator
) {
    @GetMapping("/check")
    fun check(
        @AuthenticationPrincipal memberId: String
    ) = ApiResponse.ok(withdrawals.check(memberId.toLong()))

    @PostMapping
    fun withdraw(
        @AuthenticationPrincipal memberId: String,
        @Valid @RequestBody(required = false) request: WithdrawalRequest?
    ): ApiResponse<Unit> {
        coordinator.withdraw(memberId.toLong(), request?.appleAuthorizationCode)
        return ApiResponse.empty(Unit)
    }
}
