package com.bunch.admin.controller

import com.bunch.admin.controller.AdminResponses.noStore
import com.bunch.admin.dto.AdminSpotRequest
import com.bunch.admin.service.AdminSpotService
import com.bunch.global.security.AdminPrincipal
import org.springframework.http.MediaType
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestPart
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.multipart.MultipartFile

/** BUNCH SPOT as BUNCH Admin writes it. The admin filter chain lets only an administrator in. */
@RestController
@RequestMapping("/api/v1/admin/spots")
class AdminSpotController(
    private val spots: AdminSpotService
) {
    @PostMapping(consumes = [MediaType.MULTIPART_FORM_DATA_VALUE])
    fun create(
        @RequestPart("spot")
        request: AdminSpotRequest,
        @RequestPart("photo", required = false)
        photo: MultipartFile?
    ) = noStore(spots.create(request, photo))

    @PutMapping("/{spotId}", consumes = [MediaType.MULTIPART_FORM_DATA_VALUE])
    fun update(
        @AuthenticationPrincipal
        admin: AdminPrincipal,
        @PathVariable
        spotId: Long,
        @RequestPart("spot")
        request: AdminSpotRequest,
        @RequestPart("photo", required = false)
        photo: MultipartFile?
    ) = noStore(spots.update(admin.adminId, spotId, request, photo))

    @GetMapping("/{spotId}")
    fun detail(
        @PathVariable
        spotId: Long
    ) = noStore(spots.detail(spotId))
}
