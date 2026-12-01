package com.bunch.report.domain

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate
import org.springframework.stereotype.Repository
import java.sql.Timestamp
import java.time.Instant

/**
 * The stored snapshots of the reports. A snapshot is one statement that reads the target and writes it, so it is made
 * the same way when a report is accepted and when an old one is filled in. It is written with SQL and not with
 * entities: the content is put together from several tables into one JSON value.
 */
@Repository
class ReportSnapshotRepository(
    private val jdbc: NamedParameterJdbcTemplate
) {
    /**
     * Holds the members of a report until the transaction ends. A withdrawal locks its member first, so it and a
     * snapshot made under this lock run one after the other: the snapshot reads what the withdrawal left, or the
     * withdrawal removes what the snapshot kept.
     */
    fun lockContentMembers(reportId: Long) {
        lock(CONTENT_MEMBER_LOCK, reportId)
    }

    fun lockProfileMembers(reportId: Long) {
        lock(PROFILE_MEMBER_LOCK, reportId)
    }

    /** Returns whether the snapshot of a report of a bundle or a comment was made now. */
    fun insertContentSnapshot(
        reportId: Long,
        capturedAt: Instant,
        backfilled: Boolean
    ): Boolean = jdbc.update(CONTENT_SNAPSHOT, parameters(reportId, capturedAt, backfilled)) == 1

    fun insertContentMembers(reportId: Long) {
        jdbc.update(CONTENT_MEMBERS, MapSqlParameterSource("reportId", reportId))
    }

    /** Returns whether the snapshot of a report of a bunch was made now. */
    fun insertProfileSnapshot(
        reportId: Long,
        capturedAt: Instant,
        backfilled: Boolean
    ): Boolean = jdbc.update(PROFILE_SNAPSHOT, parameters(reportId, capturedAt, backfilled)) == 1

    fun insertProfileMembers(reportId: Long) {
        jdbc.update(PROFILE_MEMBERS, MapSqlParameterSource("reportId", reportId))
    }

    /** Removes the nickname of the member and the text of the comments they wrote. */
    fun forgetMember(memberId: Long) {
        val parameters = MapSqlParameterSource("memberId", memberId)
        jdbc.update(FORGET_COMMENT, parameters)
        jdbc.update(FORGET_PARENT_COMMENT, parameters)
        jdbc.update(FORGET_NICKNAME, parameters)
    }

    fun findContentReportsWithoutSnapshot(): List<Long> =
        jdbc.jdbcTemplate.queryForList(CONTENT_WITHOUT_SNAPSHOT, Long::class.javaObjectType)

    fun findProfileReportsWithoutSnapshot(): List<Long> =
        jdbc.jdbcTemplate.queryForList(PROFILE_WITHOUT_SNAPSHOT, Long::class.javaObjectType)

    private fun lock(
        sql: String,
        reportId: Long
    ) {
        jdbc.queryForList(sql, MapSqlParameterSource("reportId", reportId), Long::class.javaObjectType)
    }

    private fun parameters(
        reportId: Long,
        capturedAt: Instant,
        backfilled: Boolean
    ) = MapSqlParameterSource()
        .addValue("reportId", reportId)
        .addValue("capturedAt", Timestamp.from(capturedAt))
        .addValue("backfilled", backfilled)

    private companion object {
        // A deleted comment reads as an empty one; it is kept as no text.
        const val CONTENT_SNAPSHOT = """
            INSERT INTO report_snapshots (content_report_id, target_kind, reporter_bunch_name, target_bunch_id,
                target_bunch_name, content, captured_at, backfilled)
            SELECT r.id, r.target_kind, reporter.name,
                CASE r.target_kind WHEN 'BUNDLE' THEN b.bunch_id ELSE c.acting_bunch_id END,
                CASE r.target_kind WHEN 'BUNDLE' THEN owner.name ELSE c.badge_name END,
                CASE
                    WHEN b.id IS NULL THEN '{}'::jsonb
                    WHEN r.target_kind = 'BUNDLE' THEN jsonb_build_object(
                        'title', b.title,
                        'publishedAt', b.published_at,
                        'photoCount', (SELECT count(*) FROM bundle_photos p WHERE p.bundle_id = b.id))
                    ELSE jsonb_build_object(
                        'text', nullif(c.content, ''),
                        'createdAt', c.created_at,
                        'reply', c.parent_id IS NOT NULL,
                        'otherReplyCount', (SELECT count(*) FROM social_comments other
                            WHERE other.parent_id = coalesce(c.parent_id, c.id) AND other.id <> c.id
                                AND other.deleted_at IS NULL),
                        'parent', CASE WHEN parent.id IS NULL THEN NULL ELSE jsonb_build_object(
                            'commentId', parent.id, 'text', nullif(parent.content, ''),
                            'createdAt', parent.created_at, 'bunchName', parent.badge_name) END,
                        'bundle', jsonb_build_object(
                            'bundleId', b.id, 'title', b.title, 'publishedAt', b.published_at,
                            'bunchId', b.bunch_id, 'bunchName', owner.name))
                END,
                :capturedAt, :backfilled
            FROM social_content_reports r
            LEFT JOIN bunches reporter ON reporter.id = r.reporter_bunch_id
            LEFT JOIN social_comments c ON r.target_kind = 'COMMENT' AND c.id = r.target_id
            LEFT JOIN social_comments parent ON parent.id = c.parent_id
            LEFT JOIN bundles b ON b.id = CASE r.target_kind WHEN 'BUNDLE' THEN r.target_id ELSE c.bundle_id END
            LEFT JOIN bunches owner ON owner.id = b.bunch_id
            WHERE r.id = :reportId
            ON CONFLICT (content_report_id) DO NOTHING"""

        // The members a report is about, by role. `r` is the report.
        const val CONTENT_FOUND = """
                SELECT 'REPORTER' AS role, r.reported_by_member_id AS member_id
                UNION
                SELECT 'AUTHOR', c.author_member_id FROM social_comments c
                    WHERE r.target_kind = 'COMMENT' AND c.id = r.target_id
                UNION
                SELECT 'PARENT_AUTHOR', parent.author_member_id FROM social_comments c
                    JOIN social_comments parent ON parent.id = c.parent_id
                    WHERE r.target_kind = 'COMMENT' AND c.id = r.target_id
                UNION
                SELECT 'PARTICIPANT', p.member_id FROM bundle_participants p
                    WHERE r.target_kind = 'BUNDLE' AND p.bundle_id = r.target_id
        """

        const val CONTENT_MEMBERS = """
            INSERT INTO report_snapshot_members (snapshot_id, role, member_id, nickname)
            SELECT s.id, found.role, m.id, m.nickname
            FROM social_content_reports r
            JOIN report_snapshots s ON s.content_report_id = r.id
            CROSS JOIN LATERAL ($CONTENT_FOUND) found
            JOIN members m ON m.id = found.member_id
            WHERE r.id = :reportId"""

        const val CONTENT_MEMBER_LOCK = """
            SELECT m.id
            FROM social_content_reports r
            CROSS JOIN LATERAL ($CONTENT_FOUND) found
            JOIN members m ON m.id = found.member_id
            WHERE r.id = :reportId
            ORDER BY m.id
            FOR SHARE OF m"""

        const val PROFILE_SNAPSHOT = """
            INSERT INTO report_snapshots (profile_report_id, target_kind, reporter_bunch_name, target_bunch_id,
                target_bunch_name, content, captured_at, backfilled)
            SELECT r.id, 'BUNCH', reporter.name, r.target_bunch_id, target.name,
                CASE WHEN target.id IS NULL THEN '{}'::jsonb ELSE jsonb_build_object(
                    'introduction', target.introduction,
                    'visibility', target.visibility,
                    'createdAt', target.created_at,
                    'memberCount', (SELECT count(*) FROM bunch_memberships ms
                        JOIN members member ON member.id = ms.member_id
                        WHERE ms.bunch_id = target.id AND ms.status = 'ACTIVE' AND member.account_status = 'ACTIVE'),
                    'bundleCount', (SELECT count(*) FROM bundles b
                        WHERE b.bunch_id = target.id AND b.status = 'PUBLISHED'),
                    'followerCount', (SELECT count(*) FROM bunch_follows f
                        WHERE f.followed_bunch_id = target.id AND f.status = 'APPROVED'),
                    'blockedByCount', (SELECT count(*) FROM bunch_blocks k
                        WHERE k.blocked_bunch_id = target.id)) END,
                :capturedAt, :backfilled
            FROM bunch_profile_reports r
            LEFT JOIN bunches reporter ON reporter.id = r.reporter_bunch_id
            LEFT JOIN bunches target ON target.id = r.target_bunch_id
            WHERE r.id = :reportId
            ON CONFLICT (profile_report_id) DO NOTHING"""

        // The members a report is about, by role. `r` is the report.
        const val PROFILE_FOUND = """
                SELECT 'REPORTER' AS role, r.reported_by_member_id AS member_id
                UNION
                SELECT 'MAIN_ADMIN', ms.member_id FROM bunch_memberships ms
                    WHERE ms.bunch_id = r.target_bunch_id AND ms.status = 'ACTIVE' AND ms.role = 'OWNER'
        """

        const val PROFILE_MEMBERS = """
            INSERT INTO report_snapshot_members (snapshot_id, role, member_id, nickname)
            SELECT s.id, found.role, m.id, m.nickname
            FROM bunch_profile_reports r
            JOIN report_snapshots s ON s.profile_report_id = r.id
            CROSS JOIN LATERAL ($PROFILE_FOUND) found
            JOIN members m ON m.id = found.member_id
            WHERE r.id = :reportId"""

        const val PROFILE_MEMBER_LOCK = """
            SELECT m.id
            FROM bunch_profile_reports r
            CROSS JOIN LATERAL ($PROFILE_FOUND) found
            JOIN members m ON m.id = found.member_id
            WHERE r.id = :reportId
            ORDER BY m.id
            FOR SHARE OF m"""

        const val FORGET_COMMENT = """
            UPDATE report_snapshots SET content = content - 'text'
            WHERE target_kind = 'COMMENT' AND id IN (
                SELECT snapshot_id FROM report_snapshot_members WHERE member_id = :memberId AND role = 'AUTHOR')"""

        const val FORGET_PARENT_COMMENT = """
            UPDATE report_snapshots SET content = content #- '{parent,text}'
            WHERE target_kind = 'COMMENT' AND id IN (
                SELECT snapshot_id FROM report_snapshot_members
                WHERE member_id = :memberId AND role = 'PARENT_AUTHOR')"""

        const val FORGET_NICKNAME = "UPDATE report_snapshot_members SET nickname = NULL WHERE member_id = :memberId"

        const val CONTENT_WITHOUT_SNAPSHOT = """
            SELECT r.id FROM social_content_reports r
            WHERE NOT EXISTS (SELECT 1 FROM report_snapshots s WHERE s.content_report_id = r.id)
            ORDER BY r.id"""

        const val PROFILE_WITHOUT_SNAPSHOT = """
            SELECT r.id FROM bunch_profile_reports r
            WHERE NOT EXISTS (SELECT 1 FROM report_snapshots s WHERE s.profile_report_id = r.id)
            ORDER BY r.id"""
    }
}
