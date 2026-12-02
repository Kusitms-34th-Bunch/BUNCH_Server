-- The performance of BUNCH SPOT (admin specification 9.4.4, 9.4.13).

-- How often the app showed a card and opened its link. It is apart from the advertisement so that counting does not
-- lock the row that kok-ing and hiding lock.
CREATE TABLE spot_counters (
    advertisement_id BIGINT PRIMARY KEY REFERENCES feed_advertisements(id) ON DELETE CASCADE,
    impressions BIGINT NOT NULL DEFAULT 0,
    clicks BIGINT NOT NULL DEFAULT 0
);

-- What BUNCH Admin shows, worked out every hour (9.4.13).
CREATE TABLE spot_metrics (
    advertisement_id BIGINT PRIMARY KEY REFERENCES feed_advertisements(id) ON DELETE CASCADE,
    impressions BIGINT NOT NULL,
    kok_bunches BIGINT NOT NULL,
    clicks BIGINT NOT NULL,
    hidden_bunches BIGINT NOT NULL,
    aggregated_at TIMESTAMPTZ NOT NULL
);

-- The bunch the member was looking at when hiding. Hiding stays personal (feed 6.1.6); the bunch is only counted.
-- What was hidden before has none.
ALTER TABLE feed_advertisement_hides ADD COLUMN bunch_id BIGINT REFERENCES bunches(id) ON DELETE SET NULL;

CREATE INDEX ix_advertisement_hides_advertisement ON feed_advertisement_hides (advertisement_id);

CREATE INDEX ix_pinned_place_source_advertisement ON pinned_places (source_advertisement_id)
    WHERE source_advertisement_id IS NOT NULL;
