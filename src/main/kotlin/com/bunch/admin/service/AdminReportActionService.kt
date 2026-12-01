package com.bunch.admin.service

import com.bunch.bunch.domain.BunchReportPolicy
import com.bunch.bunch.domain.BunchRepository
import com.bunch.bundle.domain.BundleRepository
import com.bunch.global.exception.BusinessException
import com.bunch.global.exception.ErrorCode
import com.bunch.report.domain.ModerationActionType
import com.bunch.report.domain.ModerationRepository
import com.bunch.report.domain.ReportQueryRepository
import com.bunch.report.domain.ReportStatus
import com.bunch.social.domain.SocialComment
import com.bunch.social.domain.SocialCommentRepository
import com.bunch.social.service.SocialCommentService
import jakarta.persistence.EntityManager
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Clock
import java.time.temporal.ChronoUnit

/**
 * Handles a reported comment or reply (admin specification 9.3.9). Every action locks the comment the way a report of
 * it does, so a comment is handled once also when two administrators act at the same time.
 */
@Service
class AdminReportActionService(
    private val reports: ReportQueryRepository,
    private val moderation: ModerationRepository,
    private val comments: SocialCommentRepository,
    private val commentService: SocialCommentService,
    private val bundles: BundleRepository,
    private val bunches: BunchRepository,
    private val entityManager: EntityManager,
    private val clock: Clock
) {
    /**
     * Hides, deletes or dismisses the reported comment, and gives all its reports that are not handled yet the result
     * (logic 1). Only [ModerationActionType.HIDE], [ModerationActionType.DELETE] and [ModerationActionType.DISMISS] can
     * be asked for.
     */
    @Transactional
    fun act(
        adminId: Long,
        reportNo: Long,
        action: ModerationActionType,
        memo: String?
    ) {
        val note = BunchReportPolicy.note(memo)
        val status = when (action) {
            ModerationActionType.HIDE, ModerationActionType.DELETE -> ReportStatus.ACTIONED
            ModerationActionType.DISMISS -> ReportStatus.DISMISSED
            ModerationActionType.UNHIDE, ModerationActionType.AUTHOR_DELETED -> fail(ErrorCode.INVALID_INPUT)
        }
        val comment = lockedComment(reportNo)
        if (comment.deletedAt != null) fail(ErrorCode.REPORT_STATE_CONFLICT)

        val now = clock.instant().truncatedTo(ChronoUnit.MICROS)
        val latest = moderation.closeCommentReports(comment.id, status, now) ?: fail(ErrorCode.REPORT_STATE_CONFLICT)
        // What hides or deletes is noted with the reason reported most (9.3.14 logic 5); a dismissal is not told of.
        val reason =
            if (action == ModerationActionType.DISMISS) latest else moderation.findMostReportedReason(comment.id)
        moderation.record(action, comment.id, comment.authorMemberId, reason, note, adminId, now)

        when (action) {
            ModerationActionType.HIDE -> commentService.setHiddenForModeration(comment.id, hidden = true)
            ModerationActionType.DELETE -> commentService.deleteForModeration(comment.id)
            else -> Unit
        }
    }

    /** Shows a hidden comment again (logic 5). Its reports stay handled. */
    @Transactional
    fun unhide(
        adminId: Long,
        reportNo: Long
    ) {
        val comment = lockedComment(reportNo)
        if (comment.deletedAt != null || comment.hiddenAt == null) fail(ErrorCode.REPORT_STATE_CONFLICT)

        val now = clock.instant().truncatedTo(ChronoUnit.MICROS)
        commentService.setHiddenForModeration(comment.id, hidden = false)
        moderation.record(
            ModerationActionType.UNHIDE,
            comment.id,
            comment.authorMemberId,
            reason = null,
            memo = null,
            adminId = adminId,
            createdAt = now
        )
    }

    // The order of the locks of a report of a comment: the bunch of the bundle, the bundle, the comment.
    private fun lockedComment(reportNo: Long): SocialComment {
        val key = reports.findTargetKey(reportNo) ?: fail(ErrorCode.RESOURCE_NOT_FOUND)
        if (key.kind != COMMENT) fail(ErrorCode.INVALID_INPUT)
        // A comment that is gone with its bundle cannot be handled any more.
        val found = comments.findById(key.targetId).orElse(null) ?: fail(ErrorCode.REPORT_STATE_CONFLICT)
        val bunchId = bundles.findBunchId(found.bundleId) ?: fail(ErrorCode.REPORT_STATE_CONFLICT)
        bunches.findLocked(bunchId) ?: fail(ErrorCode.REPORT_STATE_CONFLICT)
        bundles.findLocked(found.bundleId) ?: fail(ErrorCode.REPORT_STATE_CONFLICT)
        val locked = comments.findLocked(found.bundleId, found.id) ?: fail(ErrorCode.REPORT_STATE_CONFLICT)
        // It may have changed while the locks were waited for.
        entityManager.refresh(locked)

        return locked
    }

    private fun fail(code: ErrorCode): Nothing = throw BusinessException(code)

    private companion object {
        const val COMMENT = "COMMENT"
    }
}
