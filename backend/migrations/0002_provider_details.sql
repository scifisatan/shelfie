-- Mirrors the app's schema 2 (M2): provider details on items, synced so a new device has them at once.
-- TV seasons and episodes are not synced: they are display-only provider data that each device
-- fetches again (item detail -> Refresh details).
ALTER TABLE item ADD COLUMN description TEXT;
ALTER TABLE item ADD COLUMN metadata TEXT;
ALTER TABLE item ADD COLUMN details_fetched_at INTEGER;
