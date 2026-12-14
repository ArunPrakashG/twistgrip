-- The account is our own UUID. Google and Apple are only ways into it.
CREATE TABLE users (
    id            uuid PRIMARY KEY,
    email_enc     bytea,
    email_hash    bytea,
    name          text NOT NULL DEFAULT '',
    display_name  text NOT NULL,
    avatar        text,
    dek_wrapped   bytea NOT NULL,
    change_seq    bigint NOT NULL DEFAULT 0,
    storage_bytes bigint NOT NULL DEFAULT 0,
    created_at    timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX users_email_hash ON users (email_hash);

CREATE TABLE identities (
    provider text NOT NULL,
    subject  text NOT NULL,
    user_id  uuid NOT NULL REFERENCES users ON DELETE CASCADE,
    PRIMARY KEY (provider, subject)
);
CREATE INDEX identities_user ON identities (user_id);

CREATE TABLE sessions (
    token_hash bytea PRIMARY KEY,
    user_id    uuid NOT NULL REFERENCES users ON DELETE CASCADE,
    replaced   boolean NOT NULL DEFAULT false,
    expires_at timestamptz NOT NULL
);
CREATE INDEX sessions_user ON sessions (user_id);
CREATE INDEX sessions_expiry ON sessions (expires_at);

-- Sign-in nonces are stateless until used; this only stops one being used twice.
CREATE TABLE used_nonces (
    nonce_hash bytea PRIMARY KEY,
    expires_at timestamptz NOT NULL
);

CREATE TABLE rides (
    user_id       uuid NOT NULL REFERENCES users ON DELETE CASCADE,
    uuid          uuid NOT NULL,
    rev           bigint NOT NULL,
    seq           bigint NOT NULL,
    deleted       boolean NOT NULL DEFAULT false,
    origin        text NOT NULL DEFAULT '',
    start_ms      bigint NOT NULL DEFAULT 0,
    end_ms        bigint NOT NULL DEFAULT 0,
    duration_s    bigint NOT NULL DEFAULT 0,
    distance_km   double precision NOT NULL DEFAULT 0,
    meta          jsonb NOT NULL DEFAULT '{}',
    samples_rev   bigint,
    samples_enc   bytea,
    samples_bytes bigint NOT NULL DEFAULT 0,
    PRIMARY KEY (user_id, uuid)
);
CREATE INDEX rides_changes ON rides (user_id, seq);
-- Already compressed and encrypted, so Postgres shouldn't try to compress it again.
ALTER TABLE rides ALTER COLUMN samples_enc SET STORAGE EXTERNAL;

-- Fill-ups, alerts and parking spots: small records the server only stores and returns.
CREATE TABLE items (
    user_id  uuid NOT NULL REFERENCES users ON DELETE CASCADE,
    kind     text NOT NULL,
    uuid     uuid NOT NULL,
    rev      bigint NOT NULL,
    seq      bigint NOT NULL,
    deleted  boolean NOT NULL DEFAULT false,
    body_enc bytea,
    PRIMARY KEY (user_id, kind, uuid)
);
CREATE INDEX items_changes ON items (user_id, seq);
