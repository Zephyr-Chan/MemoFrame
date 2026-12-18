CREATE TABLE magazine_issue (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  title TEXT NOT NULL CHECK(length(trim(title)) BETWEEN 1 AND 80),
  source_album TEXT NOT NULL DEFAULT '',
  range_start INTEGER NOT NULL,
  range_end INTEGER NOT NULL CHECK(range_end>=range_start),
  status TEXT NOT NULL DEFAULT 'DRAFT' CHECK(status IN ('DRAFT','PUBLISHED')),
  created_at INTEGER NOT NULL,
  updated_at INTEGER NOT NULL
);
CREATE INDEX ix_magazine_range ON magazine_issue(range_start DESC,id DESC);
CREATE TABLE magazine_page (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  issue_id INTEGER NOT NULL REFERENCES magazine_issue(id) ON DELETE CASCADE,
  page_order INTEGER NOT NULL CHECK(page_order>=0),
  page_type TEXT NOT NULL CHECK(page_type IN ('COVER','SINGLE','SPREAD')),
  title TEXT NOT NULL DEFAULT '',
  story TEXT NOT NULL DEFAULT '',
  place TEXT NOT NULL DEFAULT '',
  UNIQUE(issue_id,page_order)
);
CREATE TABLE magazine_page_photo (
  page_id INTEGER NOT NULL REFERENCES magazine_page(id) ON DELETE CASCADE,
  slot INTEGER NOT NULL CHECK(slot IN (0,1)),
  asset_id INTEGER NOT NULL REFERENCES media_asset(id) ON DELETE RESTRICT,
  PRIMARY KEY(page_id,slot)
);
CREATE INDEX ix_magazine_photo_asset ON magazine_page_photo(asset_id);
CREATE TABLE magazine_export (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  issue_id INTEGER REFERENCES magazine_issue(id) ON DELETE SET NULL,
  issue_title TEXT NOT NULL,
  output_uri TEXT NOT NULL UNIQUE,
  mime_type TEXT NOT NULL,
  created_at INTEGER NOT NULL
);
