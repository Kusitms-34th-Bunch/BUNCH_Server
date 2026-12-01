package com.bunch.admin.controller

import com.bunch.admin.controller.AdminResponses.noStore
import com.bunch.admin.service.AdminBunchSuspensionService
import com.bunch.global.common.ApiResponse
import com.bunch.global.security.AdminPrincipal
import org.springframework.http.ResponseEntity
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

/** The bunches as BUNCH Admin manages them. The admin filter chain lets only an administrator in. */
@RestController
@RequestMapping("/api/v1/admin/bunches")
class AdminBunchController(
    private val suspensions: AdminBunchSuspensionService
) {
    @PostMapping("/{bunchId}/suspension/release")
    fun release(
        @AuthenticationPrincipal
        admin: AdminPrincipal,
        @PathVariable
        bunchId: Long
    ): ResponseEntity<ApiResponse<Unit?>> {
        suspensions.release(admin.adminId, bunchId)
        return noStore(null)
    }
}
