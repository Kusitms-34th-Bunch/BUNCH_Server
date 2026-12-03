-- Suspension and release push notifications (admin specification 9.3.20 UI 5, #295).

-- Member suspension/release pushes are not tied to any bunch; allow null bunch_id in push_jobs
-- while keeping notifications.bunch_id NOT NULL for the in-app inbox.
ALTER TABLE push_jobs
    ALTER COLUMN bunch_id DROP NOT NULL;

ALTER TABLE push_jobs
    DROP CONSTRAINT ck_push_jobs_type;

ALTER TABLE push_jobs
    ADD CONSTRAINT ck_push_jobs_type
        CHECK (type IN (
            'DRAFT_PARTICIPANT_ADDED',
            'DRAFT_ACTIVITY',
            'COMMENT_REMINDER',
            'DRAFT_PARTICIPANT_REMOVED',
            'DRAFT_READY_TO_PUBLISH',
            'DRAFT_PARTICIPANTS_INSUFFICIENT',
            'BUNDLE_PUBLISHED',
            'CANDIDATE_CREATED',
            'CHARACTER_GROWN',
            'MEMBER_JOINED',
            'CO_OWNER_GRANTED',
            'CO_OWNER_REVOKED',
            'OWNER_TRANSFERRED',
            'MEMBER_REMOVED',
            'BUNCH_DELETED',
            'BUNCH_VISIBILITY_CHANGED',
            'BUNCH_FOLLOWED',
            'FOLLOW_REQUESTED',
            'FOLLOW_REQUEST_APPROVED',
            'SOCIAL_COMMENT_CREATED',
            'BUNDLE_LIKED',
            'BUNCH_SUSPENDED',
            'BUNCH_SUSPENSION_RELEASED',
            'MEMBER_SUSPENDED',
            'MEMBER_SUSPENSION_RELEASED'
        ));

-- Track whether a suspension release/expiry push has been claimed/enqueued so expired
-- suspensions are notified once without blocking time-based release checks or racing with admin release.
ALTER TABLE bunch_suspensions
    ADD COLUMN release_notified_at TIMESTAMPTZ;

ALTER TABLE member_suspensions
    ADD COLUMN release_notified_at TIMESTAMPTZ;

-- Backfill already-released or already-expired suspensions so migration does not retroactively push old records.
UPDATE bunch_suspensions
SET release_notified_at = COALESCE(released_at, ends_at)
WHERE released_at IS NOT NULL
   OR (ends_at IS NOT NULL AND ends_at <= CURRENT_TIMESTAMP);

UPDATE member_suspensions
SET release_notified_at = COALESCE(released_at, ends_at)
WHERE released_at IS NOT NULL
   OR (ends_at IS NOT NULL AND ends_at <= CURRENT_TIMESTAMP);

CREATE INDEX ix_bunch_suspensions_expiry_push
    ON bunch_suspensions (ends_at, id)
    WHERE released_at IS NULL AND ends_at IS NOT NULL AND release_notified_at IS NULL;

CREATE INDEX ix_member_suspensions_expiry_push
    ON member_suspensions (ends_at, id)
    WHERE released_at IS NULL AND ends_at IS NOT NULL AND release_notified_at IS NULL;
