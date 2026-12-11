package com.bunch.photo.api

import com.bunch.global.common.ApiResponse
import com.bunch.global.exception.BusinessException
import com.bunch.global.exception.ErrorCode
import com.bunch.photo.domain.PhotoSourceType
import com.bunch.photo.domain.UtcOffset
import com.bunch.photo.api.dto.PhotoDateChangeRequest
import com.bunch.photo.api.dto.PhotoDeleteRequest
import com.bunch.photo.api.dto.PhotoUploadRequest
import com.bunch.photo.api.dto.PhotoUploadResponse
import com.bunch.photo.application.PhotoService
import com.bunch.photo.application.PhotoUploadCommand
import org.springframework.http.MediaType
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.ModelAttribute
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RequestPart
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.multipart.MultipartFile

@RestController
@RequestMapping("/api/v1/bunches/{bunchId}/photos")
class PhotoController(
    private val photoService: PhotoService
) {
    @PostMapping(consumes = [MediaType.MULTIPART_FORM_DATA_VALUE])
    fun upload(
        @AuthenticationPrincipal userId: String,
        @PathVariable bunchId: Long,
        @RequestPart photo: MultipartFile,
        @ModelAttribute request: PhotoUploadRequest
    ): ApiResponse<PhotoUploadResponse> {
        val command = toCommand(request, bunchId, userId.toLong())
        val result = photoService.upload(command, photo)
        return ApiResponse.ok(PhotoUploadResponse(result.photoId, result.kind))
    }

    private fun toCommand(
        request: PhotoUploadRequest,
        bunchId: Long,
        memberId: Long
    ) = PhotoUploadCommand(
        bunchId = bunchId,
        memberId = memberId,
        uploadBatchId = request.uploadBatchId,
        capturedDate = request.capturedDate,
        capturedTime = request.capturedTime,
        originalFileHash = request.originalFileHash,
        capturedUtcOffset = checkedUtcOffset(request.capturedUtcOffset),
        sourceType = checkedSourceType(request.sourceType),
        capturedMillis = checkedMillis(request.capturedMillis),
        deviceModel = checkedDeviceModel(request.deviceModel)
    )

    private fun checkedMillis(capturedMillis: String?): Int? {
        val text = capturedMillis?.takeIf { it.isNotEmpty() } ?: return null
        if (!MILLIS.matches(text)) throw BusinessException(ErrorCode.INVALID_INPUT)
        return text.toInt()
    }

    private fun checkedDeviceModel(deviceModel: String?): String? {
        val model = deviceModel?.trim { it.isWhitespace() || it.isISOControl() }?.takeIf { it.isNotEmpty() }
            ?: return null
        if (model.length > MAX_DEVICE_MODEL_LENGTH || model.any { it.isISOControl() }) return null
        return model
    }

    private fun checkedUtcOffset(capturedUtcOffset: String?): String? {
        val offset = capturedUtcOffset?.takeIf { it.isNotEmpty() } ?: return null
        if (!UtcOffset.isValid(offset)) throw BusinessException(ErrorCode.INVALID_INPUT)
        return offset
    }

    private fun checkedSourceType(sourceType: String?): PhotoSourceType? =
        when (sourceType?.takeIf { it.isNotEmpty() }) {
            null, "UNKNOWN" -> null
            "CAMERA" -> PhotoSourceType.CAMERA
            "SCREENSHOT" -> PhotoSourceType.SCREENSHOT
            "SAVED_IMAGE" -> PhotoSourceType.SAVED
            else -> throw BusinessException(ErrorCode.INVALID_INPUT)
        }

    private companion object {
        val MILLIS = Regex("[0-9]{3}")
        const val MAX_DEVICE_MODEL_LENGTH = 64
    }

    @GetMapping
    fun list(
        @AuthenticationPrincipal userId: String,
        @PathVariable bunchId: Long,
        @RequestParam(required = false) memberId: Long?,
        @RequestParam(required = false) cursor: String?,
        @RequestParam(defaultValue = "${PhotoService.DEFAULT_SIZE}") size: Int
    ) = ApiResponse.ok(photoService.list(userId.toLong(), bunchId, memberId, cursor, size))

    @GetMapping("/undated")
    fun listUndated(
        @AuthenticationPrincipal userId: String,
        @PathVariable bunchId: Long,
        @RequestParam(required = false) memberId: Long?,
        @RequestParam(required = false) cursor: String?,
        @RequestParam(defaultValue = "${PhotoService.DEFAULT_SIZE}") size: Int
    ) = ApiResponse.ok(photoService.listUndated(userId.toLong(), bunchId, memberId, cursor, size))

    @GetMapping("/{photoId}")
    fun detail(
        @AuthenticationPrincipal userId: String,
        @PathVariable bunchId: Long,
        @PathVariable photoId: Long
    ) = ApiResponse.ok(photoService.getDetail(userId.toLong(), bunchId, photoId))

    @PostMapping("/date")
    fun changeDate(
        @AuthenticationPrincipal userId: String,
        @PathVariable bunchId: Long,
        @RequestBody request: PhotoDateChangeRequest
    ) = ApiResponse.ok(photoService.changeDate(userId.toLong(), bunchId, request))

    @PostMapping("/delete")
    fun delete(
        @AuthenticationPrincipal userId: String,
        @PathVariable bunchId: Long,
        @RequestBody request: PhotoDeleteRequest
    ) = ApiResponse.ok(photoService.deletePhotos(userId.toLong(), bunchId, request.photoIds))
}
