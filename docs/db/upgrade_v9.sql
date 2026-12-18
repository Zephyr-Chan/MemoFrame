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
