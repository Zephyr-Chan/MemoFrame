CREATE TABLE photo_place_suggestion (
  asset_id INTEGER PRIMARY KEY REFERENCES media_asset(id) ON DELETE CASCADE,
  latitude REAL NOT NULL CHECK(latitude BETWEEN -90 AND 90),
  longitude REAL NOT NULL CHECK(longitude BETWEEN -180 AND 180),
  anchor_asset_id INTEGER NOT NULL REFERENCES media_asset(id) ON DELETE CASCADE,
  anchor_delta_ms INTEGER NOT NULL CHECK(anchor_delta_ms>=0),
  confidence REAL NOT NULL CHECK(confidence>=0 AND confidence<=1),
  review_status TEXT NOT NULL DEFAULT 'PENDING' CHECK(review_status IN ('PENDING','ACCEPTED','REJECTED')),
  created_at INTEGER NOT NULL,
  reviewed_at INTEGER
);
CREATE INDEX ix_place_suggestion_review ON photo_place_suggestion(review_status,created_at DESC);
