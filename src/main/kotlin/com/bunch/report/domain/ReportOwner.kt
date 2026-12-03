package com.bunch.report.domain

/**
 * Whose received reports are read (admin specification 9.2.5, 9.2.9): those of the comments and replies a member wrote,
 * or those of the bundles of a bunch. The reports of a bunch itself are not among them (9.2.8 logic 1).
 */
enum class ReportOwner {
    MEMBER,
    BUNCH
}
