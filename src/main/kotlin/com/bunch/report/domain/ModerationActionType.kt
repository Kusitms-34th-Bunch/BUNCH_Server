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
    AUTHOR_WITHDRAWN,

    /** A bunch was suspended (admin specification 9.3.12); a reported bundle is deleted with it (9.3.18). */
    SUSPEND,

    /** The reports of a bunch that were closed because it was suspended (9.3.18 logic 4). */
    SUSPEND_BULK,

    /** An administrator released a suspension before its end (9.2.10). */
    SUSPEND_RELEASE
}
