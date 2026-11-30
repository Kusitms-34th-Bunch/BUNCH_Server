package com.bunch.report.service

import com.bunch.report.domain.ReportSnapshotRepository
import org.slf4j.LoggerFactory
import org.springframework.boot.context.event.ApplicationReadyEvent
import org.springframework.context.event.EventListener
import org.springframework.stereotype.Component

/**
 * Fills in the snapshots of the reports accepted before they were made, from what is still there. They are marked as
 * filled in, as the values are not those of the time of the report. It only looks at reports with no snapshot, so at
 * every start after the first it finds none.
 */
@Component
class ReportSnapshotBackfill(
    private val snapshots: ReportSnapshotRepository,
    private val recorder: ReportSnapshotRecorder
) {
    private val logger = LoggerFactory.getLogger(javaClass)

    @EventListener(ApplicationReadyEvent::class)
    fun runAtStart() {
        try {
            run()
        } catch (ex: Exception) {
            // The start goes on; the next one tries again. The message may carry what was reported.
            logger.warn("Report snapshot backfill failed: {}", ex.javaClass.simpleName)
        }
    }

    /** Returns how many reports had no snapshot. */
    fun run(): Int {
        val content = snapshots.findContentReportsWithoutSnapshot()
        content.forEach { recorder.recordContentReport(it, backfilled = true) }
        val profile = snapshots.findProfileReportsWithoutSnapshot()
        profile.forEach { recorder.recordProfileReport(it, backfilled = true) }

        val count = content.size + profile.size
        if (count > 0) logger.info("Report snapshots filled in: {}", count)
        return count
    }
}
