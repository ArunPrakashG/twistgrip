-- One row per ride with samples: the parts of its efficiency score. Worked out on upload, and again when the formula changes.
CREATE TABLE ride_scores (
    user_id     uuid NOT NULL,
    uuid        uuid NOT NULL,
    formula     integer NOT NULL,
    moving_s    bigint NOT NULL,
    hard_brakes integer NOT NULL,
    parts       jsonb NOT NULL,
    PRIMARY KEY (user_id, uuid),
    FOREIGN KEY (user_id, uuid) REFERENCES rides ON DELETE CASCADE
);
CREATE INDEX ride_scores_stale ON ride_scores (formula);
