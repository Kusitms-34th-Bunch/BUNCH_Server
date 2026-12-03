package com.bunch.report.dto

data class ExpiredBunchSuspension(
    val id: Long,
    val bunchId: Long
)

data class ExpiredMemberSuspension(
    val id: Long,
    val memberId: Long
)
