package com.bunch.report.domain

/** How a handled target was handled, which the list narrows the handled ones by (admin specification 9.3.2 logic 3). */
enum class ReportResult {
    /** Hidden now: one that was shown again is not. */
    HIDDEN,
    DELETED,

    /** A suspension, and the reports a suspension closed with it. */
    SUSPENDED,

    /** Closed by itself: its writer deleted it or withdrew, or the bunch was deleted (9.3.3). */
    AUTO
}
