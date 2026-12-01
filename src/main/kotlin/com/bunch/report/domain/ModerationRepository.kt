package com.bunch.report.domain

import com.bunch.bunch.domain.BunchReportReason
import com.bunch.report.dto.ModerationEntry
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate
import org.springframework.stereotype.Repository
import java.sql.Timestamp
import java.time.Instant

/** The state of the reports that are handled, and the history of what was done (admin specification 9.3.8, 9.3.9). */
@Repository
class ModerationRepository(
    private val jdbc: NamedParameterJdbcTemplate
) {
    /**
     * Gives the reports of a bundle or comment that are not handled yet the state, and returns the reason of the latest
     * of them, or null when there was none. Reports handled before stay as they are. [kind] is BUNDLE or COMMENT.
     */
    fun closeContentReports(
        kind: String,
        targetId: Long,
        status: ReportStatus,
        reviewedAt: Instant
    ): BunchReportReason? = jdbc.query(
        """WITH closed AS (
                UPDATE social_content_reports SET status = :status, reviewed_at = :reviewedAt
                WHERE target_kind = :kind AND target_id = :targetId AND status IN ('RECEIVED', 'REVIEWING')
                RETURNING id, reason, created_at
            )
            SELECT reason FROM closed ORDER BY created_at DESC, id DESC LIMIT 1""",
        MapSqlParameterSource("targetId", targetId)
            .addValue("kind", kind)
            .addValue("status", status.name)
            .addValue("reviewedAt", Timestamp.from(reviewedAt))
    ) { row, _ -> BunchReportReason.valueOf(row.getString("reason")) }.singleOrNull()

    /**
     * The reason most of the reports of a bundle or comment gave, and of those as often given the one given last (admin
     * specification 9.3.14 logic 5). All its reports count, also those handled before.
     */
    fun findMostReportedReason(
        kind: String,
        targetId: Long
    ): BunchReportReason? = jdbc.query(
        """SELECT reason FROM social_content_reports
            WHERE target_kind = :kind AND target_id = :targetId
            GROUP BY reason ORDER BY count(*) DESC, max(created_at) DESC, max(id) DESC LIMIT 1""",
        MapSqlParameterSource("targetId", targetId)
            .addValue("kind", kind)
    ) { row, _ -> BunchReportReason.valueOf(row.getString("reason")) }.singleOrNull()

    /** The reports of a target that no one has looked at are now being looked at. */
    fun startReview(
        kind: String,
        targetId: Long
    ) {
        val sql = if (kind == "BUNCH") START_PROFILE_REVIEW else START_CONTENT_REVIEW
        jdbc.update(sql, MapSqlParameterSource("kind", kind).addValue("targetId", targetId))
    }

    fun record(
        action: ModerationActionType,
        kind: String,
        targetId: Long,
        targetMemberId: Long?,
        reason: BunchReportReason?,
        memo: String?,
        adminId: Long,
        createdAt: Instant
    ) {
        jdbc.update(
            """INSERT INTO moderation_actions
                    (action, target_kind, target_id, target_member_id, reason, memo, admin_id, created_at)
                VALUES (:action, :kind, :targetId, :memberId, :reason, :memo, :adminId, :createdAt)""",
            MapSqlParameterSource("action", action.name)
                .addValue("kind", kind)
                .addValue("targetId", targetId)
                .addValue("memberId", targetMemberId)
                .addValue("reason", reason?.name)
                .addValue("memo", memo)
                .addValue("adminId", adminId)
                .addValue("createdAt", Timestamp.from(createdAt))
        )
    }

    /** The history of a target, the latest first. [kind] is the kind stored with the reports. */
    fun findHistory(
        kind: String,
        targetId: Long
    ): List<ModerationEntry> = jdbc.query(
        """SELECT action, reason, memo, created_at FROM moderation_actions
            WHERE target_kind = :kind AND target_id = :targetId ORDER BY created_at DESC, id DESC""",
        MapSqlParameterSource("kind", kind).addValue("targetId", targetId)
    ) { row, _ ->
        ModerationEntry(
            action = ModerationActionType.valueOf(row.getString("action")),
            reason = row.getString("reason")?.let(BunchReportReason::valueOf),
            memo = row.getString("memo"),
            createdAt = row.getTimestamp("created_at").toInstant()
        )
    }

    /**
     * Marks the reports of the bundles and comments that are gone as handled, and notes it once for each target
     * (9.3.3). Returns how many targets there were.
     */
    fun closeReportsOfRemovedContent(now: Instant): Int =
        jdbc.update(CLOSE_REMOVED_CONTENT, MapSqlParameterSource("now", Timestamp.from(now)))

    /** The same for the reports of the bunches that are gone. */
    fun closeReportsOfRemovedBunches(now: Instant): Int =
        jdbc.update(CLOSE_REMOVED_BUNCHES, MapSqlParameterSource("now", Timestamp.from(now)))

    private companion object {
        const val START_CONTENT_REVIEW = """
            UPDATE social_content_reports SET status = 'REVIEWING'
            WHERE target_kind = :kind AND target_id = :targetId AND status = 'RECEIVED'"""

        const val START_PROFILE_REVIEW = """
            UPDATE bunch_profile_reports SET status = 'REVIEWING'
            WHERE target_bunch_id = :targetId AND status = 'RECEIVED'"""

        const val CLOSE_REMOVED_CONTENT = """
            WITH closed AS (
                UPDATE social_content_reports r SET status = 'ACTIONED', reviewed_at = :now
                WHERE r.status IN ('RECEIVED', 'REVIEWING') AND (
                    (r.target_kind = 'BUNDLE' AND NOT EXISTS (SELECT 1 FROM bundles b WHERE b.id = r.target_id))
                    OR (r.target_kind = 'COMMENT' AND NOT EXISTS (SELECT 1 FROM social_comments c
                        WHERE c.id = r.target_id AND c.deleted_at IS NULL)))
                RETURNING r.id, r.target_kind, r.target_id, r.reason, r.created_at
            )
            INSERT INTO moderation_actions (action, target_kind, target_id, target_member_id, reason, created_at)
            SELECT DISTINCT ON (closed.target_kind, closed.target_id)
                CASE WHEN writer.account_status = 'WITHDRAWN' THEN 'AUTHOR_WITHDRAWN' ELSE 'AUTHOR_DELETED' END,
                closed.target_kind, closed.target_id, m.member_id, closed.reason, :now
            FROM closed
            LEFT JOIN report_snapshots s ON s.content_report_id = closed.id
            LEFT JOIN report_snapshot_members m ON m.snapshot_id = s.id AND m.role = 'AUTHOR'
            LEFT JOIN members writer ON writer.id = m.member_id
            ORDER BY closed.target_kind, closed.target_id, closed.created_at DESC, closed.id DESC"""

        const val CLOSE_REMOVED_BUNCHES = """
            WITH closed AS (
                UPDATE bunch_profile_reports r SET status = 'ACTIONED', reviewed_at = :now
                WHERE r.status IN ('RECEIVED', 'REVIEWING')
                    AND NOT EXISTS (SELECT 1 FROM bunches b WHERE b.id = r.target_bunch_id)
                RETURNING r.id, r.target_bunch_id, r.reason, r.created_at
            )
            INSERT INTO moderation_actions (action, target_kind, target_id, reason, created_at)
            SELECT DISTINCT ON (closed.target_bunch_id)
                'AUTHOR_DELETED', 'BUNCH', closed.target_bunch_id, closed.reason, :now
            FROM closed
            ORDER BY closed.target_bunch_id, closed.created_at DESC, closed.id DESC"""
    }
}
