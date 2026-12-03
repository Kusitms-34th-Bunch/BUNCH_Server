package com.bunch.report.domain

/**
 * The numbers of a bunch that a report shows (admin specification 9.3.11), counted the same way for the stored
 * snapshot and for the live detail. Each is a column over a bunch joined with the alias `target`.
 */
internal object BunchCountSql {
    const val MEMBERS = """(SELECT count(*) FROM bunch_memberships ms
        JOIN members member ON member.id = ms.member_id
        WHERE ms.bunch_id = target.id AND ms.status = 'ACTIVE' AND member.account_status = 'ACTIVE')"""

    const val PUBLISHED_BUNDLES = """(SELECT count(*) FROM bundles b
        WHERE b.bunch_id = target.id AND b.status = 'PUBLISHED')"""

    const val FOLLOWERS = """(SELECT count(*) FROM bunch_follows f
        WHERE f.followed_bunch_id = target.id AND f.status = 'APPROVED')"""

    const val BLOCKED_BY = """(SELECT count(*) FROM bunch_blocks k WHERE k.blocked_bunch_id = target.id)"""
}
