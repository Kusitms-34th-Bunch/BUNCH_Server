package com.bunch.report.domain

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate
import org.springframework.stereotype.Repository
import java.sql.Timestamp
import java.time.Instant

/**
 * Removes the report records that are past their retention. The stored snapshot of a report and its members go with
 * the report (V60).
 *
 * The reports of a bundle or a comment that is still hidden are kept: its detail, which is opened by a report, is the
 * only way to show it again.
 */
@Repository
class ReportRetentionRepository(
    private val jdbc: NamedParameterJdbcTemplate
) {
    /** Reports of bundles and comments that were handled before the given time. */
    fun deleteContentReportsHandledBefore(cutoff: Instant): Int = jdbc.update(CONTENT_REPORTS, parameters(cutoff))

    /** Reports of bunches that were handled before the given time. */
    fun deleteProfileReportsHandledBefore(cutoff: Instant): Int = jdbc.update(PROFILE_REPORTS, parameters(cutoff))

    /** The history, made before the given time, of targets that have no report left. */
    fun deleteActionsWithoutReportsBefore(cutoff: Instant): Int = jdbc.update(ACTIONS, parameters(cutoff))

    /** The suspensions of bunches whose last suspension ended before the given time. */
    fun deleteBunchSuspensionsEndedBefore(cutoff: Instant): Int =
        jdbc.update(suspensionsOf("bunch_suspensions", "bunch_id", "NULL::timestamptz"), parameters(cutoff))

    /**
     * The suspensions of members whose last suspension ended before the given time. A suspension for good of a member
     * who withdrew ends when the withdrawal was seen.
     */
    fun deleteMemberSuspensionsEndedBefore(cutoff: Instant): Int =
        jdbc.update(suspensionsOf("member_suspensions", "member_id", "o.withdrawn_seen_at"), parameters(cutoff))

    /** Notes the day a member who is suspended for good was found to have withdrawn. Returns how many were noted. */
    fun markWithdrawnMembers(now: Instant): Int = jdbc.update(
        """UPDATE member_suspensions s SET withdrawn_seen_at = :now
            WHERE s.released_at IS NULL AND s.ends_at IS NULL AND s.withdrawn_seen_at IS NULL
                AND EXISTS (SELECT 1 FROM members m WHERE m.id = s.member_id AND m.account_status = 'WITHDRAWN')""",
        MapSqlParameterSource("now", Timestamp.from(now))
    )

    private fun parameters(cutoff: Instant) = MapSqlParameterSource("cutoff", Timestamp.from(cutoff))

    private companion object {
        // A suspension ends when it is released, or when its time is up. One that has no end yet is not over, and a
        // bunch or member whose last suspension ended a year ago loses all of them (the history is kept for a year
        // after the last release).
        fun suspensionsOf(
            table: String,
            owner: String,
            endOfOneForGood: String
        ) = """
            DELETE FROM $table s
            WHERE NOT EXISTS (
                SELECT 1 FROM $table o
                WHERE o.$owner = s.$owner AND (
                    CASE
                        WHEN o.released_at IS NOT NULL THEN least(o.released_at, coalesce(o.ends_at, o.released_at))
                        WHEN o.ends_at IS NOT NULL THEN o.ends_at
                        ELSE $endOfOneForGood
                    END IS NULL
                    OR CASE
                        WHEN o.released_at IS NOT NULL THEN least(o.released_at, coalesce(o.ends_at, o.released_at))
                        WHEN o.ends_at IS NOT NULL THEN o.ends_at
                        ELSE $endOfOneForGood
                    END >= :cutoff
                )
            )"""

        const val CONTENT_REPORTS = """
            DELETE FROM social_content_reports r
            WHERE r.status IN ('ACTIONED', 'DISMISSED') AND r.reviewed_at < :cutoff
                AND NOT EXISTS (SELECT 1 FROM bundles b
                    WHERE r.target_kind = 'BUNDLE' AND b.id = r.target_id AND b.hidden_at IS NOT NULL)
                AND NOT EXISTS (SELECT 1 FROM social_comments c
                    WHERE r.target_kind = 'COMMENT' AND c.id = r.target_id
                        AND c.hidden_at IS NOT NULL AND c.deleted_at IS NULL)"""

        const val PROFILE_REPORTS = """
            DELETE FROM bunch_profile_reports
            WHERE status IN ('ACTIONED', 'DISMISSED') AND reviewed_at < :cutoff"""

        const val ACTIONS = """
            DELETE FROM moderation_actions a
            WHERE a.created_at < :cutoff
                AND NOT EXISTS (SELECT 1 FROM social_content_reports r
                    WHERE r.target_kind = a.target_kind AND r.target_id = a.target_id)
                AND NOT EXISTS (SELECT 1 FROM bunch_profile_reports r
                    WHERE a.target_kind = 'BUNCH' AND r.target_bunch_id = a.target_id)"""
    }
}
