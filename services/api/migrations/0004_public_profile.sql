-- Off until the rider turns it on.
ALTER TABLE users ADD COLUMN public_profile boolean NOT NULL DEFAULT false;
CREATE INDEX users_public ON users (id) WHERE public_profile;
