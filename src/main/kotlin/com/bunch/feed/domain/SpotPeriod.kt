package com.bunch.feed.domain

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * The days a spot is shown, in Korean time (admin specification 9.4.9): from 00:00 of the first day through 23:59 of
 * the last day. The end is kept as the start of the day after the last one, and is not itself shown.
 */
object SpotPeriod {
    private val zone: ZoneId = ZoneId.of("Asia/Seoul")

    fun today(now: Instant): LocalDate = now.atZone(zone).toLocalDate()

    fun startsAt(firstDay: LocalDate): Instant = firstDay.atStartOfDay(zone).toInstant()

    fun endsAt(lastDay: LocalDate): Instant = lastDay.plusDays(1).atStartOfDay(zone).toInstant()

    fun firstDay(startsAt: Instant): LocalDate = startsAt.atZone(zone).toLocalDate()

    fun lastDay(endsAt: Instant): LocalDate = endsAt.minusNanos(1).atZone(zone).toLocalDate()
}
