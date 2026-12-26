CREATE TABLE video_asset (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  uri TEXT NOT NULL UNIQUE,
  source TEXT NOT NULL CHECK (source IN ('SYSTEM','PICKER','DEMO')),
  name TEXT NOT NULL,
  duration_ms INTEGER NOT NULL DEFAULT 0,
  size_bytes INTEGER NOT NULL DEFAULT 0,
  captured_at INTEGER NOT NULL,
  available INTEGER NOT NULL DEFAULT 1,
  favorite INTEGER NOT NULL DEFAULT 0,
  viewed_at INTEGER NOT NULL DEFAULT 0,
  pending_at INTEGER NOT NULL DEFAULT 0,
  trashed INTEGER NOT NULL DEFAULT 0
);
CREATE INDEX ix_video_feed ON video_asset(available,trashed,pending_at,captured_at DESC);
CREATE INDEX ix_media_viewed ON media_asset(last_viewed_at);
