CREATE TABLE media_asset (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  source_uri TEXT UNIQUE, source_kind TEXT NOT NULL CHECK(source_kind IN ('MEDIASTORE','PICKER','CAPTURE')),
  private_path TEXT UNIQUE, display_name TEXT NOT NULL,
  mime_type TEXT NOT NULL, size_bytes INTEGER NOT NULL DEFAULT 0 CHECK(size_bytes>=0),
  width INTEGER NOT NULL DEFAULT 0, height INTEGER NOT NULL DEFAULT 0,
  captured_at INTEGER NOT NULL, time_source TEXT NOT NULL CHECK(time_source IN ('TAKEN','ADDED','USER')),
  modified_at INTEGER NOT NULL DEFAULT 0, bucket_name TEXT,
  favorite INTEGER NOT NULL DEFAULT 0 CHECK(favorite IN (0,1)),
  reviewed INTEGER NOT NULL DEFAULT 0 CHECK(reviewed IN (0,1)),
  source_access TEXT NOT NULL DEFAULT 'UNKNOWN' CHECK(source_access IN ('AVAILABLE','UNKNOWN','UNAVAILABLE','TRASHED')),
  created_at INTEGER NOT NULL, updated_at INTEGER NOT NULL,
  CHECK(source_uri IS NOT NULL OR private_path IS NOT NULL)
);
CREATE INDEX ix_media_time ON media_asset(captured_at DESC);
CREATE INDEX ix_media_review ON media_asset(reviewed,favorite,captured_at);
CREATE TABLE media_fingerprint (
  asset_id INTEGER PRIMARY KEY REFERENCES media_asset(id) ON DELETE CASCADE,
  dhash TEXT NOT NULL, quality REAL NOT NULL CHECK(quality>=0 AND quality<=1),
  source_modified_at INTEGER NOT NULL, source_size INTEGER NOT NULL,
  algorithm_version INTEGER NOT NULL, computed_at INTEGER NOT NULL
);
CREATE TABLE memory_event (
  id INTEGER PRIMARY KEY AUTOINCREMENT, title TEXT NOT NULL CHECK(length(trim(title)) BETWEEN 1 AND 80),
  description TEXT NOT NULL DEFAULT '', tags TEXT NOT NULL DEFAULT '',
  start_at INTEGER NOT NULL, end_at INTEGER NOT NULL CHECK(end_at>=start_at),
  cover_asset_id INTEGER REFERENCES media_asset(id) ON DELETE SET NULL,
  important INTEGER NOT NULL DEFAULT 0 CHECK(important IN (0,1)),
  hidden INTEGER NOT NULL DEFAULT 0 CHECK(hidden IN (0,1)),
  created_at INTEGER NOT NULL, updated_at INTEGER NOT NULL
);
CREATE INDEX ix_event_time ON memory_event(start_at DESC);
CREATE TABLE event_asset (
  event_id INTEGER NOT NULL REFERENCES memory_event(id) ON DELETE CASCADE,
  asset_id INTEGER NOT NULL REFERENCES media_asset(id) ON DELETE RESTRICT,
  sort_order INTEGER NOT NULL DEFAULT 0, note TEXT NOT NULL DEFAULT '',
  PRIMARY KEY(event_id,asset_id)
);
CREATE INDEX ix_event_asset_asset ON event_asset(asset_id);
CREATE TABLE creation_project (
  id INTEGER PRIMARY KEY AUTOINCREMENT, event_id INTEGER REFERENCES memory_event(id) ON DELETE SET NULL,
  title TEXT NOT NULL CHECK(length(trim(title)) BETWEEN 1 AND 80),
  template TEXT NOT NULL CHECK(template IN ('PAIR','GRID4','TIMELINE')),
  recipe_version INTEGER NOT NULL DEFAULT 1, created_at INTEGER NOT NULL, updated_at INTEGER NOT NULL
);
CREATE TABLE creation_item (
  project_id INTEGER NOT NULL REFERENCES creation_project(id) ON DELETE CASCADE,
  position INTEGER NOT NULL CHECK(position>=0),
  asset_id INTEGER NOT NULL REFERENCES media_asset(id) ON DELETE RESTRICT,
  caption TEXT NOT NULL DEFAULT '', edit_json TEXT NOT NULL DEFAULT '{}',
  PRIMARY KEY(project_id,position)
);
CREATE INDEX ix_creation_item_asset ON creation_item(asset_id);
CREATE TABLE revisit_record (
  id INTEGER PRIMARY KEY AUTOINCREMENT, event_id INTEGER NOT NULL REFERENCES memory_event(id) ON DELETE CASCADE,
  reference_asset_id INTEGER NOT NULL REFERENCES media_asset(id) ON DELETE RESTRICT,
  new_asset_id INTEGER NOT NULL REFERENCES media_asset(id) ON DELETE RESTRICT,
  transform_json TEXT NOT NULL DEFAULT '{}', created_at INTEGER NOT NULL,
  CHECK(reference_asset_id<>new_asset_id)
);
CREATE INDEX ix_revisit_event ON revisit_record(event_id);
CREATE INDEX ix_revisit_ref ON revisit_record(reference_asset_id);
CREATE INDEX ix_revisit_new ON revisit_record(new_asset_id);
CREATE TABLE export_record (
  id INTEGER PRIMARY KEY AUTOINCREMENT, project_id INTEGER REFERENCES creation_project(id) ON DELETE SET NULL,
  output_uri TEXT NOT NULL UNIQUE, mime_type TEXT NOT NULL, created_at INTEGER NOT NULL
);
CREATE TABLE cleanup_queue (
  asset_id INTEGER PRIMARY KEY REFERENCES media_asset(id) ON DELETE CASCADE,
  staged_at INTEGER NOT NULL
);
CREATE TABLE hidden_date (
  local_date TEXT PRIMARY KEY CHECK(length(local_date)=10), created_at INTEGER NOT NULL
);
