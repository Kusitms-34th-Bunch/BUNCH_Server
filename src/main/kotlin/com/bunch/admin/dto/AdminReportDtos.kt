package com.bunch.admin.dto

import com.bunch.report.domain.ReportStatus
import com.bunch.report.domain.ReportTargetType
import com.bunch.report.dto.ReportEntry
import com.bunch.report.dto.ReportSummary
import java.time.Instant

data class AdminReportListResponse(
    val items: List<ReportSummary>,
    val totalCount: Long,
    val statusCounts: Map<ReportStatus, Long>,
    val page: Int,
    val size: Int
)

data class AdminPendingReportResponse(
    val count: Long
)

data class AdminReportHistoryResponse(
    val reports: List<ReportEntry>
)

/** The detail of a reported target. One of [bundle], [comment] and [bunch] is set, by the type. */
data class AdminReportDetailResponse(
    val reportNo: Long,
    val type: ReportTargetType,
    val status: ReportStatus,
    val reportCount: Int,
    val receivedCount: Int,
    val deleted: Boolean,
    val latestReport: ReportEntry,
    val bundle: AdminBundleTarget? = null,
    val comment: AdminCommentTarget? = null,
    val bunch: AdminBunchTarget? = null
)

data class AdminBundleTarget(
    val title: String?,
    val bunchName: String?,
    val bunchImageUrl: String?,
    val publishedAt: Instant?,
    val participantNicknames: List<String?>,
    val photoCount: Int?,
    val thumbnailUrls: List<String>
)

data class AdminCommentTarget(
    val bundle: AdminBundleLine,
    val comments: List<AdminComment>,
    val otherReplyCount: Int?
)

data class AdminBundleLine(
    val title: String?,
    val bunchName: String?,
    val publishedAt: Instant?
)

/** The original comment, or the reported reply under it. */
data class AdminComment(
    val type: ReportTargetType,
    val authorNickname: String?,
    val authorImageUrl: String?,
    val bunchName: String?,
    val createdAt: Instant?,
    val content: String?,
    val reported: Boolean,
    val deleted: Boolean
)

data class AdminBunchTarget(
    val name: String?,
    val imageUrl: String?,
    val visibility: String?,
    val introduction: String?,
    val createdAt: Instant?,
    val memberCount: Int?,
    val bundleCount: Int?,
    val followerCount: Int?,
    val blockedByCount: Int?,
    val mainAdminNickname: String?
)
