package com.bunch.admin.dto

import com.bunch.feed.domain.SpotSaveMode
import com.bunch.feed.domain.SpotStatus
import com.bunch.place.domain.PlaceDetails
import java.time.Instant
import java.time.LocalDate

/** The place picked from the place search of the screen (admin specification 9.4.8). */
data class AdminSpotPlaceRequest(
    val provider: String,
    val externalId: String,
    val name: String,
    val address: String? = null
)

/** The whole form of a spot (admin specification 9.4.6~9.4.9). The photo is sent beside it. */
data class AdminSpotRequest(
    val mode: SpotSaveMode,
    val name: String? = null,
    val introduction: String? = null,
    val tags: List<String> = emptyList(),
    val locationGuide: String? = null,
    val externalLink: String? = null,
    val place: AdminSpotPlaceRequest? = null,
    val startDate: LocalDate? = null,
    val endDate: LocalDate? = null,
    /** The photo that was saved is taken away and no other is sent. */
    val removePhoto: Boolean = false
)

data class AdminSpotResponse(
    val id: Long,
    val status: SpotStatus,
    val name: String?,
    val introduction: String?,
    val tags: List<String>,
    val locationGuide: String?,
    val externalLink: String?,
    val place: PlaceDetails?,
    val startDate: LocalDate?,
    val endDate: LocalDate?,
    val photoUrl: String?,
    val createdAt: Instant,
    val updatedAt: Instant
)
