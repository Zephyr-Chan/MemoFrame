CREATE TABLE trip (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  title TEXT NOT NULL CHECK(length(trim(title)) BETWEEN 1 AND 80),
  journal TEXT NOT NULL DEFAULT '',
  start_at INTEGER NOT NULL,
  end_at INTEGER NOT NULL CHECK(end_at>=start_at),
  auto_key TEXT UNIQUE,
  created_at INTEGER NOT NULL,
  updated_at INTEGER NOT NULL
);
CREATE INDEX ix_trip_time ON trip(start_at DESC,id DESC);
CREATE TABLE photo_place (
  asset_id INTEGER PRIMARY KEY REFERENCES media_asset(id) ON DELETE CASCADE,
  latitude REAL NOT NULL CHECK(latitude BETWEEN -90 AND 90),
  longitude REAL NOT NULL CHECK(longitude BETWEEN -180 AND 180),
  label TEXT NOT NULL DEFAULT '',
  source TEXT NOT NULL CHECK(source IN ('EXIF','USER')),
  updated_at INTEGER NOT NULL
);
CREATE TABLE trip_photo (
  trip_id INTEGER NOT NULL REFERENCES trip(id) ON DELETE CASCADE,
  asset_id INTEGER NOT NULL UNIQUE REFERENCES media_asset(id) ON DELETE RESTRICT,
  sort_order INTEGER NOT NULL DEFAULT 0,
  note TEXT NOT NULL DEFAULT '',
  latitude REAL CHECK(latitude BETWEEN -90 AND 90),
  longitude REAL CHECK(longitude BETWEEN -180 AND 180),
  place_label TEXT NOT NULL DEFAULT '',
  PRIMARY KEY(trip_id,asset_id),
  CHECK((latitude IS NULL)=(longitude IS NULL))
);
CREATE INDEX ix_trip_photo_order ON trip_photo(trip_id,sort_order,asset_id);
CREATE TABLE trip_track_point (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  trip_id INTEGER NOT NULL REFERENCES trip(id) ON DELETE CASCADE,
  latitude REAL NOT NULL CHECK(latitude BETWEEN -90 AND 90),
  longitude REAL NOT NULL CHECK(longitude BETWEEN -180 AND 180),
  accuracy REAL NOT NULL DEFAULT 0 CHECK(accuracy>=0),
  recorded_at INTEGER NOT NULL,
  UNIQUE(trip_id,recorded_at)
);
CREATE INDEX ix_trip_track ON trip_track_point(trip_id,recorded_at);
CREATE TABLE trip_export (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  trip_id INTEGER REFERENCES trip(id) ON DELETE SET NULL,
  trip_title TEXT NOT NULL,
  output_uri TEXT NOT NULL UNIQUE,
  mime_type TEXT NOT NULL,
  created_at INTEGER NOT NULL
);
