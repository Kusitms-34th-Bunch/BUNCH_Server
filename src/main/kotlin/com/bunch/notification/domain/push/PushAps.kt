package com.bunch.notification.domain.push

data class PushAps(
    val alert: PushAlert,
    val sound: String = "default"
)
