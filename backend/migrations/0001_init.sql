-- Server-side mirror of the client's synced tables (see app/shared/src/commonMain/sqldelight).
-- Same columns as the client plus user_id; the client-only `dirty` flag is replaced by a
-- server-assigned `server_version` (monotonic per user) used as the pull cursor for sync.
-- Rows are keyed by (user_id, id), so one user's rows can never touch another's. `hlc` is the
-- hybrid logical clock of the row's last edit ("<millis:15>-<counter:5>-<node:8>"); the newest wins.

CREATE TABLE folder (
    id TEXT NOT NULL,
    user_id TEXT NOT NULL,
    name TEXT NOT NULL,
    position INTEGER NOT NULL DEFAULT 0,
    created_at INTEGER NOT NULL,
    updated_at INTEGER NOT NULL,
    deleted INTEGER NOT NULL DEFAULT 0,
    hlc TEXT NOT NULL,
    server_version INTEGER NOT NULL DEFAULT 0,
    PRIMARY KEY (user_id, id)
);
CREATE INDEX folder_user_version ON folder(user_id, server_version);

CREATE TABLE shelf_list (
    id TEXT NOT NULL,
    user_id TEXT NOT NULL,
    folder_id TEXT,
    name TEXT NOT NULL,
    category TEXT NOT NULL,
    sort TEXT NOT NULL DEFAULT 'manual',
    position INTEGER NOT NULL DEFAULT 0,
    created_at INTEGER NOT NULL,
    updated_at INTEGER NOT NULL,
    deleted INTEGER NOT NULL DEFAULT 0,
    hlc TEXT NOT NULL,
    server_version INTEGER NOT NULL DEFAULT 0,
    PRIMARY KEY (user_id, id)
);
CREATE INDEX shelf_list_user_version ON shelf_list(user_id, server_version);

CREATE TABLE item (
    id TEXT NOT NULL,
    user_id TEXT NOT NULL,
    list_id TEXT NOT NULL,
    category TEXT NOT NULL CHECK (category IN (
        'movies', 'tv', 'books', 'games', 'board_games', 'anime', 'manga',
        'podcasts', 'albums', 'wines', 'beers', 'links', 'places'
    )),
    title TEXT NOT NULL,
    subtitle TEXT,
    year INTEGER,
    image_url TEXT,
    link TEXT,
    external_id TEXT,
    source TEXT,
    -- planned | in_progress | completed | dropped (src/schema.ts ITEM_STATUSES)
    status TEXT NOT NULL DEFAULT 'planned' CHECK (status IN ('planned', 'in_progress', 'completed', 'dropped')),
    rating REAL,
    notes TEXT,
    pinned INTEGER NOT NULL DEFAULT 0,
    position INTEGER NOT NULL DEFAULT 0,
    -- When the item first went in progress and when it was (last) completed: its place on the timeline.
    started_at INTEGER,
    completed_at INTEGER,
    last_interaction_at INTEGER NOT NULL,
    created_at INTEGER NOT NULL,
    updated_at INTEGER NOT NULL,
    deleted INTEGER NOT NULL DEFAULT 0,
    hlc TEXT NOT NULL,
    server_version INTEGER NOT NULL DEFAULT 0,
    PRIMARY KEY (user_id, id)
);
CREATE INDEX item_user_version ON item(user_id, server_version);
CREATE INDEX item_user_list ON item(user_id, list_id);

CREATE TABLE tag (
    id TEXT NOT NULL,
    user_id TEXT NOT NULL,
    name TEXT NOT NULL,
    color INTEGER,
    created_at INTEGER NOT NULL,
    updated_at INTEGER NOT NULL,
    deleted INTEGER NOT NULL DEFAULT 0,
    hlc TEXT NOT NULL,
    server_version INTEGER NOT NULL DEFAULT 0,
    PRIMARY KEY (user_id, id)
);
CREATE INDEX tag_user_version ON tag(user_id, server_version);

CREATE TABLE item_tag (
    id TEXT NOT NULL,
    user_id TEXT NOT NULL,
    item_id TEXT NOT NULL,
    tag_id TEXT NOT NULL,
    created_at INTEGER NOT NULL,
    updated_at INTEGER NOT NULL,
    deleted INTEGER NOT NULL DEFAULT 0,
    hlc TEXT NOT NULL,
    server_version INTEGER NOT NULL DEFAULT 0,
    PRIMARY KEY (user_id, id)
);
-- No unique (item_id, tag_id) index: the client derives an item_tag's id from the pair, so the same
-- tagging made on two devices is the same row.
CREATE INDEX item_tag_user_version ON item_tag(user_id, server_version);
