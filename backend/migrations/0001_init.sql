-- Server-side mirror of the client's synced tables (see app/shared/src/commonMain/sqldelight).
-- Same columns as the client plus user_id; the client-only `dirty` flag is replaced by a
-- server-assigned `server_version` (monotonic per user) used as the pull cursor for sync.

CREATE TABLE folder (
    id TEXT NOT NULL PRIMARY KEY,
    user_id TEXT NOT NULL,
    name TEXT NOT NULL,
    position INTEGER NOT NULL DEFAULT 0,
    created_at INTEGER NOT NULL,
    updated_at INTEGER NOT NULL,
    deleted INTEGER NOT NULL DEFAULT 0,
    server_version INTEGER NOT NULL DEFAULT 0
);
CREATE INDEX folder_user_version ON folder(user_id, server_version);

CREATE TABLE shelf_list (
    id TEXT NOT NULL PRIMARY KEY,
    user_id TEXT NOT NULL,
    folder_id TEXT,
    name TEXT NOT NULL,
    category TEXT NOT NULL,
    sort TEXT NOT NULL DEFAULT 'manual',
    position INTEGER NOT NULL DEFAULT 0,
    created_at INTEGER NOT NULL,
    updated_at INTEGER NOT NULL,
    deleted INTEGER NOT NULL DEFAULT 0,
    server_version INTEGER NOT NULL DEFAULT 0
);
CREATE INDEX shelf_list_user_version ON shelf_list(user_id, server_version);

CREATE TABLE item (
    id TEXT NOT NULL PRIMARY KEY,
    user_id TEXT NOT NULL,
    list_id TEXT NOT NULL,
    category TEXT NOT NULL,
    title TEXT NOT NULL,
    subtitle TEXT,
    year INTEGER,
    image_url TEXT,
    link TEXT,
    external_id TEXT,
    source TEXT,
    status TEXT NOT NULL DEFAULT 'planned',
    rating REAL,
    notes TEXT,
    pinned INTEGER NOT NULL DEFAULT 0,
    position INTEGER NOT NULL DEFAULT 0,
    completed_at INTEGER,
    last_interaction_at INTEGER NOT NULL,
    created_at INTEGER NOT NULL,
    updated_at INTEGER NOT NULL,
    deleted INTEGER NOT NULL DEFAULT 0,
    server_version INTEGER NOT NULL DEFAULT 0
);
CREATE INDEX item_user_version ON item(user_id, server_version);
CREATE INDEX item_user_list ON item(user_id, list_id);

CREATE TABLE tag (
    id TEXT NOT NULL PRIMARY KEY,
    user_id TEXT NOT NULL,
    name TEXT NOT NULL,
    color INTEGER,
    created_at INTEGER NOT NULL,
    updated_at INTEGER NOT NULL,
    deleted INTEGER NOT NULL DEFAULT 0,
    server_version INTEGER NOT NULL DEFAULT 0
);
CREATE INDEX tag_user_version ON tag(user_id, server_version);

CREATE TABLE item_tag (
    id TEXT NOT NULL PRIMARY KEY,
    user_id TEXT NOT NULL,
    item_id TEXT NOT NULL,
    tag_id TEXT NOT NULL,
    created_at INTEGER NOT NULL,
    updated_at INTEGER NOT NULL,
    deleted INTEGER NOT NULL DEFAULT 0,
    server_version INTEGER NOT NULL DEFAULT 0
);
CREATE UNIQUE INDEX item_tag_user_pair ON item_tag(user_id, item_id, tag_id);
CREATE INDEX item_tag_user_version ON item_tag(user_id, server_version);

CREATE TABLE log_entry (
    id TEXT NOT NULL PRIMARY KEY,
    user_id TEXT NOT NULL,
    item_id TEXT NOT NULL,
    list_id TEXT NOT NULL,
    kind TEXT NOT NULL,
    status TEXT,
    rating REAL,
    occurred_at INTEGER NOT NULL,
    created_at INTEGER NOT NULL,
    updated_at INTEGER NOT NULL,
    deleted INTEGER NOT NULL DEFAULT 0,
    server_version INTEGER NOT NULL DEFAULT 0
);
CREATE INDEX log_entry_user_version ON log_entry(user_id, server_version);
CREATE INDEX log_entry_user_occurred ON log_entry(user_id, occurred_at);
