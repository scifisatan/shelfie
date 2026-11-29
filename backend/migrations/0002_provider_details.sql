-- Mirrors the app's schema 2 (M2): provider details on items, TV seasons and episodes.
ALTER TABLE item ADD COLUMN description TEXT;
ALTER TABLE item ADD COLUMN metadata TEXT;
ALTER TABLE item ADD COLUMN details_fetched_at INTEGER;

CREATE TABLE tv_season (
    id TEXT NOT NULL PRIMARY KEY,
    user_id TEXT NOT NULL,
    item_id TEXT NOT NULL,
    season_number INTEGER NOT NULL,
    name TEXT,
    episode_count INTEGER,
    air_date TEXT,
    created_at INTEGER NOT NULL,
    updated_at INTEGER NOT NULL,
    deleted INTEGER NOT NULL DEFAULT 0,
    server_version INTEGER NOT NULL DEFAULT 0
);
CREATE INDEX tv_season_user_version ON tv_season(user_id, server_version);

CREATE TABLE tv_episode (
    id TEXT NOT NULL PRIMARY KEY,
    user_id TEXT NOT NULL,
    item_id TEXT NOT NULL,
    season_number INTEGER NOT NULL,
    episode_number INTEGER NOT NULL,
    title TEXT,
    air_date TEXT,
    runtime INTEGER,
    watched INTEGER NOT NULL DEFAULT 0,
    watched_at INTEGER,
    created_at INTEGER NOT NULL,
    updated_at INTEGER NOT NULL,
    deleted INTEGER NOT NULL DEFAULT 0,
    server_version INTEGER NOT NULL DEFAULT 0
);
CREATE INDEX tv_episode_user_version ON tv_episode(user_id, server_version);
CREATE INDEX tv_episode_user_item ON tv_episode(user_id, item_id);
