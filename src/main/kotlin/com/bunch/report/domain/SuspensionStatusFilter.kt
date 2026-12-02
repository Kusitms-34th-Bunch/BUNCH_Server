package com.bunch.report.domain

/** Which of those that were ever suspended a list shows (admin specification 9.2.2). */
enum class SuspensionStatusFilter {
    ALL,
    SUSPENDED,

    /** Released by an administrator, or over by its time. */
    RELEASED
}
