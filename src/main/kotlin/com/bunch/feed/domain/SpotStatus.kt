package com.bunch.feed.domain

import java.time.Instant

/** The state of a BUNCH SPOT (admin specification 9.4.2). It follows from the period, except when it was saved only. */
enum class SpotStatus {
    DRAFT,
    SCHEDULED,
    LIVE,
    ENDED;

    companion object {
        /**
         * The state of a registered spot at [now]. A spot without a period is one made before periods: it is shown
         * as long as it is active.
         */
        fun registered(
            active: Boolean,
            startsAt: Instant?,
            endsAt: Instant?,
            now: Instant
        ): SpotStatus = when {
            !active || (endsAt != null && !endsAt.isAfter(now)) -> ENDED
            startsAt != null && startsAt.isAfter(now) -> SCHEDULED
            else -> LIVE
        }
    }
}
