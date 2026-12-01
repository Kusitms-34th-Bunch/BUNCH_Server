package com.bunch.report.domain

/** What was reported, as the admin list shows it (admin specification 9.3.2). A reply is told apart from a comment. */
enum class ReportTargetType {
    BUNDLE,
    COMMENT,
    REPLY,
    BUNCH
}
