package com.bunch.notification.infra

import java.time.Instant

data class ApnsResponse(
    val status: Int,
    val reason: String?,
    val retryAfter: Instant? = null
)
