"""Check the real SQLite migrations and social constraints in a temporary in-memory database."""
from pathlib import Path
import sqlite3
import unittest

SCRIPTS = Path(__file__).resolve().parents[1] / 'db'


def database(version):
    sql = sqlite3.connect(':memory:')
    sql.execute('PRAGMA foreign_keys=ON')
    sql.executescript((SCRIPTS / 'schema_v1.sql').read_text(encoding='utf-8'))
    for stage in range(2, version + 1):
        sql.executescript((SCRIPTS / f'upgrade_v{stage}.sql').read_text(encoding='utf-8'))
    return sql


class SocialSchemaTest(unittest.TestCase):
    def test_fresh_install_integrity(self):
        with database(12) as sql:
            self.assertEqual(sql.execute('PRAGMA integrity_check').fetchone()[0], 'ok')
            self.assertEqual(sql.execute('PRAGMA foreign_key_check').fetchall(), [])
            self.assertEqual(sql.execute('SELECT id FROM social_account').fetchone()[0], 'local:self')

    def test_upgrade_preserves_existing_photo_and_memory(self):
        with database(8) as sql:
            sql.execute("INSERT INTO media_asset(source_uri,source_kind,display_name,mime_type,captured_at,time_source,created_at,updated_at)"
                        " VALUES('content://test/1','PICKER','test.jpg','image/jpeg',1,'TAKEN',1,1)")
            sql.execute("INSERT INTO memory_event(title,start_at,end_at,created_at,updated_at,cover_asset_id) VALUES('kept',1,1,1,1,1)")
            sql.executescript((SCRIPTS / 'upgrade_v9.sql').read_text(encoding='utf-8'))
            self.assertEqual(sql.execute('SELECT title,cover_asset_id FROM memory_event').fetchone(), ('kept', 1))
            self.assertEqual(sql.execute('SELECT display_name FROM media_asset').fetchone()[0], 'test.jpg')

    def test_duplicate_likes_draft_keys_and_comment_cascade(self):
        with database(9) as sql:
            sql.execute("INSERT INTO social_post(author_id,body,visibility,local_key,created_at,updated_at) VALUES('local:self','hello','PRIVATE','draft-1',1,1)")
            sql.execute("INSERT INTO social_like VALUES(1,'local:self',1)")
            with self.assertRaises(sqlite3.IntegrityError):
                sql.execute("INSERT INTO social_like VALUES(1,'local:self',2)")
            with self.assertRaises(sqlite3.IntegrityError):
                sql.execute("INSERT INTO social_post(author_id,visibility,local_key,created_at,updated_at) VALUES('local:self','PUBLIC','draft-1',2,2)")
            sql.execute("INSERT INTO social_comment(post_id,author_id,body,created_at) VALUES(1,'local:self','note',1)")
            sql.execute('DELETE FROM social_post WHERE id=1')
            self.assertEqual(sql.execute('SELECT count(*) FROM social_like').fetchone()[0], 0)
            self.assertEqual(sql.execute('SELECT count(*) FROM social_comment').fetchone()[0], 0)
            self.assertEqual(sql.execute('SELECT count(*) FROM social_account').fetchone()[0], 1)

    def test_invalid_visibility_and_self_friend_rejected(self):
        with database(9) as sql:
            with self.assertRaises(sqlite3.IntegrityError):
                sql.execute("INSERT INTO social_post(author_id,visibility,created_at,updated_at) VALUES('local:self','INVALID',1,1)")
            with self.assertRaises(sqlite3.IntegrityError):
                sql.execute("INSERT INTO social_friend VALUES('local:self','local:self','ACCEPTED',1)")

    def test_daily_history_upgrade_and_deduplication(self):
        with database(9) as sql:
            sql.execute("INSERT INTO media_asset(source_uri,source_kind,display_name,mime_type,captured_at,time_source,created_at,updated_at,last_viewed_at)"
                        " VALUES('content://test/1','PICKER','test.jpg','image/jpeg',1,'TAKEN',1,1,1781000000000)")
            sql.executescript((SCRIPTS / 'upgrade_v10.sql').read_text(encoding='utf-8'))
            day = sql.execute('SELECT local_day FROM review_activity').fetchone()[0]
            self.assertEqual(sql.execute('SELECT count(*) FROM review_activity').fetchone()[0], 1)
            sql.execute("INSERT OR IGNORE INTO review_activity VALUES(?,'PHOTO',1,1781000000001)", (day,))
            self.assertEqual(sql.execute('SELECT count(*) FROM review_activity').fetchone()[0], 1)
            sql.execute("INSERT INTO review_activity VALUES(?,'VIDEO',1,1781000000001)", (day,))
            sql.execute("INSERT INTO review_activity VALUES('2027-01-01','PHOTO',1,1798761600000)")
            self.assertEqual(sql.execute('SELECT count(*) FROM review_activity').fetchone()[0], 3)
            self.assertEqual(sql.execute('SELECT is_demo FROM social_post').fetchall(), [])


    def test_magazine_style_migration_preserves_existing_issue(self):
        with database(10) as sql:
            sql.execute("INSERT INTO magazine_issue(title,source_album,range_start,range_end,created_at,updated_at) VALUES('kept','',1,2,1,1)")
            sql.executescript((SCRIPTS / 'upgrade_v11.sql').read_text(encoding='utf-8'))
            self.assertEqual(sql.execute('SELECT title,cover_style FROM magazine_issue').fetchone(), ('kept','EDITORIAL'))
            sql.execute("UPDATE magazine_issue SET cover_style='PLATE'")
            with self.assertRaises(sqlite3.IntegrityError):
                sql.execute("UPDATE magazine_issue SET cover_style='UNKNOWN'")


    def test_exclusions_apply_before_limit_and_include_private_copies(self):
        with database(12) as sql:
            for i in range(6):
                key = 'external_primary:Pictures/WeChat/' if i < 5 else 'external_primary:DCIM/Camera/'
                sql.execute("INSERT INTO media_asset(source_uri,source_kind,display_name,mime_type,captured_at,time_source,created_at,updated_at,source_access,album_key,private_path)"
                            " VALUES(?,'MEDIASTORE','test.jpg','image/jpeg',1,'TAKEN',1,1,'AVAILABLE',?,?)", ('content://test/'+str(i), key, 'assets/kept.jpg' if i==0 else None))
            sql.execute("INSERT INTO album_exclusion VALUES('external_primary:Pictures/WeChat/','WeChat',1)")
            query = "SELECT a.id FROM media_asset a WHERE (a.private_path IS NOT NULL OR a.source_access='AVAILABLE') AND NOT EXISTS(SELECT 1 FROM album_exclusion e WHERE e.album_key=a.album_key) LIMIT 3"
            self.assertEqual(sql.execute(query).fetchall(), [(6,)])
            sql.execute('DELETE FROM album_exclusion')
            self.assertEqual(len(sql.execute(query).fetchall()), 3)
            self.assertEqual(sql.execute('SELECT count(*) FROM media_asset').fetchone()[0], 6)



    def test_v13_preserves_fingerprints_and_gps_checkpoint(self):
        with database(12) as sql:
            sql.execute("INSERT INTO media_asset(source_uri,source_kind,display_name,mime_type,captured_at,time_source,created_at,updated_at) VALUES('content://test/gps','PICKER','gps.jpg','image/jpeg',1,'TAKEN',1,1)")
            sql.executescript((SCRIPTS / 'upgrade_v13.sql').read_text(encoding='utf-8'))
            sql.execute("INSERT INTO photo_gps_scan VALUES(1,0,0,1,'NONE')")
            self.assertEqual(sql.execute('SELECT result FROM photo_gps_scan').fetchone()[0], 'NONE')
            self.assertIn('sha256', [row[1] for row in sql.execute('PRAGMA table_info(media_fingerprint)')])
            sql.execute('DELETE FROM media_asset WHERE id=1')
            self.assertEqual(sql.execute('SELECT count(*) FROM photo_gps_scan').fetchone()[0], 0)


    def test_v14_preserves_trip_media_and_allows_cross_trip_reuse(self):
        with database(13) as sql:
            sql.execute("INSERT INTO media_asset(source_uri,source_kind,display_name,mime_type,captured_at,time_source,created_at,updated_at) VALUES('content://test/trip','PICKER','trip.jpg','image/jpeg',1,'TAKEN',1,1)")
            sql.executemany("INSERT INTO trip(title,start_at,end_at,created_at,updated_at) VALUES(?,1,2,1,2)",[('A',),('B',)])
            sql.execute("INSERT INTO trip_photo(trip_id,asset_id,sort_order,note) VALUES(1,1,2,'legacy')")
            sql.executescript((SCRIPTS / 'upgrade_v14.sql').read_text(encoding='utf-8'))
            self.assertEqual((2,'legacy',None),sql.execute('SELECT sort_order,note,stop_id FROM trip_photo').fetchone())
            sql.execute("INSERT INTO trip_stop(trip_id,day_no,name) VALUES(2,1,'Stop')")
            sql.execute("INSERT INTO trip_photo(trip_id,asset_id,stop_id) VALUES(2,1,1)")
            sql.execute('DELETE FROM trip_stop')
            self.assertEqual(2,sql.execute('SELECT count(*) FROM trip_photo WHERE stop_id IS NULL').fetchone()[0])
            self.assertEqual([],sql.execute('PRAGMA foreign_key_check').fetchall())


if __name__ == '__main__':
    unittest.main()
