ALTER TABLE media_asset ADD COLUMN album_key TEXT NOT NULL DEFAULT '';
ALTER TABLE video_asset ADD COLUMN album_key TEXT NOT NULL DEFAULT '';
CREATE TABLE album_exclusion (
  album_key TEXT PRIMARY KEY,
  display_name TEXT NOT NULL,
  updated_at INTEGER NOT NULL
);
CREATE INDEX ix_media_album_key ON media_asset(album_key);
CREATE INDEX ix_video_album_key ON video_asset(album_key);
CREATE TABLE ai_photo_analysis (
  asset_id INTEGER NOT NULL REFERENCES media_asset(id) ON DELETE CASCADE,
  source_modified INTEGER NOT NULL,
  source_size INTEGER NOT NULL,
  model_id TEXT NOT NULL,
  prompt_version INTEGER NOT NULL,
  result_json TEXT NOT NULL,
  created_at INTEGER NOT NULL,
  PRIMARY KEY(asset_id,model_id,prompt_version)
);
