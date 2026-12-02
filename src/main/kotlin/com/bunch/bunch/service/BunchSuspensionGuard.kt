package com.bunch.bunch.service

import com.bunch.bunch.domain.BunchSuspension
import com.bunch.bunch.domain.BunchSuspensionStatusRepository
import com.bunch.bunch.dto.BunchSuspensionNotice
import com.bunch.global.exception.BusinessException
import com.bunch.global.exception.ErrorCode
import org.springframework.stereotype.Component
import java.time.Clock

/** Tells whether a bunch is suspended, and refuses what a suspended bunch may not do (admin specification 9.3.12). */
@Component
class BunchSuspensionGuard(
    private val suspensions: BunchSuspensionStatusRepository,
    private val clock: Clock
) {
    /** The suspension the bunch is under now, or null. */
    fun active(bunchId: Long): BunchSuspension? = suspensions.findActive(bunchId, clock.instant())

    /** Refuses making and publishing a bundle while the bunch is suspended; the answer carries the end. */
    fun requireNotSuspended(bunchId: Long) {
        active(bunchId)?.let { throw BusinessException(ErrorCode.BUNCH_SUSPENDED, BunchSuspensionNotice.from(it)) }
    }
}
