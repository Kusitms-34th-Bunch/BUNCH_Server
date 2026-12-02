package com.bunch.admin.controller

import com.bunch.admin.controller.AdminResponses.noStore
import com.bunch.admin.service.AdminMemberSuspensionService
import com.bunch.global.common.ApiResponse
import com.bunch.global.security.AdminPrincipal
import org.springframework.http.ResponseEntity
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

/** The members as BUNCH Admin manages them. The admin filter chain lets only an administrator in. */
@RestController
@RequestMapping("/api/v1/admin/members")
class AdminMemberController(
    private val suspensions: AdminMemberSuspensionService
) {
    @PostMapping("/{memberId}/suspension/release")
    fun release(
        @AuthenticationPrincipal
        admin: AdminPrincipal,
        @PathVariable
        memberId: Long
    ): ResponseEntity<ApiResponse<Unit?>> {
        suspensions.release(admin.adminId, memberId)
        return noStore(null)
    }
}
