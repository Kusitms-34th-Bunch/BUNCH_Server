package com.bunch.feed.dto

import com.bunch.place.domain.PlaceDetails
import java.time.Instant
import java.time.LocalDate

/** What is written in a spot. A saved one may miss any of it; a registered one misses only what is optional. */
data class SpotContent(
    val name: String?,
    val introduction: String?,
    val tags: List<String>,
    val locationGuide: String?,
    val externalLink: String?,
    val place: PlaceDetails?,
    val startDate: LocalDate?,
    val endDate: LocalDate?
)

/** The photo of a spot: a file that was uploaded, or the address an older advertisement was made with. */
data class SpotPhoto(
    val assetId: Long?,
    val objectKey: String?,
    val url: String?
)

data class SpotDraftRow(
    val id: Long,
    val content: SpotContent,
    val photo: SpotPhoto?,
    val createdAt: Instant,
    val updatedAt: Instant
)

data class RegisteredSpotRow(
    val id: Long,
    val content: SpotContent,
    val photo: SpotPhoto,
    val active: Boolean,
    val startsAt: Instant?,
    val endsAt: Instant?,
    val createdAt: Instant,
    val updatedAt: Instant
)
