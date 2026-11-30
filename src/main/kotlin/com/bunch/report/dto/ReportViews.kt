package com.bunch.report.dto

import com.bunch.bunch.domain.BunchReportReason
import com.bunch.report.domain.ReportStatus
import com.bunch.report.domain.ReportTargetType
import java.time.Instant

/** One reported target, with the values of its latest report. */
data class ReportSummary(
    val reportNo: Long,
    val type: ReportTargetType,
    val preview: ReportPreview,
    val authorNickname: String?,
    val bunchName: String?,
    val reason: BunchReportReason,
    val reportCount: Int,
    val status: ReportStatus,
    val latestReportedAt: Instant,
    val deleted: Boolean
)

/** What of the target the list shows; the fields that are not of the type are null. */
data class ReportPreview(
    val text: String?,
    val bundleTitle: String?,
    val photoCount: Int?,
    val introduction: String?
)

/** One report of a target. */
data class ReportEntry(
    val reportNo: Long,
    val reason: BunchReportReason,
    val detail: String?,
    val reporterBunchName: String?,
    val reporterNickname: String?,
    val reportedAt: Instant,
    val status: ReportStatus,
    val reviewedAt: Instant?
)

/** Which target a report number belongs to. [kind] is the kind stored: BUNDLE, COMMENT or BUNCH. */
data class ReportTargetKey(
    val kind: String,
    val targetId: Long
)

/** The numbers of the reports of one target. */
data class ReportTargetState(
    val summary: ReportSummary,
    val receivedCount: Int
)
