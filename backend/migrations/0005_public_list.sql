-- M6: public lists. A published list gets an unguessable slug; the page at /l/<slug> is rendered from the
-- owner's synced rows. Unpublishing sets `revoked`; publishing again later issues a new slug, so old
-- links stay dead.
CREATE TABLE public_list (
    id TEXT NOT NULL PRIMARY KEY,
    user_id TEXT NOT NULL,
    list_id TEXT NOT NULL,
    slug TEXT NOT NULL UNIQUE,
    -- JSON: {"showNotes":false,"showRatings":true,"showStatuses":true}
    options TEXT NOT NULL,
    created_at INTEGER NOT NULL,
    updated_at INTEGER NOT NULL,
    revoked INTEGER NOT NULL DEFAULT 0
);
CREATE UNIQUE INDEX public_list_user_list ON public_list(user_id, list_id);
