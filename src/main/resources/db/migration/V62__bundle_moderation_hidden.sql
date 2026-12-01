-- A reported bundle an administrator hides (admin specification 9.3.5) is seen by the members of its bunch only, and
-- can be shown again.
ALTER TABLE bundles ADD COLUMN hidden_at TIMESTAMPTZ;
