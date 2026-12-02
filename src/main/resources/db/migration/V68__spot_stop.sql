-- When a spot was stopped before its end (admin specification 9.4.14). A stopped spot is not shown again, and the
-- days it was shown are counted up to this time (9.4.13).
ALTER TABLE feed_advertisements ADD COLUMN stopped_at TIMESTAMPTZ;
