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
