package com.bunch.report

import com.bunch.report.domain.SuspensionPeriod
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class SuspensionPeriodTest {
    private val seoul = ZoneId.of("Asia/Seoul")

    @Test
    fun `the day it starts is the first day and it ends at 23 59 of the last day in Korea`() {
        val startedAt = ZonedDateTime.of(2026, 11, 1, 10, 30, 0, 0, seoul).toInstant()

        assertThat(SuspensionPeriod.DAYS_30.endsAt(startedAt))
            .isEqualTo(ZonedDateTime.of(2026, 11, 30, 23, 59, 59, 0, seoul).toInstant())
        assertThat(SuspensionPeriod.DAYS_7.endsAt(startedAt))
            .isEqualTo(ZonedDateTime.of(2026, 11, 7, 23, 59, 59, 0, seoul).toInstant())
    }

    @Test
    fun `the day is told in Korea and a suspension for good has no end`() {
        // 16:00 UTC on 10.31 is already 11.01 in Korea.
        val startedAt = ZonedDateTime.of(2026, 10, 31, 16, 0, 0, 0, ZoneId.of("UTC")).toInstant()

        assertThat(SuspensionPeriod.DAYS_7.endsAt(startedAt))
            .isEqualTo(ZonedDateTime.of(2026, 11, 7, 23, 59, 59, 0, seoul).toInstant())
        assertThat(SuspensionPeriod.PERMANENT.endsAt(startedAt)).isNull()
    }
}
