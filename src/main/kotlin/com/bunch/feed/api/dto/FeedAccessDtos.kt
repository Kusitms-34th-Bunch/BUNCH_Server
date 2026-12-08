package com.bunch.feed.api.dto

import com.bunch.bunch.domain.BunchMembership
import com.bunch.bundle.domain.Bundle

data class FeedViewer(
    val memberId: Long,
    val currentBunchId: Long?
)

data class FeedBundleInteraction(
    val bundle: Bundle,
    val actor: BunchMembership
)
