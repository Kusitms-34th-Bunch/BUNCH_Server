package com.bunch.report.domain

/** What was done about a reported target. The names are those stored. */
enum class ModerationActionType {
    HIDE,
    UNHIDE,
    DELETE,
    DISMISS,

    /** Its writer deleted it before it was handled; the system closed the reports (admin specification 9.3.3). */
    AUTHOR_DELETED,

    /** Its writer withdrew from the service; the system closed the reports. */
    AUTHOR_WITHDRAWN
}
