package com.bunch.social.domain

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table
import java.time.Instant
import java.util.UUID

@Entity
@Table(name = "social_comments")
class SocialComment(
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    val id: Long = 0,

    @Column(nullable = false)
    val bundleId: Long,

    @Column(nullable = false)
    val authorMemberId: Long,

    val actingBunchId: Long?,

    @Column(nullable = false, length = 120)
    val badgeName: String,

    @Column(nullable = false, length = 16)
    val badgeCharacterType: String,

    val parentId: Long? = null,

    @Column(nullable = false, columnDefinition = "text")
    var content: String,

    @Column(nullable = false)
    val requestKey: UUID,

    @Column(nullable = false, length = 64)
    val fingerprint: String,

    @Column(nullable = false)
    val createdAt: Instant,

    var deletedAt: Instant? = null,

    // Set while an administrator hides it (admin specification 9.3.9); its text is kept.
    var hiddenAt: Instant? = null
) {
    companion object {
        /** What is shown instead of the text of a hidden comment or reply (admin specification 9.3.9 logic 2). */
        fun hiddenNotice(parentId: Long?): String =
            if (parentId == null) "운영 정책에 따라 숨겨진 댓글이에요." else "운영 정책에 따라 숨겨진 답글이에요."
    }
}
