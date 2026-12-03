package com.bunch.report.domain

/** How far a report was handled (admin specification 9.3.1). The names are those stored. */
enum class ReportStatus {
    RECEIVED,
    REVIEWING,
    ACTIONED,
    DISMISSED
}
