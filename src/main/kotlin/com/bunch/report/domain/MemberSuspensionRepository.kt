package com.bunch.report.domain

import com.bunch.bunch.domain.BunchReportReason
import com.bunch.report.dto.SuspensionRow
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate
import org.springframework.stereotype.Repository
import java.sql.Timestamp
import java.time.Instant

/** The suspensions of members (admin specification 9.3.9, 9.3.20). */
@Repository
class MemberSuspensionRepository(
    private val jdbc: NamedParameterJdbcTemplate
) {
    /** The suspension a member is under at [now], or null. It is not over until its end or until it is released. */
    fun findActive(
        memberId: Long,
        now: Instant
    ): SuspensionRow? = jdbc.query(
        """SELECT period, started_at, ends_at FROM member_suspensions
            WHERE member_id = :memberId AND released_at IS NULL AND (ends_at IS NULL OR ends_at > :now)""",
        MapSqlParameterSource("memberId", memberId).addValue("now", Timestamp.from(now))
    ) { row, _ ->
        SuspensionRow(
            period = SuspensionPeriod.valueOf(row.getString("period")),
            startedAt = row.getTimestamp("started_at").toInstant(),
            endsAt = row.getTimestamp("ends_at")?.toInstant()
        )
    }.singleOrNull()

    /** Whether the member is there and has not withdrawn; a member who withdrew cannot be suspended (9.3.20). */
    fun isActiveAccount(memberId: Long): Boolean = jdbc.queryForObject(
        "SELECT EXISTS (SELECT 1 FROM members WHERE id = :id AND account_status <> 'WITHDRAWN')",
        MapSqlParameterSource("id", memberId),
        Boolean::class.java
    )!!

    fun exists(memberId: Long): Boolean = jdbc.queryForObject(
        "SELECT EXISTS (SELECT 1 FROM members WHERE id = :id)",
        MapSqlParameterSource("id", memberId),
        Boolean::class.java
    )!!

    /** Suspends a member from [startedAt]. One that is under a suspension already is given a new one in its place. */
    fun suspend(
        memberId: Long,
        period: SuspensionPeriod,
        startedAt: Instant,
        reason: BunchReportReason?,
        memo: String?,
        adminId: Long
    ) {
        val parameters = MapSqlParameterSource("memberId", memberId)
            .addValue("period", period.name)
            .addValue("startedAt", Timestamp.from(startedAt))
            .addValue("endsAt", period.endsAt(startedAt)?.let(Timestamp::from))
            .addValue("reason", reason?.name)
            .addValue("memo", memo)
            .addValue("adminId", adminId)
        jdbc.update(
            "UPDATE member_suspensions SET released_at = :startedAt " +
                "WHERE member_id = :memberId AND released_at IS NULL",
            parameters
        )
        jdbc.update(
            """INSERT INTO member_suspensions (member_id, period, started_at, ends_at, reason, memo, admin_id)
                VALUES (:memberId, :period, :startedAt, :endsAt, :reason, :memo, :adminId)""",
            parameters
        )
    }

    /** Releases the suspension a member is under at [now]. Returns false when there is none. */
    fun release(
        memberId: Long,
        now: Instant,
        adminId: Long
    ): Boolean = jdbc.update(
        """UPDATE member_suspensions SET released_at = :now, released_by = :adminId
            WHERE member_id = :memberId AND released_at IS NULL AND (ends_at IS NULL OR ends_at > :now)""",
        MapSqlParameterSource("memberId", memberId)
            .addValue("now", Timestamp.from(now))
            .addValue("adminId", adminId)
    ) == 1
}
