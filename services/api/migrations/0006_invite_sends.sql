-- The daily invite limit counts this ledger, not group_invites: those rows go when a group is deleted
-- or an invite is answered, which reset the limit. Rows older than a day are pruned as the sender invites.
CREATE TABLE invite_sends (
    user_id uuid NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    sent_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX invite_sends_user ON invite_sends (user_id, sent_at);
