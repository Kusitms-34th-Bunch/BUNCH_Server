package com.bunch.admin.service

import com.bunch.admin.dto.AdminBunchTarget
import com.bunch.admin.dto.AdminBundleLine
import com.bunch.admin.dto.AdminBundleTarget
import com.bunch.admin.dto.AdminComment
import com.bunch.admin.dto.AdminCommentTarget
import com.bunch.global.image.ImageUrls
import com.bunch.report.domain.ReportTargetRepository
import com.bunch.report.domain.ReportTargetType
import com.bunch.report.dto.CommentRow
import com.bunch.report.dto.ReportSummary
import com.bunch.report.dto.ReportTargetKey
import com.bunch.report.dto.StoredSnapshot
import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import org.springframework.stereotype.Component
import java.time.Instant
import java.time.OffsetDateTime

/**
 * The target of a report as the detail shows it: what there is now, and what was stored with the latest report when it
 * is gone. A target that is gone has no images, as they are not kept.
 */
@Component
class AdminReportTargetReader(
    private val targets: ReportTargetRepository,
    private val imageUrls: ImageUrls,
    private val mapper: ObjectMapper
) {
    fun bundle(
        key: ReportTargetKey,
        summary: ReportSummary
    ): AdminBundleTarget {
        val now = targets.findBundle(key.targetId)
        if (now != null) {
            return AdminBundleTarget(
                title = now.title,
                bunchName = now.bunchName,
                bunchImageUrl = imageUrls.profile(now.bunchImageKey),
                publishedAt = now.publishedAt,
                participantNicknames = targets.findParticipantNicknames(key.targetId),
                photoCount = now.photoCount,
                thumbnailUrls = targets.findPhotoKeys(key.targetId, THUMBNAILS).map(imageUrls::thumbnail)
            )
        }
        val stored = stored(summary)
        val content = content(stored)

        return AdminBundleTarget(
            title = content.text("title"),
            bunchName = stored?.targetBunchName,
            bunchImageUrl = null,
            publishedAt = content.time("publishedAt"),
            participantNicknames = stored.nicknames("PARTICIPANT"),
            photoCount = content.number("photoCount"),
            thumbnailUrls = emptyList()
        )
    }

    fun bunch(
        key: ReportTargetKey,
        summary: ReportSummary
    ): AdminBunchTarget {
        val now = targets.findBunch(key.targetId)
        if (now != null) {
            return AdminBunchTarget(
                name = now.name,
                imageUrl = imageUrls.profile(now.imageKey),
                visibility = now.visibility,
                introduction = now.introduction,
                createdAt = now.createdAt,
                memberCount = now.memberCount,
                bundleCount = now.bundleCount,
                followerCount = now.followerCount,
                blockedByCount = now.blockedByCount,
                mainAdminNickname = now.mainAdminNickname
            )
        }
        val stored = stored(summary)
        val content = content(stored)

        return AdminBunchTarget(
            name = stored?.targetBunchName,
            imageUrl = null,
            visibility = content.text("visibility"),
            introduction = content.text("introduction"),
            createdAt = content.time("createdAt"),
            memberCount = content.number("memberCount"),
            bundleCount = content.number("bundleCount"),
            followerCount = content.number("followerCount"),
            blockedByCount = content.number("blockedByCount"),
            mainAdminNickname = stored.nicknames("MAIN_ADMIN").firstOrNull()
        )
    }

    /** The original comment and, for a reply, the reply under it. The other replies are only counted (9.3.8). */
    fun comment(
        key: ReportTargetKey,
        summary: ReportSummary
    ): AdminCommentTarget {
        val now = targets.findComment(key.targetId) ?: return storedComment(summary)
        val parent = now.parentId?.let(targets::findComment)
        val line = targets.findBundleLine(now.bundleId)
        // A comment its writer deleted is shown as it was when reported, from the latest snapshot (9.3.3).
        val stored = stored(summary)
        val content = content(stored)
        val parentNode = content.path("parent")
        val comments = listOfNotNull(
            parent?.let {
                val kept = StoredComment(
                    parentNode.text("text"),
                    stored.nicknames("PARENT_AUTHOR").firstOrNull(),
                    parentNode.text("bunchName")
                )
                view(it, ReportTargetType.COMMENT, kept, reported = false)
            },
            view(
                now,
                summary.type,
                StoredComment(content.text("text"), stored.nicknames("AUTHOR").firstOrNull(), stored?.targetBunchName),
                reported = true
            )
        )

        return AdminCommentTarget(
            bundle = AdminBundleLine(line?.title, line?.bunchName, line?.publishedAt),
            comments = comments,
            otherReplyCount = targets.countOtherReplies(now.parentId ?: now.id, now.id)
        )
    }

    private fun view(
        row: CommentRow,
        type: ReportTargetType,
        kept: StoredComment,
        reported: Boolean
    ) = AdminComment(
        type = type,
        authorNickname = if (row.deleted) kept.authorNickname else row.authorNickname,
        authorImageUrl = imageUrls.profile(row.authorImageKey),
        bunchName = if (row.deleted) kept.bunchName else row.bunchName,
        createdAt = row.createdAt,
        content = if (row.deleted) kept.text else row.content,
        reported = reported,
        deleted = row.deleted
    )

    // The comment is gone with its bundle: everything comes from the stored snapshot.
    private fun storedComment(summary: ReportSummary): AdminCommentTarget {
        val stored = stored(summary)
        val content = content(stored)
        val bundle = content.path("bundle")
        val parent = content.path("parent")
        val original = if (parent.isObject) {
            storedView(
                parent,
                ReportTargetType.COMMENT,
                stored.nicknames("PARENT_AUTHOR").firstOrNull(),
                parent.text("bunchName"),
                reported = false
            )
        } else {
            null
        }
        val reported = storedView(
            content,
            summary.type,
            stored.nicknames("AUTHOR").firstOrNull(),
            stored?.targetBunchName,
            reported = true
        )

        return AdminCommentTarget(
            bundle = AdminBundleLine(bundle.text("title"), bundle.text("bunchName"), bundle.time("publishedAt")),
            comments = listOfNotNull(original, reported),
            otherReplyCount = content.number("otherReplyCount")
        )
    }

    private fun storedView(
        node: JsonNode,
        type: ReportTargetType,
        authorNickname: String?,
        bunchName: String?,
        reported: Boolean
    ) = AdminComment(
        type = type,
        authorNickname = authorNickname,
        authorImageUrl = null,
        bunchName = bunchName,
        createdAt = node.time("createdAt"),
        content = node.text("text"),
        reported = reported,
        deleted = true
    )

    private fun stored(summary: ReportSummary): StoredSnapshot? = targets.findSnapshot(summary.reportNo)

    private fun content(stored: StoredSnapshot?): JsonNode = mapper.readTree(stored?.content ?: "{}")

    private fun StoredSnapshot?.nicknames(role: String): List<String?> =
        this?.nicknames.orEmpty().filter { it.first == role }.map { it.second }

    private fun JsonNode.text(field: String): String? = path(field).takeIf { it.isTextual }?.asText()

    private fun JsonNode.number(field: String): Int? = path(field).takeIf { it.isNumber }?.asInt()

    private fun JsonNode.time(field: String): Instant? = text(field)?.let { OffsetDateTime.parse(it).toInstant() }

    /** What the snapshot keeps of a comment. */
    private data class StoredComment(
        val text: String?,
        val authorNickname: String?,
        val bunchName: String?
    )

    private companion object {
        const val THUMBNAILS = 4
    }
}
