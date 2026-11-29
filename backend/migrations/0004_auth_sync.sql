-- M4: Google sign-in and sync.

-- One row per person. Google is the only sign-in method; `google_sub` is Google's stable user id.
CREATE TABLE app_user (
    id TEXT NOT NULL PRIMARY KEY,
    google_sub TEXT NOT NULL UNIQUE,
    email TEXT,
    name TEXT,
    picture_url TEXT,
    created_at INTEGER NOT NULL,
    updated_at INTEGER NOT NULL
);

-- Sessions. Only the SHA-256 of the token is stored; the token itself lives in the web app's
-- HttpOnly cookie or in the device's encrypted storage.
CREATE TABLE auth_session (
    token_hash TEXT NOT NULL PRIMARY KEY,
    user_id TEXT NOT NULL,
    created_at INTEGER NOT NULL,
    expires_at INTEGER NOT NULL,
    last_seen_at INTEGER NOT NULL
);
CREATE INDEX auth_session_user ON auth_session(user_id);

-- Per-user sync counter. Each pushed row gets the next server_version; pulls page through rows with
-- server_version greater than the client's cursor.
CREATE TABLE sync_state (
    user_id TEXT NOT NULL PRIMARY KEY,
    version INTEGER NOT NULL DEFAULT 0
);
