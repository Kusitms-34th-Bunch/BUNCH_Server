package com.bunch.admin.service

import com.bunch.global.exception.BusinessException
import com.bunch.global.exception.ErrorCode
import com.bunch.report.domain.MemberSuspensionRepository
import com.bunch.report.domain.ModerationActionType
import com.bunch.report.domain.ModerationRepository
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Clock
import java.time.temporal.ChronoUnit

/** Releases a suspension of a member before its end (admin specification 9.2.6). */
@Service
class AdminMemberSuspensionService(
    private val suspensions: MemberSuspensionRepository,
    private val moderation: ModerationRepository,
    private val clock: Clock
) {
    @Transactional
    fun release(
        adminId: Long,
        memberId: Long
    ) {
        if (!suspensions.exists(memberId)) throw BusinessException(ErrorCode.RESOURCE_NOT_FOUND)

        val now = clock.instant().truncatedTo(ChronoUnit.MICROS)
        if (!suspensions.release(memberId, now, adminId)) throw BusinessException(ErrorCode.REPORT_STATE_CONFLICT)
        moderation.record(
            ModerationActionType.SUSPEND_RELEASE,
            "MEMBER",
            memberId,
            targetMemberId = memberId,
            reason = null,
            memo = null,
            adminId = adminId,
            createdAt = now
        )
    }
}
