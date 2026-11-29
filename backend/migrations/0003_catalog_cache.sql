-- Server-side metadata cache (M2). Not user data: safe to clear at any time.
-- One row per normalized search (category + provider + page + lowercased query).
CREATE TABLE search_cache (
    key TEXT NOT NULL PRIMARY KEY,
    category TEXT NOT NULL,
    query TEXT NOT NULL,
    source TEXT NOT NULL,
    page INTEGER NOT NULL,
    results_json TEXT NOT NULL,
    fetched_at INTEGER NOT NULL
);
CREATE INDEX search_cache_fetched ON search_cache(fetched_at);

-- Normalized provider items. detail_level: 'search' (from a search hit) or 'full' (from a details call).
CREATE TABLE catalog_item (
    source TEXT NOT NULL,
    external_id TEXT NOT NULL,
    category TEXT NOT NULL,
    normalized_json TEXT NOT NULL,
    detail_level TEXT NOT NULL DEFAULT 'search',
    fetched_at INTEGER NOT NULL,
    PRIMARY KEY (source, external_id)
);
CREATE INDEX catalog_item_fetched ON catalog_item(fetched_at);
