package com.bunch.report.domain

import com.bunch.bunch.domain.BunchReportReason
import com.bunch.report.dto.BunchSuspensionRow
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate
import org.springframework.stereotype.Repository
import java.sql.Timestamp
import java.time.Instant

/** The suspensions of bunches (admin specification 9.3.12, 9.3.20). */
@Repository
class BunchSuspensionRepository(
    private val jdbc: NamedParameterJdbcTemplate
) {
    /** The suspension a bunch is under at [now], or null. It is not over until its end or until it is released. */
    fun findActive(
        bunchId: Long,
        now: Instant
    ): BunchSuspensionRow? = jdbc.query(
        """SELECT period, started_at, ends_at FROM bunch_suspensions
            WHERE bunch_id = :bunchId AND released_at IS NULL AND (ends_at IS NULL OR ends_at > :now)""",
        MapSqlParameterSource("bunchId", bunchId).addValue("now", Timestamp.from(now))
    ) { row, _ ->
        BunchSuspensionRow(
            period = SuspensionPeriod.valueOf(row.getString("period")),
            startedAt = row.getTimestamp("started_at").toInstant(),
            endsAt = row.getTimestamp("ends_at")?.toInstant()
        )
    }.singleOrNull()

    /** Suspends a bunch from [startedAt]. One that is under a suspension already is given a new one in its place. */
    fun suspend(
        bunchId: Long,
        period: SuspensionPeriod,
        startedAt: Instant,
        reason: BunchReportReason?,
        memo: String?,
        adminId: Long
    ) {
        val parameters = MapSqlParameterSource("bunchId", bunchId)
            .addValue("period", period.name)
            .addValue("startedAt", Timestamp.from(startedAt))
            .addValue("endsAt", period.endsAt(startedAt)?.let(Timestamp::from))
            .addValue("reason", reason?.name)
            .addValue("memo", memo)
            .addValue("adminId", adminId)
        jdbc.update(
            "UPDATE bunch_suspensions SET released_at = :startedAt WHERE bunch_id = :bunchId AND released_at IS NULL",
            parameters
        )
        jdbc.update(
            """INSERT INTO bunch_suspensions (bunch_id, period, started_at, ends_at, reason, memo, admin_id)
                VALUES (:bunchId, :period, :startedAt, :endsAt, :reason, :memo, :adminId)""",
            parameters
        )
    }

    /** Releases the suspension a bunch is under at [now]. Returns false when there is none. */
    fun release(
        bunchId: Long,
        now: Instant,
        adminId: Long
    ): Boolean = jdbc.update(
        """UPDATE bunch_suspensions SET released_at = :now, released_by = :adminId
            WHERE bunch_id = :bunchId AND released_at IS NULL AND (ends_at IS NULL OR ends_at > :now)""",
        MapSqlParameterSource("bunchId", bunchId)
            .addValue("now", Timestamp.from(now))
            .addValue("adminId", adminId)
    ) == 1
}
