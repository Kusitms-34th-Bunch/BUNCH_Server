package com.bunch.report.dto

import com.bunch.bunch.domain.BunchReportReason
import com.bunch.report.domain.ModerationActionType
import java.time.Instant

/** One line of the history of a target. The memo is for administrators only. */
data class ModerationEntry(
    val action: ModerationActionType,
    val reason: BunchReportReason?,
    val memo: String?,
    val createdAt: Instant
)
