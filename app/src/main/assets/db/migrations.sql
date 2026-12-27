-- Each numbered section changes version N-1 to version N. Section 1 supplies the legacy fixture.

-- version 1
-- 首次安装创建基础表，涉及 media_asset、media_fingerprint、memory_event、event_asset、creation_project、creation_item。由 SQLiteOpenHelper 按版本顺序执行。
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

-- version 2
-- 从上一版本迁移到版本 2，涉及 media_asset。由 SQLiteOpenHelper 按版本顺序执行。
ALTER TABLE media_asset ADD COLUMN last_viewed_at INTEGER NOT NULL DEFAULT 0;

-- version 3
-- 从上一版本迁移到版本 3，涉及 video_asset、media_asset。由 SQLiteOpenHelper 按版本顺序执行。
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

-- version 4
-- 从上一版本迁移到版本 4，涉及 trip、photo_place、trip_photo、trip_track_point、trip_export。由 SQLiteOpenHelper 按版本顺序执行。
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

-- version 5
-- 从上一版本迁移到版本 5，涉及 magazine_issue、magazine_page、magazine_page_photo、magazine_export。由 SQLiteOpenHelper 按版本顺序执行。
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

-- version 6
-- 从上一版本迁移到版本 6，涉及 memory_collection、collection_event、shared_space、shared_member、shared_invitation。由 SQLiteOpenHelper 按版本顺序执行。
CREATE TABLE memory_collection (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  title TEXT NOT NULL CHECK(length(trim(title)) BETWEEN 1 AND 80),
  category TEXT NOT NULL DEFAULT '自定义',
  description TEXT NOT NULL DEFAULT '',
  cover_asset_id INTEGER REFERENCES media_asset(id) ON DELETE SET NULL,
  created_at INTEGER NOT NULL,
  updated_at INTEGER NOT NULL
);
CREATE INDEX ix_collection_time ON memory_collection(updated_at DESC,id DESC);
CREATE TABLE collection_event (
  collection_id INTEGER NOT NULL REFERENCES memory_collection(id) ON DELETE CASCADE,
  event_id INTEGER NOT NULL REFERENCES memory_event(id) ON DELETE CASCADE,
  sort_order INTEGER NOT NULL DEFAULT 0,
  added_at INTEGER NOT NULL,
  PRIMARY KEY(collection_id,event_id)
);
CREATE INDEX ix_collection_event_event ON collection_event(event_id);

CREATE TABLE shared_space (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  title TEXT NOT NULL CHECK(length(trim(title)) BETWEEN 1 AND 80),
  owner_subject TEXT NOT NULL,
  visibility TEXT NOT NULL DEFAULT 'PRIVATE' CHECK(visibility IN ('PRIVATE','INVITE_ONLY','LINK')),
  status TEXT NOT NULL DEFAULT 'ACTIVE' CHECK(status IN ('ACTIVE','SUSPENDED','CLOSED')),
  created_at INTEGER NOT NULL,
  updated_at INTEGER NOT NULL
);
CREATE TABLE shared_member (
  space_id INTEGER NOT NULL REFERENCES shared_space(id) ON DELETE CASCADE,
  subject TEXT NOT NULL,
  display_name TEXT NOT NULL DEFAULT '',
  role TEXT NOT NULL CHECK(role IN ('OWNER','ADMIN','EDITOR','VIEWER')),
  membership_status TEXT NOT NULL DEFAULT 'PENDING'
    CHECK(membership_status IN ('PENDING','ACTIVE','REJECTED','REMOVED')),
  requested_at INTEGER NOT NULL,
  decided_at INTEGER,
  decided_by TEXT,
  PRIMARY KEY(space_id,subject)
);
CREATE INDEX ix_shared_member_inbox ON shared_member(subject,membership_status,requested_at DESC);
CREATE TABLE shared_invitation (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  space_id INTEGER NOT NULL REFERENCES shared_space(id) ON DELETE CASCADE,
  inviter_subject TEXT NOT NULL,
  invitee_subject TEXT,
  invite_code_digest TEXT NOT NULL UNIQUE,
  invitation_status TEXT NOT NULL DEFAULT 'PENDING'
    CHECK(invitation_status IN ('PENDING','ACCEPTED','DECLINED','EXPIRED','REVOKED')),
  expires_at INTEGER NOT NULL,
  created_at INTEGER NOT NULL,
  responded_at INTEGER
);
CREATE INDEX ix_shared_invite_inbox ON shared_invitation(invitee_subject,invitation_status,created_at DESC);

-- version 7
-- 从上一版本迁移到版本 7，涉及 photo_place_suggestion。由 SQLiteOpenHelper 按版本顺序执行。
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

-- version 8
-- 从上一版本迁移到版本 8，涉及 creation_project、portfolio_category、portfolio_assignment。由 SQLiteOpenHelper 按版本顺序执行。
ALTER TABLE creation_project ADD COLUMN poster_layout TEXT NOT NULL DEFAULT 'DOUBLE_COLUMN'
  CHECK(poster_layout IN ('HERO_GROUP','HERO_COLLAGE','DOUBLE_COLUMN'));
ALTER TABLE creation_project ADD COLUMN visual_style TEXT NOT NULL DEFAULT 'PAPER'
  CHECK(visual_style IN ('PAPER','POLAROID','CINEMA'));
UPDATE creation_project SET poster_layout=CASE WHEN template='TIMELINE' THEN 'HERO_GROUP' ELSE 'DOUBLE_COLUMN' END;

CREATE TABLE portfolio_category (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  name TEXT NOT NULL UNIQUE COLLATE NOCASE CHECK(length(trim(name)) BETWEEN 1 AND 24),
  is_builtin INTEGER NOT NULL DEFAULT 0 CHECK(is_builtin IN (0,1)),
  created_at INTEGER NOT NULL
);
INSERT INTO portfolio_category(name,is_builtin,created_at) VALUES
  ('人像',1,0),('商业',1,0),('旅拍',1,0);

CREATE TABLE portfolio_assignment (
  item_key TEXT PRIMARY KEY,
  category_id INTEGER REFERENCES portfolio_category(id) ON DELETE SET NULL,
  updated_at INTEGER NOT NULL
);
CREATE INDEX ix_portfolio_assignment_category ON portfolio_assignment(category_id,updated_at DESC);

-- version 9
-- 从上一版本迁移到版本 9，涉及 social_account、social_friend、social_post、social_post_photo、social_like、social_comment。由 SQLiteOpenHelper 按版本顺序执行。
CREATE TABLE social_account (
  id TEXT PRIMARY KEY,
  display_name TEXT NOT NULL CHECK(length(trim(display_name)) BETWEEN 1 AND 40),
  bio TEXT NOT NULL DEFAULT '',
  avatar_asset_id INTEGER REFERENCES media_asset(id) ON DELETE SET NULL,
  email TEXT NOT NULL DEFAULT '',
  phone TEXT NOT NULL DEFAULT '',
  created_at INTEGER NOT NULL,
  updated_at INTEGER NOT NULL
);
INSERT INTO social_account(id,display_name,created_at,updated_at) VALUES('local:self','我的影像',0,0);
CREATE TABLE social_friend (
  owner_id TEXT NOT NULL REFERENCES social_account(id) ON DELETE CASCADE,
  friend_id TEXT NOT NULL REFERENCES social_account(id) ON DELETE CASCADE,
  status TEXT NOT NULL CHECK(status IN ('PENDING','ACCEPTED','BLOCKED')),
  updated_at INTEGER NOT NULL,
  CHECK(owner_id<>friend_id),
  PRIMARY KEY(owner_id,friend_id)
);
CREATE TABLE social_post (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  author_id TEXT NOT NULL REFERENCES social_account(id),
  body TEXT NOT NULL DEFAULT '' CHECK(length(body)<=2000),
  place TEXT NOT NULL DEFAULT '' CHECK(length(place)<=80),
  visibility TEXT NOT NULL CHECK(visibility IN ('PUBLIC','FRIENDS','PRIVATE')),
  sync_state TEXT NOT NULL DEFAULT 'LOCAL_ONLY' CHECK(sync_state IN ('LOCAL_ONLY','PENDING','SYNCED','FAILED')),
  remote_id TEXT UNIQUE,
  local_key TEXT UNIQUE,
  created_at INTEGER NOT NULL,
  updated_at INTEGER NOT NULL
);
CREATE INDEX ix_social_feed ON social_post(created_at DESC,id DESC);
CREATE INDEX ix_social_author ON social_post(author_id,created_at DESC);
CREATE TABLE social_post_photo (
  post_id INTEGER NOT NULL REFERENCES social_post(id) ON DELETE CASCADE,
  asset_id INTEGER NOT NULL REFERENCES media_asset(id),
  sort_order INTEGER NOT NULL CHECK(sort_order BETWEEN 0 AND 8),
  PRIMARY KEY(post_id,asset_id),
  UNIQUE(post_id,sort_order)
);
CREATE TABLE social_like (
  post_id INTEGER NOT NULL REFERENCES social_post(id) ON DELETE CASCADE,
  actor_id TEXT NOT NULL REFERENCES social_account(id),
  created_at INTEGER NOT NULL,
  PRIMARY KEY(post_id,actor_id)
);
CREATE TABLE social_comment (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  post_id INTEGER NOT NULL REFERENCES social_post(id) ON DELETE CASCADE,
  author_id TEXT NOT NULL REFERENCES social_account(id),
  body TEXT NOT NULL CHECK(length(trim(body)) BETWEEN 1 AND 500),
  created_at INTEGER NOT NULL
);
CREATE INDEX ix_social_comment ON social_comment(post_id,created_at,id);

-- version 10
-- 从上一版本迁移到版本 10，涉及 review_activity、social_post。由 SQLiteOpenHelper 按版本顺序执行。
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

-- version 11
-- 从上一版本迁移到版本 11，涉及 magazine_issue。由 SQLiteOpenHelper 按版本顺序执行。
ALTER TABLE magazine_issue ADD COLUMN cover_style TEXT NOT NULL DEFAULT 'EDITORIAL'
  CHECK(cover_style IN ('EDITORIAL','OVERLAY','PLATE'));

-- version 12
-- 从上一版本迁移到版本 12，涉及 media_asset、video_asset、album_exclusion、ai_photo_analysis。由 SQLiteOpenHelper 按版本顺序执行。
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

-- version 13
-- 从上一版本迁移到版本 13，涉及 photo_gps_scan、media_fingerprint。由 SQLiteOpenHelper 按版本顺序执行。
CREATE TABLE IF NOT EXISTS photo_gps_scan (
 asset_id INTEGER PRIMARY KEY REFERENCES media_asset(id) ON DELETE CASCADE,
 source_modified_at INTEGER NOT NULL, source_size INTEGER NOT NULL,
 checked_at INTEGER NOT NULL, result TEXT NOT NULL CHECK(result IN ('GPS','NONE','UNREADABLE'))
);

ALTER TABLE media_fingerprint ADD COLUMN sha256 TEXT;

-- version 14
-- 从上一版本迁移到版本 14，涉及 trip_stop、trip_photo。由 SQLiteOpenHelper 按版本顺序执行。
CREATE TABLE trip_stop (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    trip_id INTEGER NOT NULL REFERENCES trip(id) ON DELETE CASCADE,
    day_no INTEGER NOT NULL CHECK(day_no BETWEEN 1 AND 365),
    name TEXT NOT NULL,
    note TEXT NOT NULL DEFAULT ''
);
ALTER TABLE trip_photo RENAME TO trip_photo_v13;
CREATE TABLE trip_photo (
    trip_id INTEGER NOT NULL REFERENCES trip(id) ON DELETE CASCADE,
    asset_id INTEGER NOT NULL REFERENCES media_asset(id) ON DELETE RESTRICT,
    sort_order INTEGER NOT NULL DEFAULT 0,
    note TEXT NOT NULL DEFAULT '',
    latitude REAL CHECK(latitude BETWEEN -90 AND 90),
    longitude REAL CHECK(longitude BETWEEN -180 AND 180),
    place_label TEXT NOT NULL DEFAULT '',
    stop_id INTEGER REFERENCES trip_stop(id) ON DELETE SET NULL,
    PRIMARY KEY(trip_id,asset_id),
    CHECK((latitude IS NULL)=(longitude IS NULL))
);
INSERT INTO trip_photo(trip_id,asset_id,sort_order,note,latitude,longitude,place_label)
SELECT trip_id,asset_id,sort_order,note,latitude,longitude,place_label FROM trip_photo_v13;
DROP TABLE trip_photo_v13;
CREATE INDEX ix_trip_photo_order ON trip_photo(trip_id,sort_order,asset_id);
CREATE INDEX ix_trip_photo_asset ON trip_photo(asset_id);
