-- What the management of suspended members and bunches shows besides what is stored (admin specification 9.2).

-- How many bundles of the bunch were counted when it was suspended (9.2.8 logic 2). Null for a suspension made before.
ALTER TABLE bunch_suspensions ADD COLUMN counted_bundles INTEGER;

-- Whether a target that was closed by itself was deleted by its writer, or by the bunch of a bundle. A bundle that went
-- with its bunch and a comment that went with its bundle are closed the same way but are not counted (9.3.3, 9.3.14
-- logic 6).
ALTER TABLE moderation_actions ADD COLUMN self_deleted BOOLEAN NOT NULL DEFAULT FALSE;

UPDATE moderation_actions a SET self_deleted = TRUE
WHERE a.action = 'AUTHOR_DELETED' AND (
    (a.target_kind = 'COMMENT' AND EXISTS (
        SELECT 1 FROM social_comments c WHERE c.id = a.target_id AND c.deleted_at IS NOT NULL))
    OR (a.target_kind = 'BUNDLE' AND EXISTS (
        SELECT 1 FROM social_content_reports r
        JOIN report_snapshots s ON s.content_report_id = r.id
        JOIN bunches b ON b.id = s.target_bunch_id
        WHERE r.target_kind = 'BUNDLE' AND r.target_id = a.target_id)));
