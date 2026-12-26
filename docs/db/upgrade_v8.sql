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
