package com.bunch.bunch.domain

import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Query
import java.time.Instant

interface BunchSuspensionStatusRepository : JpaRepository<BunchSuspension, Long> {
    @Query(
        "select suspension from BunchSuspension suspension where suspension.bunchId = :bunchId " +
            "and suspension.releasedAt is null and (suspension.endsAt is null or suspension.endsAt > :now)"
    )
    fun findActive(bunchId: Long, now: Instant): BunchSuspension?
}
