-- Preview card (Open Graph image) for public lists. The app renders it (list title, "by <name>", covers)
-- and uploads it; the Worker only stores and serves it, so no image rendering runs on the Worker.
-- One small JPEG/PNG per published list (max 500 KB, typically ~100 KB).
CREATE TABLE public_list_og (
    user_id TEXT NOT NULL,
    list_id TEXT NOT NULL,
    content_type TEXT NOT NULL,
    bytes BLOB NOT NULL,
    updated_at INTEGER NOT NULL,
    PRIMARY KEY (user_id, list_id)
);
