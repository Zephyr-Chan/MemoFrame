CREATE TABLE IF NOT EXISTS photo_gps_scan (
 asset_id INTEGER PRIMARY KEY REFERENCES media_asset(id) ON DELETE CASCADE,
 source_modified_at INTEGER NOT NULL, source_size INTEGER NOT NULL,
 checked_at INTEGER NOT NULL, result TEXT NOT NULL CHECK(result IN ('GPS','NONE','UNREADABLE'))
);

ALTER TABLE media_fingerprint ADD COLUMN sha256 TEXT;
