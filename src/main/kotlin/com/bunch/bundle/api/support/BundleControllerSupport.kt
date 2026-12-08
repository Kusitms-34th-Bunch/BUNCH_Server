package com.bunch.bundle.api.support

import com.bunch.bundle.api.dto.BundleActor
import com.bunch.global.exception.BusinessException
import com.bunch.global.exception.ErrorCode
import com.bunch.global.security.JwtSessionDetails
import org.springframework.security.core.Authentication
import java.util.UUID

internal object BundleControllerSupport {
    fun userId(authentication: Authentication): Long = authentication.principal.toString().toLong()

    fun actor(authentication: Authentication): BundleActor {
        val session = (authentication.details as? JwtSessionDetails)?.sessionId
            ?: throw BusinessException(ErrorCode.UNAUTHORIZED)
        return BundleActor(userId(authentication), session)
    }

    fun correlation(value: UUID?): String = (value ?: UUID.randomUUID()).toString()
}
