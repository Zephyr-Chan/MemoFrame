CREATE TABLE review_activity (
  local_day TEXT NOT NULL,
  media_kind TEXT NOT NULL CHECK(media_kind IN ('PHOTO','VIDEO')),
  asset_id INTEGER NOT NULL,
  first_at INTEGER NOT NULL,
  PRIMARY KEY(local_day,media_kind,asset_id)
);
INSERT OR IGNORE INTO review_activity SELECT date(last_viewed_at/1000,'unixepoch','localtime'),'PHOTO',id,last_viewed_at FROM media_asset WHERE last_viewed_at>0;
INSERT OR IGNORE INTO review_activity SELECT date(viewed_at/1000,'unixepoch','localtime'),'VIDEO',id,viewed_at FROM video_asset WHERE viewed_at>0;
ALTER TABLE social_post ADD COLUMN is_demo INTEGER NOT NULL DEFAULT 0 CHECK(is_demo IN (0,1));
