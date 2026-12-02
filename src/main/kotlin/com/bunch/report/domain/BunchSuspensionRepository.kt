package com.bunch.report.domain

import com.bunch.bunch.domain.BunchReportReason
import com.bunch.report.dto.SuspensionRow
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
    ): SuspensionRow? = jdbc.query(
        """SELECT period, started_at, ends_at FROM bunch_suspensions
            WHERE bunch_id = :bunchId AND released_at IS NULL AND (ends_at IS NULL OR ends_at > :now)""",
        MapSqlParameterSource("bunchId", bunchId).addValue("now", Timestamp.from(now))
    ) { row, _ ->
        SuspensionRow(
            period = SuspensionPeriod.valueOf(row.getString("period")),
            startedAt = row.getTimestamp("started_at").toInstant(),
            endsAt = row.getTimestamp("ends_at")?.toInstant()
        )
    }.singleOrNull()

    /** Suspends a bunch from [startedAt]. A suspension of it that is over by its time but not closed is closed. */
    fun suspend(
        bunchId: Long,
        period: SuspensionPeriod,
        startedAt: Instant,
        reason: BunchReportReason?,
        memo: String?,
        adminId: Long,
        countedBundles: Int
    ) {
        val parameters = MapSqlParameterSource("bunchId", bunchId)
            .addValue("period", period.name)
            .addValue("startedAt", Timestamp.from(startedAt))
            .addValue("endsAt", period.endsAt(startedAt)?.let(Timestamp::from))
            .addValue("reason", reason?.name)
            .addValue("memo", memo)
            .addValue("adminId", adminId)
            .addValue("countedBundles", countedBundles)
        jdbc.update(
            "UPDATE bunch_suspensions SET released_at = :startedAt WHERE bunch_id = :bunchId AND released_at IS NULL",
            parameters
        )
        jdbc.update(
            """INSERT INTO bunch_suspensions
                    (bunch_id, period, started_at, ends_at, reason, memo, admin_id, counted_bundles)
                VALUES (:bunchId, :period, :startedAt, :endsAt, :reason, :memo, :adminId, :countedBundles)""",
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
