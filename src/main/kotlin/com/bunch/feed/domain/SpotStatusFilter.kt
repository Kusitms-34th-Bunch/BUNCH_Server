package com.bunch.feed.domain

/** The tabs of the list of spots (admin specification 9.4.2). */
enum class SpotStatusFilter(val status: SpotStatus?) {
    ALL(null),
    LIVE(SpotStatus.LIVE),
    SCHEDULED(SpotStatus.SCHEDULED),
    DRAFT(SpotStatus.DRAFT),
    ENDED(SpotStatus.ENDED)
}
