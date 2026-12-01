package com.bunch.report.domain

import java.time.Instant
import java.time.ZoneId

/** How long a bunch is suspended (admin specification 9.3.20 logic 1). */
enum class SuspensionPeriod(
    private val days: Int?
) {
    DAYS_7(7),
    DAYS_30(30),
    PERMANENT(null);

    /**
     * When the suspension ends: the day it starts is the first day, and it ends at 23:59 of the last day in Korea
     * (logic 2: started on 11.01, 30 days end on 11.30 at 23:59). The end is the last second of that minute. Null for
     * a suspension for good.
     */
    fun endsAt(startedAt: Instant): Instant? = days?.let {
        startedAt.atZone(SEOUL).toLocalDate().plusDays(it - 1L).atTime(23, 59, 59).atZone(SEOUL).toInstant()
    }

    private companion object {
        val SEOUL: ZoneId = ZoneId.of("Asia/Seoul")
    }
}
