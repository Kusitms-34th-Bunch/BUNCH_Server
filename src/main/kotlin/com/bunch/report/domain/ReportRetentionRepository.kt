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

    private fun parameters(cutoff: Instant) = MapSqlParameterSource("cutoff", Timestamp.from(cutoff))

    private companion object {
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
