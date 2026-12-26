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
