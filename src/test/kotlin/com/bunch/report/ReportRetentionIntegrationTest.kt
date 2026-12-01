package com.bunch.report

import com.bunch.bunch.BunchIntegrationSupport
import com.bunch.bunch.domain.BunchReportReason
import com.bunch.bunch.domain.Visibility
import com.bunch.bunch.dto.BunchReportRequest
import com.bunch.bunch.service.BunchSocialService
import com.bunch.bundle.domain.Bundle
import com.bunch.bundle.domain.BundleRepository
import com.bunch.bundle.domain.BundleStatus
import com.bunch.report.service.ReportRetentionPurger
import com.bunch.social.dto.CreateSocialCommentRequest
import com.bunch.social.dto.SocialContentReportRequest
import com.bunch.social.service.SocialCommentService
import com.bunch.social.service.SocialContentReportService
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.test.context.ActiveProfiles
import java.sql.Timestamp
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.UUID

@SpringBootTest
@ActiveProfiles("test")
class ReportRetentionIntegrationTest : BunchIntegrationSupport() {
    @Autowired
    private lateinit var contentReports: SocialContentReportService

    @Autowired
    private lateinit var profileReports: BunchSocialService

    @Autowired
    private lateinit var comments: SocialCommentService

    @Autowired
    private lateinit var bundles: BundleRepository

    @Autowired
    private lateinit var purger: ReportRetentionPurger

    @BeforeEach
    fun removeHistoryOfOtherTests() {
        jdbc.update("DELETE FROM moderation_actions")
    }

    @Test
    fun `reports handled more than a year ago go with their snapshots and history`() {
        val scene = scene()
        val old = contentReports.bundle(scene.reporter, scene.bundle, reason()).reportId
        val comment = write(scene.owner, scene.bundle)
        val recent = contentReports.comment(scene.reporter, scene.bundle, comment, reason()).reportId
        val oldBunch = profileReports.report(
            scene.reporter,
            scene.reporterBunch,
            BunchReportRequest(scene.targetBunch, BunchReportReason.SPAM)
        ).reportId
        handle("social_content_reports", old, "ACTIONED", daysAgo = 367)
        handle("social_content_reports", recent, "DISMISSED", daysAgo = 300)
        handle("bunch_profile_reports", oldBunch, "DISMISSED", daysAgo = 367)
        act("BUNDLE", scene.bundle, daysAgo = 367)
        act("COMMENT", comment, daysAgo = 300)
        act("BUNCH", scene.targetBunch, daysAgo = 367)

        purger.purge()
        purger.purge()

        assertThat(ids("social_content_reports")).containsExactly(recent)
        assertThat(ids("bunch_profile_reports")).isEmpty()
        assertThat(count("report_snapshots")).isEqualTo(1)
        assertThat(actionKinds()).containsExactly("COMMENT")
    }

    @Test
    fun `a report that is not handled is kept and so is the history of its target`() {
        val scene = scene()
        val received = contentReports.bundle(scene.reporter, scene.bundle, reason()).reportId
        val reviewing = contentReports.bundle(scene.reporter, scene.bundle, reason()).reportId
        jdbc.update("UPDATE social_content_reports SET created_at = ?", at(900))
        jdbc.update("UPDATE social_content_reports SET status = 'REVIEWING' WHERE id = ?", reviewing)
        act("BUNDLE", scene.bundle, daysAgo = 900)

        purger.purge()

        assertThat(ids("social_content_reports")).containsExactlyInAnyOrder(received, reviewing)
        assertThat(actionKinds()).containsExactly("BUNDLE")
    }

    @Test
    fun `reports of a hidden bundle or comment are kept while it can be shown again`() {
        val scene = scene()
        val ofBundle = contentReports.bundle(scene.reporter, scene.bundle, reason()).reportId
        val comment = write(scene.owner, scene.bundle)
        val ofComment = contentReports.comment(scene.reporter, scene.bundle, comment, reason()).reportId
        handle("social_content_reports", ofBundle, "ACTIONED", daysAgo = 400)
        handle("social_content_reports", ofComment, "ACTIONED", daysAgo = 400)
        jdbc.update("UPDATE bundles SET hidden_at = now() WHERE id = ?", scene.bundle)
        jdbc.update("UPDATE social_comments SET hidden_at = now() WHERE id = ?", comment)

        purger.purge()

        assertThat(ids("social_content_reports")).containsExactlyInAnyOrder(ofBundle, ofComment)

        jdbc.update("UPDATE bundles SET hidden_at = NULL WHERE id = ?", scene.bundle)
        // A hidden comment its writer deleted cannot be shown again.
        comments.delete(scene.owner, scene.bundle, comment)
        purger.purge()

        assertThat(ids("social_content_reports")).isEmpty()
    }

    private fun scene(): Scene {
        val owner = member()
        val target = publicBunch(owner)
        val now = Instant.now()
        val bundle = bundles.saveAndFlush(
            Bundle(
                bunchId = target,
                createdBy = owner,
                status = BundleStatus.PUBLISHED,
                title = "신고 대상",
                visibility = Visibility.PUBLIC,
                createdAt = now,
                publishedAt = now
            )
        )
        val reporter = member()

        return Scene(owner, target, bundle.id, reporter, publicBunch(reporter))
    }

    private fun publicBunch(member: Long): Long = create(member).id.also {
        jdbc.update("UPDATE bunches SET visibility = 'PUBLIC' WHERE id = ?", it)
    }

    private fun write(
        author: Long,
        bundle: Long
    ): Long = comments.create(author, bundle, UUID.randomUUID(), CreateSocialCommentRequest("신고할 댓글", null)).id

    private fun reason() = SocialContentReportRequest(BunchReportReason.SPAM, null)

    private fun handle(
        table: String,
        reportId: Long,
        status: String,
        daysAgo: Long
    ) {
        jdbc.update("UPDATE $table SET status = ?, reviewed_at = ? WHERE id = ?", status, at(daysAgo), reportId)
    }

    private fun act(
        kind: String,
        targetId: Long,
        daysAgo: Long
    ) {
        jdbc.update(
            "INSERT INTO moderation_actions (action, target_kind, target_id, created_at) VALUES (?, ?, ?, ?)",
            "DISMISS",
            kind,
            targetId,
            at(daysAgo)
        )
    }

    private fun at(daysAgo: Long): Timestamp = Timestamp.from(Instant.now().minus(daysAgo, ChronoUnit.DAYS))

    private fun ids(table: String): List<Long> = jdbc.queryForList("SELECT id FROM $table", Long::class.javaObjectType)

    private fun actionKinds(): List<String> =
        jdbc.queryForList("SELECT target_kind FROM moderation_actions", String::class.java)

    private data class Scene(
        val owner: Long,
        val targetBunch: Long,
        val bundle: Long,
        val reporter: Long,
        val reporterBunch: Long
    )
}
