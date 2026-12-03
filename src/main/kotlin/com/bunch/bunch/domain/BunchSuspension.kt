package com.bunch.bunch.domain

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.Id
import jakarta.persistence.Table
import org.hibernate.annotations.Immutable
import java.time.Instant

/**
 * A suspension of a bunch as the app reads it (admin specification 9.3.12). BUNCH Admin writes the records; the app
 * only asks whether a bunch is under one. It is over at [endsAt], or when it is released, and never when [endsAt] is
 * null.
 */
@Entity
@Immutable
@Table(name = "bunch_suspensions")
class BunchSuspension(
    @Id
    val id: Long = 0,

    @Column(nullable = false)
    val bunchId: Long,

    @Column(nullable = false)
    val startedAt: Instant,

    val endsAt: Instant?,

    val releasedAt: Instant?
)
