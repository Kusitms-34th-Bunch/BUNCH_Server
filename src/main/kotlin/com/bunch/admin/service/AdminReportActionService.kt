package com.bunch.admin.service

import com.bunch.bunch.domain.BunchReportPolicy
import com.bunch.bunch.domain.BunchRepository
import com.bunch.bundle.domain.Bundle
import com.bunch.bundle.domain.BundleRepository
import com.bunch.bundle.service.BundleService
import com.bunch.global.exception.BusinessException
import com.bunch.global.exception.ErrorCode
import com.bunch.report.domain.ModerationActionType
import com.bunch.report.domain.ModerationRepository
import com.bunch.report.domain.ReportQueryRepository
import com.bunch.report.domain.ReportStatus
import com.bunch.social.domain.SocialCommentRepository
import com.bunch.social.service.SocialCommentService
import jakarta.persistence.EntityManager
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Clock
import java.time.temporal.ChronoUnit
import java.util.UUID

/**
 * Handles a reported bundle, comment or reply (admin specification 9.3.5, 9.3.9). Every action locks the target the
 * way a report of it does, so it is handled once also when two administrators act at the same time.
 */
@Service
class AdminReportActionService(
    private val reports: ReportQueryRepository,
    private val moderation: ModerationRepository,
    private val comments: SocialCommentRepository,
    private val commentService: SocialCommentService,
    private val bundles: BundleRepository,
    private val bundleService: BundleService,
    private val bunches: BunchRepository,
    private val entityManager: EntityManager,
    private val clock: Clock
) {
    /**
     * Hides, deletes or dismisses the reported target, and gives all its reports that are not handled yet the result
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
            ModerationActionType.UNHIDE,
            ModerationActionType.AUTHOR_DELETED,
            ModerationActionType.AUTHOR_WITHDRAWN -> fail(ErrorCode.INVALID_INPUT)
        }
        val target = lockedTarget(reportNo)

        val now = clock.instant().truncatedTo(ChronoUnit.MICROS)
        val latest = moderation.closeContentReports(target.kind, target.id, status, now)
            ?: fail(ErrorCode.REPORT_STATE_CONFLICT)
        // What hides or deletes is noted with the reason reported most (9.3.14 logic 5); a dismissal is not told of.
        val reason = if (action == ModerationActionType.DISMISS) {
            latest
        } else {
            moderation.findMostReportedReason(target.kind, target.id)
        }
        moderation.record(action, target.kind, target.id, target.memberId, reason, note, adminId, now)

        when (action) {
            ModerationActionType.HIDE -> target.setHidden(true)
            ModerationActionType.DELETE -> target.delete()
            else -> Unit
        }
    }

    /** Shows a hidden target again (9.3.5 logic 3). Its reports stay handled. */
    @Transactional
    fun unhide(
        adminId: Long,
        reportNo: Long
    ) {
        val target = lockedTarget(reportNo)
        if (!target.hidden) fail(ErrorCode.REPORT_STATE_CONFLICT)

        val now = clock.instant().truncatedTo(ChronoUnit.MICROS)
        target.setHidden(false)
        moderation.record(
            ModerationActionType.UNHIDE,
            target.kind,
            target.id,
            target.memberId,
            reason = null,
            memo = null,
            adminId = adminId,
            createdAt = now
        )
    }

    private fun lockedTarget(reportNo: Long): Target {
        val key = reports.findTargetKey(reportNo) ?: fail(ErrorCode.RESOURCE_NOT_FOUND)

        return when (key.kind) {
            COMMENT -> lockedComment(key.targetId)
            BUNDLE -> lockedBundle(key.targetId)
            // A reported bunch is handled in its own way.
            else -> fail(ErrorCode.INVALID_INPUT)
        }
    }

    // The order of the locks of a report: the bunch of the bundle, the bundle, the comment.
    private fun lockedComment(commentId: Long): Target {
        // A comment that is gone with its bundle cannot be handled any more, and neither can a deleted one.
        val found = comments.findById(commentId).orElse(null) ?: fail(ErrorCode.REPORT_STATE_CONFLICT)
        lockBundle(found.bundleId)
        val locked = comments.findLocked(found.bundleId, found.id) ?: fail(ErrorCode.REPORT_STATE_CONFLICT)
        // It may have changed while the locks were waited for.
        entityManager.refresh(locked)
        if (locked.deletedAt != null) fail(ErrorCode.REPORT_STATE_CONFLICT)

        return Target(
            kind = COMMENT,
            id = locked.id,
            memberId = locked.authorMemberId,
            hidden = locked.hiddenAt != null,
            setHidden = { commentService.setHiddenForModeration(locked.id, it) },
            delete = { commentService.deleteForModeration(locked.id) }
        )
    }

    private fun lockedBundle(bundleId: Long): Target {
        val bundle = lockBundle(bundleId)

        return Target(
            kind = BUNDLE,
            id = bundle.id,
            // A bundle is of its bunch, not of one member (9.3.14).
            memberId = null,
            hidden = bundle.hiddenAt != null,
            setHidden = { bundleService.setHiddenForModeration(bundle.id, it) },
            delete = { bundleService.deleteForModeration(bundle.id, UUID.randomUUID().toString()) }
        )
    }

    private fun lockBundle(bundleId: Long): Bundle {
        val bunchId = bundles.findBunchId(bundleId) ?: fail(ErrorCode.REPORT_STATE_CONFLICT)
        bunches.findLocked(bunchId) ?: fail(ErrorCode.REPORT_STATE_CONFLICT)
        val bundle = bundles.findLocked(bundleId) ?: fail(ErrorCode.REPORT_STATE_CONFLICT)
        entityManager.refresh(bundle)
        return bundle
    }

    private fun fail(code: ErrorCode): Nothing = throw BusinessException(code)

    private class Target(
        val kind: String,
        val id: Long,
        val memberId: Long?,
        val hidden: Boolean,
        val setHidden: (Boolean) -> Unit,
        val delete: () -> Unit
    )

    private companion object {
        const val COMMENT = "COMMENT"
        const val BUNDLE = "BUNDLE"
    }
}
