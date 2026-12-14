-- Invite-only groups. Only rides done together as group rides reach a group: solo rides never do.
CREATE TABLE groups (
    id          uuid PRIMARY KEY,
    title       text NOT NULL,
    description text NOT NULL DEFAULT '',
    avatar      bytea,
    avatar_type text,
    created_by  uuid REFERENCES users (id) ON DELETE SET NULL,
    created_at  timestamptz NOT NULL DEFAULT now(),
    -- Set by hand when taking a group down (see the README). A removed group answers 404 to everyone.
    removed_at  timestamptz
);

CREATE TABLE group_members (
    group_id  uuid NOT NULL REFERENCES groups (id) ON DELETE CASCADE,
    user_id   uuid NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    role      text NOT NULL CHECK (role IN ('owner', 'admin', 'member')),
    joined_at timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (group_id, user_id)
);
CREATE INDEX group_members_user ON group_members (user_id);

-- An invite holds only the keyed hash of the address, like users.email_hash.
CREATE TABLE group_invites (
    id         uuid PRIMARY KEY,
    group_id   uuid NOT NULL REFERENCES groups (id) ON DELETE CASCADE,
    email_hash bytea NOT NULL,
    invited_by uuid REFERENCES users (id) ON DELETE CASCADE,
    created_at timestamptz NOT NULL DEFAULT now(),
    expires_at timestamptz NOT NULL,
    UNIQUE (group_id, email_hash)
);
CREATE INDEX group_invites_email ON group_invites (email_hash);
CREATE INDEX group_invites_sender ON group_invites (invited_by, created_at);

CREATE TABLE group_links (
    token_hash bytea PRIMARY KEY,
    group_id   uuid NOT NULL REFERENCES groups (id) ON DELETE CASCADE,
    created_by uuid REFERENCES users (id) ON DELETE SET NULL,
    expires_at timestamptz NOT NULL,
    revoked    boolean NOT NULL DEFAULT false
);
CREATE INDEX group_links_group ON group_links (group_id);

CREATE TABLE blocks (
    blocker uuid NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    blocked uuid NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    PRIMARY KEY (blocker, blocked)
);

-- Kept when a reported group or rider is deleted, so the report can still be read.
CREATE TABLE reports (
    id            uuid PRIMARY KEY,
    reporter      uuid REFERENCES users (id) ON DELETE SET NULL,
    subject_group uuid,
    subject_user  uuid,
    reason        text NOT NULL,
    created_at    timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX reports_reporter ON reports (reporter, created_at);

CREATE TABLE group_sessions (
    id         uuid PRIMARY KEY,
    group_id   uuid NOT NULL REFERENCES groups (id) ON DELETE CASCADE,
    started_by uuid REFERENCES users (id) ON DELETE SET NULL,
    lead_id    uuid REFERENCES users (id) ON DELETE SET NULL,
    sweep_id   uuid REFERENCES users (id) ON DELETE SET NULL,
    started_at timestamptz NOT NULL DEFAULT now(),
    ended_at   timestamptz
);
CREATE UNIQUE INDEX group_sessions_one_live ON group_sessions (group_id) WHERE ended_at IS NULL;

CREATE TABLE session_riders (
    session_id uuid NOT NULL REFERENCES group_sessions (id) ON DELETE CASCADE,
    user_id    uuid NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    joined_at  timestamptz NOT NULL DEFAULT now(),
    left_at    timestamptz,
    PRIMARY KEY (session_id, user_id)
);

-- A removed row stays so a later sync can't link the ride again.
CREATE TABLE group_rides (
    session_id uuid NOT NULL REFERENCES group_sessions (id) ON DELETE CASCADE,
    user_id    uuid NOT NULL,
    ride_uuid  uuid NOT NULL,
    group_id   uuid NOT NULL REFERENCES groups (id) ON DELETE CASCADE,
    added_at   timestamptz NOT NULL DEFAULT now(),
    removed_at timestamptz,
    PRIMARY KEY (session_id, user_id, ride_uuid),
    FOREIGN KEY (user_id, ride_uuid) REFERENCES rides (user_id, uuid) ON DELETE CASCADE
);
CREATE INDEX group_rides_group ON group_rides (group_id);
