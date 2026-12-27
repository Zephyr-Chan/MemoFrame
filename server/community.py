# 可选社群服务。HTTP 请求经会话和权限检查后读写服务端 SQLite。
"""MemoFrame development community service. Python standard library + SQLite."""

import argparse
import base64
import hashlib
import hmac
import json
import re
import secrets
import sqlite3
import time
import threading
import os
import smtplib
import ssl
from email.message import EmailMessage
from collections import deque
from contextlib import closing
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import urlsplit, parse_qs

SCHEMA = """
PRAGMA journal_mode=WAL;
CREATE TABLE IF NOT EXISTS albums(id INTEGER PRIMARY KEY AUTOINCREMENT, owner TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE, title TEXT NOT NULL, created INTEGER NOT NULL);
CREATE TABLE IF NOT EXISTS members(album INTEGER REFERENCES albums(id) ON DELETE CASCADE, person TEXT REFERENCES users(id) ON DELETE CASCADE, role TEXT NOT NULL CHECK(role IN ('VIEWER','EDITOR')), active INTEGER NOT NULL DEFAULT 0, PRIMARY KEY(album,person));
CREATE TABLE IF NOT EXISTS contributions(id INTEGER PRIMARY KEY AUTOINCREMENT, album INTEGER REFERENCES albums(id) ON DELETE CASCADE, actor TEXT REFERENCES users(id) ON DELETE CASCADE, jpeg BLOB NOT NULL, created INTEGER NOT NULL, UNIQUE(album,actor,jpeg));
CREATE TABLE IF NOT EXISTS users(id TEXT PRIMARY KEY, login TEXT UNIQUE NOT NULL, name TEXT NOT NULL, salt TEXT NOT NULL, password TEXT NOT NULL);
CREATE TABLE IF NOT EXISTS sessions(token TEXT PRIMARY KEY, user_id TEXT REFERENCES users(id) ON DELETE CASCADE, expires INTEGER NOT NULL);
CREATE TABLE IF NOT EXISTS friends(sender TEXT REFERENCES users(id), receiver TEXT REFERENCES users(id), status TEXT NOT NULL, PRIMARY KEY(sender,receiver));
CREATE TABLE IF NOT EXISTS posts(id INTEGER PRIMARY KEY, author TEXT REFERENCES users(id), body TEXT NOT NULL, visibility TEXT NOT NULL, created INTEGER NOT NULL, local_key TEXT NOT NULL, UNIQUE(author,local_key));
CREATE TABLE IF NOT EXISTS images(post_id INTEGER REFERENCES posts(id) ON DELETE CASCADE, position INTEGER, jpeg BLOB NOT NULL, PRIMARY KEY(post_id,position));
CREATE TABLE IF NOT EXISTS likes(post_id INTEGER REFERENCES posts(id) ON DELETE CASCADE, actor TEXT REFERENCES users(id), PRIMARY KEY(post_id,actor));
CREATE TABLE IF NOT EXISTS comments(id INTEGER PRIMARY KEY, post_id INTEGER REFERENCES posts(id) ON DELETE CASCADE, actor TEXT REFERENCES users(id), body TEXT NOT NULL, created INTEGER NOT NULL);
CREATE TABLE IF NOT EXISTS notices(id INTEGER PRIMARY KEY, receiver TEXT REFERENCES users(id), actor TEXT REFERENCES users(id), kind TEXT NOT NULL, post_id INTEGER REFERENCES posts(id) ON DELETE CASCADE, created INTEGER NOT NULL, read INTEGER DEFAULT 0);
CREATE TABLE IF NOT EXISTS verified_emails(user_id TEXT PRIMARY KEY REFERENCES users(id) ON DELETE CASCADE, email TEXT UNIQUE NOT NULL);
CREATE TABLE IF NOT EXISTS email_codes(email TEXT NOT NULL, purpose TEXT NOT NULL, digest TEXT NOT NULL, expires INTEGER NOT NULL, sent_at INTEGER NOT NULL, attempts INTEGER NOT NULL DEFAULT 0, PRIMARY KEY(email,purpose));
"""


class ApiError(Exception):
    def __init__(self, status, message):
        """将错误的 HTTP 状态与可读原因一起保留，发送响应时统一取出。"""
        self.status, self.message = status, message


def check(ok, message, status=400):
    """检查业务条件，条件为假时用调用方指定的 HTTP 状态和说明中止本次请求。"""
    if not ok:
        raise ApiError(status, message)


def field(data, key, minimum=1, maximum=2000):
    """从 JSON 对象中取出指定文本，检查类型和去空格后的长度。"""
    value = data.get(key, "")
    check(isinstance(value, str), "字段格式错误")
    value = value.strip()
    check(minimum <= len(value) <= maximum, f"{key} 长度不合法")
    return value


def password_hash(password, salt):
    """根据本次密码和账号的独立盐值生成可存储的校验结果。"""
    return hashlib.pbkdf2_hmac("sha256", password.encode(), bytes.fromhex(salt), 600_000).hex()


def digest(token):
    """为会话字符串生成数据库使用的查找值。"""
    return hashlib.sha256(token.encode()).hexdigest()


def now():
    """返回服务端当前时间戳，供会话过期和消息排序使用。"""
    return int(time.time() * 1000)


def accepted(db, a, b):
    """查询两个账号之间是否已经有双方确认的好友关系。"""
    return (
        db.execute(
            "SELECT 1 FROM friends WHERE status='ACCEPTED' AND ((sender=? AND receiver=?) OR (sender=? AND receiver=?))",
            (a, b, b, a),
        ).fetchone()
        is not None
    )


def blocked(db, a, b):
    """查询账号间的屏蔽关系，供互动和读取前的权限判断使用。"""
    return (
        db.execute(
            "SELECT 1 FROM friends WHERE status='BLOCKED' AND ((sender=? AND receiver=?) OR (sender=? AND receiver=?))",
            (a, b, b, a),
        ).fetchone()
        is not None
    )


def visible(db, post, me):
    """结合发帖人、可见范围和好友状态判断当前用户是否能看到动态。"""
    return (
        post
        and not blocked(db, me, post["author"])
        and (
            post["author"] == me
            or post["visibility"] == "PUBLIC"
            or (post["visibility"] == "FRIENDS" and accepted(db, me, post["author"]))
        )
    )


def notify(db, receiver, actor, kind, post=None):
    """记录需要提醒的事件，将动作发起人和相关帖子留给通知页跳转。"""
    if receiver != actor:
        db.execute(
            "INSERT INTO notices(receiver,actor,kind,post_id,created) VALUES(?,?,?,?,?)",
            (receiver, actor, kind, post, now()),
        )


def view_post(db, post, me):
    """将动态、作者和当前用户的互动状态组织成客户端可以读取的字段。"""
    result = dict(post)
    result["name"] = db.execute("SELECT name FROM users WHERE id=?", (post["author"],)).fetchone()[0]
    result["likes"] = db.execute("SELECT count(*) FROM likes WHERE post_id=?", (post["id"],)).fetchone()[0]
    result["liked"] = bool(
        db.execute("SELECT 1 FROM likes WHERE post_id=? AND actor=?", (post["id"], me)).fetchone()
    )
    result["comments"] = db.execute(
        "SELECT count(*) FROM comments WHERE post_id=?", (post["id"],)
    ).fetchone()[0]
    result["photo_count"] = db.execute(
        "SELECT count(*) FROM images WHERE post_id=?", (post["id"],)
    ).fetchone()[0]
    result.pop("local_key", None)
    return result


def album_notice(db, aid, receiver, actor, kind):
    # Coalesce unread uploads by album and contributor, including network retries.
    """写入与成员或照片变动有关的相册提醒，按相册定位后续操作。"""
    db.execute("DELETE FROM notices WHERE receiver=? AND actor=? AND album_id=? AND kind=? AND read=0",
               (receiver, actor, aid, kind))
    db.execute("INSERT INTO notices(receiver,actor,kind,created,album_id) VALUES(?,?,?,?,?)",
               (receiver, actor, kind, now(), aid))


def album_request(db, method, path, data, me):
    """按路径区分共同相册、成员与照片请求，先核对身份和成员角色再执行操作。"""
    if not path and method == "POST":
        aid = db.execute(
            "INSERT INTO albums(owner,title,created) VALUES(?,?,?)", (me, field(data, "title", 1, 60), now())
        ).lastrowid
        return {"id": aid}
    if not path and method == "GET":
        rows = db.execute(
            """SELECT a.id,a.title,a.owner,u.name,coalesce(m.role,'OWNER') role,coalesce(m.active,1) active
            FROM albums a JOIN users u ON u.id=a.owner LEFT JOIN members m ON m.album=a.id AND m.person=?
            WHERE a.owner=? OR m.person=? ORDER BY a.id DESC""",
            (me, me, me),
        )
        return {"items": [dict(r) for r in rows if r["owner"] == me or accepted(db, me, r["owner"])]}
    check(path, "相册不存在", 404)
    aid = int(path[0])
    album = db.execute("SELECT * FROM albums WHERE id=?", (aid,)).fetchone()
    check(album, "相册不存在", 404)
    owner = album["owner"] == me
    member = db.execute("SELECT * FROM members WHERE album=? AND person=?", (aid, me)).fetchone()
    check(owner or (member and accepted(db, me, album["owner"])), "相册不可访问", 404)
    op = path[1:]
    if op == ["leave"] and method == "POST":
        check(not owner, "创建者请使用解散相册", 403)
        db.execute("DELETE FROM members WHERE album=? AND person=?", (aid, me))
        return {"ok": True}
    if op == ["accept"] and method == "POST" and not owner:
        db.execute("UPDATE members SET active=1 WHERE album=? AND person=?", (aid, me))
        return {"ok": True}
    check(owner or member["active"], "请先接受邀请", 403)
    if not op and method == "GET":
        people = db.execute(
            "SELECT m.*,u.name FROM members m JOIN users u ON u.id=m.person WHERE album=?", (aid,)
        )
        images = db.execute(
            "SELECT c.id,c.actor,u.name FROM contributions c JOIN users u ON u.id=c.actor WHERE album=? ORDER BY c.id DESC",
            (aid,),
        )
        return {
            "members": [dict(r) for r in people] if owner else [],
            "photos": [dict(r) for r in images if not blocked(db, me, r["actor"])],
            "role": "OWNER" if owner else member["role"],
        }
    if not op and method == "DELETE":
        check(owner, "仅创建者可解散", 403)
        db.execute("DELETE FROM albums WHERE id=?", (aid,))
        return {"ok": True}
    if op == ["members"] and method == "POST":
        check(owner, "仅创建者可管理成员", 403)
        peer = field(data, "id", 1, 80)
        role = field(data, "role", 1, 10)
        if role == "REMOVE":
            db.execute("DELETE FROM members WHERE album=? AND person=?", (aid, peer))
        else:
            check(
                role in ("VIEWER", "EDITOR") and peer != me and accepted(db, me, peer),
                "请选择好友与权限",
                403,
            )
            invited = not db.execute("SELECT 1 FROM members WHERE album=? AND person=?", (aid, peer)).fetchone()
            db.execute(
                """INSERT INTO members(album,person,role) VALUES(?,?,?)
                ON CONFLICT(album,person) DO UPDATE SET role=excluded.role""",
                (aid, peer, role),
            )
            if invited:
                album_notice(db, aid, peer, me, "ALBUM_INVITE")
        return {"ok": True}
    if op == ["photos"] and method == "POST":
        check(owner or member["role"] == "EDITOR", "仅可浏览", 403)
        images = data.get("photos")
        check(isinstance(images, list) and 1 <= len(images) <= 6, "请选择 1–6 张照片")
        previous = db.total_changes
        for encoded in images:
            raw = decode_photo(encoded, "无效图片")
            db.execute(
                "INSERT OR IGNORE INTO contributions(album,actor,jpeg,created) VALUES(?,?,?,?)",
                (aid, me, raw, now()),
            )
        if db.total_changes > previous:
            recipients = [album["owner"]] + [r[0] for r in db.execute(
                "SELECT person FROM members WHERE album=? AND active=1", (aid,))]
            for receiver in recipients:
                if receiver != me and not blocked(db, receiver, me):
                    album_notice(db, aid, receiver, me, "ALBUM_PHOTOS")
        return {"ok": True}
    if len(op) == 2 and op[0] == "photos":
        image = db.execute(
            "SELECT actor,jpeg FROM contributions WHERE album=? AND id=?", (aid, int(op[1]))
        ).fetchone()
        check(image and not blocked(db, me, image["actor"]), "照片不可访问", 404)
        if method == "GET":
            return image["jpeg"]
        if method == "DELETE":
            check(owner or (member["role"] == "EDITOR" and image["actor"] == me), "无权移除", 403)
            db.execute("DELETE FROM contributions WHERE album=? AND id=?", (aid, int(op[1])))
            return {"ok": True}
    raise ApiError(404, "操作不存在")


def email_address(data):
    """整理邮件地址并检查基本格式，再交给邮件验证码流程。"""
    address = field(data, "login", 5, 120).lower()
    check(re.fullmatch(r"[a-z0-9._%+-]+@[a-z0-9.-]+\.[a-z]{2,}", address), "请输入有效邮箱")
    return address


def smtp_mailer():
    """从服务进程环境读取发件配置，向验证码逻辑提供发送回调。"""
    host = os.environ.get("MEMOFRAME_SMTP_HOST", "").strip()
    if not host:
        return None
    sender = os.environ.get("MEMOFRAME_SMTP_FROM", "").strip()
    user = os.environ.get("MEMOFRAME_SMTP_USER", "")
    password = os.environ.get("MEMOFRAME_SMTP_PASSWORD", "")
    port = int(os.environ.get("MEMOFRAME_SMTP_PORT", "587"))
    if not sender:
        raise RuntimeError("MEMOFRAME_SMTP_FROM is required when SMTP is enabled")

    def send(address, code, purpose):
        """按本次操作目的生成邮件主题与正文，用服务配置的 SMTP 连接发送验证码。"""
        mail = EmailMessage()
        mail["From"] = sender
        mail["To"] = address
        mail["Subject"] = "MemoFrame 邮箱验证码"
        mail.set_content(f"你的 MemoFrame 验证码是 {code}，10 分钟内有效。")
        if port == 465:
            with smtplib.SMTP_SSL(host, port, timeout=12, context=ssl.create_default_context()) as client:
                if user:
                    client.login(user, password)
                client.send_message(mail)
        else:
            with smtplib.SMTP(host, port, timeout=12) as client:
                client.starttls(context=ssl.create_default_context())
                if user:
                    client.login(user, password)
                client.send_message(mail)

    return send


def issue_session(db, uid, name):
    """为通过验证的用户创建带有效期限的会话并返回客户端需要的身份信息。"""
    token = secrets.token_urlsafe(32)
    db.execute("DELETE FROM sessions WHERE expires<?", (now(),))
    db.execute("INSERT INTO sessions VALUES(?,?,?)", (digest(token), uid, now() + 30 * 86400000))
    return {"token": token, "id": uid, "name": name}


class Service(ThreadingHTTPServer):
    daemon_threads = True

    def __init__(self, address, database, mailer=None, otp_secret=None):
        """注册监听地址、数据库路径与可选的发件组件，再初始化本轮服务状态。"""
        super().__init__(address, Handler)
        self.database = database
        self.mailer = mailer
        self.otp_secret = (otp_secret or secrets.token_hex(32)).encode()
        self.auth_lock = threading.Lock()
        self.auth_attempts = {}
        with closing(self.connect()) as db:
            db.executescript(SCHEMA)
            if "album_id" not in {row[1] for row in db.execute("PRAGMA table_info(notices)")}:
                db.execute("ALTER TABLE notices ADD COLUMN album_id INTEGER REFERENCES albums(id) ON DELETE CASCADE")
            db.executescript("""
                CREATE INDEX IF NOT EXISTS album_alerts ON notices(album_id,receiver);
                CREATE TRIGGER IF NOT EXISTS remove_album_notices AFTER DELETE ON members BEGIN
                    DELETE FROM notices WHERE album_id=OLD.album AND (receiver=OLD.person OR actor=OLD.person);
                END;
                CREATE TRIGGER IF NOT EXISTS clear_album_invite AFTER UPDATE OF active ON members WHEN NEW.active=1 BEGIN
                    DELETE FROM notices WHERE receiver=NEW.person AND album_id=NEW.album AND kind='ALBUM_INVITE';
                END;
            """)

    def code_digest(self, email, purpose, code):
        """将邮箱、用途和验证码关联，避免一种用途的验证结果被另一流程误用。"""
        return hmac.new(self.otp_secret, f"{email}|{purpose}|{code}".encode(), hashlib.sha256).hexdigest()

    def issue_code(self, db, email, purpose):
        """为指定邮箱和操作生成限时验证码，完成本次邮件投递和记录。"""
        check(self.mailer is not None, "服务器尚未配置邮箱验证码", 503)
        check(purpose in ("register", "login", "reset"), "验证码用途不合法")
        previous = db.execute(
            "SELECT sent_at FROM email_codes WHERE email=? AND purpose=?", (email, purpose)
        ).fetchone()
        check(not previous or now() - previous[0] >= 60000, "请等待 60 秒后重发", 429)
        account = db.execute("SELECT user_id FROM verified_emails WHERE email=?", (email,)).fetchone()
        if purpose == "register":
            check(not db.execute("SELECT 1 FROM users WHERE login=?", (email,)).fetchone(), "邮箱已注册", 409)
        elif not account:
            return {"ok": True}
        code = f"{secrets.randbelow(1000000):06d}"
        db.execute("DELETE FROM email_codes WHERE expires<?", (now(),))
        db.execute(
            "INSERT OR REPLACE INTO email_codes VALUES(?,?,?,?,?,0)",
            (email, purpose, self.code_digest(email, purpose, code), now() + 600000, now()),
        )
        try:
            self.mailer(email, code, purpose)
        except Exception:
            raise ApiError(503, "邮件服务暂时不可用")
        return {"ok": True}

    def consume_code(self, db, email, purpose, code):
        """核对验证码的用途、期限和使用状态，成功后更新记录以免重复使用。"""
        row = db.execute("SELECT * FROM email_codes WHERE email=? AND purpose=?", (email, purpose)).fetchone()
        check(row and row["expires"] > now() and row["attempts"] < 5, "验证码无效或已过期", 400)
        if not hmac.compare_digest(row["digest"], self.code_digest(email, purpose, code)):
            db.execute(
                "UPDATE email_codes SET attempts=attempts+1 WHERE email=? AND purpose=?", (email, purpose)
            )
            db.commit()  # preserve the failed-attempt counter even when the request is rejected
            raise ApiError(400, "验证码错误")
        db.execute("DELETE FROM email_codes WHERE email=? AND purpose=?", (email, purpose))

    def allow_auth(self, ip):
        """按客户端地址统计近期认证请求，超过限额时暂缓后续尝试。"""
        with self.auth_lock:
            current = time.monotonic()
            self.auth_attempts = {
                key: attempts
                for key, attempts in self.auth_attempts.items()
                if attempts and current - attempts[-1] < 60
            }
            attempts = self.auth_attempts.setdefault(ip, deque())
            while attempts and current - attempts[0] >= 60:
                attempts.popleft()
            check(len(attempts) < 30, "登录请求过多，请稍后再试", 429)
            attempts.append(current)

    def connect(self):
        """每次请求取得一个数据库连接，在该连接上设置行读取形式及关联约束。"""
        db = sqlite3.connect(self.database, timeout=15)
        db.row_factory = sqlite3.Row
        db.execute("PRAGMA foreign_keys=ON")
        return db


def decode_photo(encoded, message):
    """将上传内容还原为图片字节，在入库前检查格式与大小限制。"""
    raw = base64.b64decode(encoded, validate=True)
    check(len(raw) <= 1_500_000 and raw.startswith(b"\xff\xd8") and raw.endswith(b"\xff\xd9"), message)
    return raw


def authenticated_user(db, auth):
    """根据会话查找当前有效用户，拒绝身份缺失或已失效的请求。"""
    check(auth.startswith("Bearer "), "请登录", 401)
    token = digest(auth[7:])
    session = db.execute(
        "SELECT user_id FROM sessions WHERE token=? AND expires>?", (token, now())
    ).fetchone()
    check(session, "登录已失效", 401)
    me = session[0]
    return me, token


def account_request(db, method, route, data, me, token):
    """处理用户资料和账号相关操作，按路由检查当前会话及输入。"""
    if route == ["logout"] and method == "POST":
        db.execute("DELETE FROM sessions WHERE token=?", (token,))
        return {"ok": True}
    if route == ["session", "refresh"] and method == "POST":
        name = db.execute("SELECT name FROM users WHERE id=?", (me,)).fetchone()[0]
        db.execute("DELETE FROM sessions WHERE token=?", (token,))
        return issue_session(db, me, name)
    if route == ["me"] and method == "GET":
        return dict(db.execute("SELECT id,name FROM users WHERE id=?", (me,)).fetchone())
    if route == ["me", "delete"] and method == "POST":
        user = db.execute("SELECT * FROM users WHERE id=?", (me,)).fetchone()
        check(
            hmac.compare_digest(
                password_hash(field(data, "password", 8, 128), user["salt"]), user["password"]
            ),
            "密码错误",
            403,
        )
        db.execute("DELETE FROM notices WHERE actor=? OR receiver=?", (me, me))
        db.execute("DELETE FROM comments WHERE actor=?", (me,))
        db.execute("DELETE FROM likes WHERE actor=?", (me,))
        db.execute("DELETE FROM friends WHERE sender=? OR receiver=?", (me, me))
        db.execute("DELETE FROM posts WHERE author=?", (me,))
        db.execute("DELETE FROM email_codes WHERE email=?", (user["login"],))
        db.execute("DELETE FROM users WHERE id=?", (me,))
        return {"ok": True}
    raise ApiError(404, "接口不存在")


def friend_request(db, method, data, me):
    """按当前好友关系处理申请、接受和解除等操作，使双方读取同一份关系状态。"""
    if method == "GET":
        rows = db.execute(
            "SELECT f.*,u.name FROM friends f JOIN users u ON u.id=CASE WHEN f.sender=? THEN f.receiver ELSE f.sender END WHERE (f.sender=? OR f.receiver=?) AND (f.status<>'BLOCKED' OR f.sender=?)",
            (me, me, me, me),
        )
        return {"items": [dict(row) for row in rows]}
    if method == "POST":
        peer = field(data, "id", 16, 16)
        action = field(data, "action", 1, 20)
        check(
            peer != me and db.execute("SELECT 1 FROM users WHERE id=?", (peer,)).fetchone(), "找不到好友", 404
        )
        if action == "request":
            check(not blocked(db, me, peer), "无法发送申请", 403)
            if not db.execute(
                "SELECT 1 FROM friends WHERE (sender=? AND receiver=?) OR (sender=? AND receiver=?)",
                (me, peer, peer, me),
            ).fetchone():
                db.execute("INSERT INTO friends VALUES(?,?,'PENDING')", (me, peer))
                notify(db, peer, me, "FRIEND_REQUEST")
        elif action == "accept":
            updated = db.execute(
                "UPDATE friends SET status='ACCEPTED' WHERE sender=? AND receiver=? AND status='PENDING'",
                (peer, me),
            ).rowcount
            if updated:
                notify(db, peer, me, "FRIEND_ACCEPTED")
        elif action in ("block", "remove", "reject"):
            db.execute(
                "DELETE FROM members WHERE (person=? AND album IN (SELECT id FROM albums WHERE owner=?)) "
                "OR (person=? AND album IN (SELECT id FROM albums WHERE owner=?))",
                (me, peer, peer, me),
            )
            db.execute(
                "DELETE FROM friends WHERE status<>'BLOCKED' AND ((sender=? AND receiver=?) OR (sender=? AND receiver=?))",
                (me, peer, peer, me),
            )
            if action == "block":
                db.execute("INSERT OR IGNORE INTO friends VALUES(?,?,'BLOCKED')", (me, peer))
        elif action == "unblock":
            db.execute("DELETE FROM friends WHERE sender=? AND receiver=? AND status='BLOCKED'", (me, peer))
        else:
            raise ApiError(400, "无效操作")
        return {"ok": True}
    raise ApiError(404, "接口不存在")


def post_request(db, method, route, query, data, me):
    """先检查动态的可见范围，再分派列表、详情、发布和互动操作。"""
    if route == ["posts"] and method == "GET":
        scope = query.get("scope", ["all"])[0]
        before = int(query.get("before", ["9223372036854775807"])[0])
        rows = db.execute("SELECT * FROM posts WHERE id<? ORDER BY id DESC", (before,))
        items = []
        for row in rows:
            allowed = (
                row["author"] == me
                if scope == "mine"
                else row["author"] != me and accepted(db, me, row["author"])
                if scope == "friend"
                else row["visibility"] != "PRIVATE"
            )
            if allowed and visible(db, row, me):
                items.append(view_post(db, row, me))
            if len(items) == 30:
                break
        return {"items": items}
    if route == ["posts"] and method == "POST":
        body = field(data, "body", 0, 2000)
        visibility = field(data, "visibility", 1, 20)
        key = field(data, "key", 1, 80)
        check(visibility in ("PUBLIC", "FRIENDS", "PRIVATE"), "无效范围")
        images = data.get("photos", [])
        check(isinstance(images, list) and len(images) <= 9 and (body or images), "请选择照片或填写文字")
        old = db.execute("SELECT id FROM posts WHERE author=? AND local_key=?", (me, key)).fetchone()
        if old:
            return {"id": old[0]}
        pid = db.execute(
            "INSERT INTO posts(author,body,visibility,created,local_key) VALUES(?,?,?,?,?)",
            (me, body, visibility, now(), key),
        ).lastrowid
        for position, encoded in enumerate(images):
            raw = decode_photo(encoded, "照片格式或大小不合法")
            db.execute("INSERT INTO images VALUES(?,?,?)", (pid, position, raw))
        return {"id": pid}
    if len(route) >= 2 and route[0] == "posts":
        pid = int(route[1])
        post = db.execute("SELECT * FROM posts WHERE id=?", (pid,)).fetchone()
        check(visible(db, post, me), "动态不可访问", 404)
        if len(route) == 2 and method == "DELETE":
            check(post["author"] == me, "只能删除自己的动态", 403)
            db.execute("DELETE FROM posts WHERE id=?", (pid,))
            return {"ok": True}
        if route[2:] == ["like"] and method == "POST":
            liked = data.get("liked")
            check(isinstance(liked, bool), "无效点赞状态")
            if liked:
                inserted = db.execute("INSERT OR IGNORE INTO likes VALUES(?,?)", (pid, me)).rowcount
                if inserted:
                    notify(db, post["author"], me, "LIKE", pid)
            else:
                db.execute("DELETE FROM likes WHERE post_id=? AND actor=?", (pid, me))
            return {"ok": True}
        if route[2:] == ["comments"]:
            if method == "GET":
                return {
                    "items": [
                        dict(row)
                        for row in db.execute(
                            "SELECT c.*,u.name FROM comments c JOIN users u ON u.id=c.actor WHERE c.post_id=? ORDER BY c.id LIMIT 100",
                            (pid,),
                        )
                    ]
                }
            if method == "POST":
                body = field(data, "body", 1, 500)
                db.execute(
                    "INSERT INTO comments(post_id,actor,body,created) VALUES(?,?,?,?)", (pid, me, body, now())
                )
                notify(db, post["author"], me, "COMMENT", pid)
                return {"ok": True}
        if len(route) == 4 and route[2] == "photo" and method == "GET":
            image = db.execute(
                "SELECT jpeg FROM images WHERE post_id=? AND position=?", (pid, int(route[3]))
            ).fetchone()
            check(image, "照片不存在", 404)
            return image[0]
    raise ApiError(404, "接口不存在")


def notification_request(db, method, me):
    """按当前账号查询或标记通知，更新范围只覆盖收件人自己的记录。"""
    if method == "GET":
        return {
            "items": [
                dict(row)
                for row in db.execute(
                    "SELECT n.*,u.name FROM notices n JOIN users u ON u.id=n.actor WHERE n.receiver=? ORDER BY n.id DESC LIMIT 100",
                    (me,),
                )
            ]
        }
    if method == "POST":
        db.execute("UPDATE notices SET read=1 WHERE receiver=?", (me,))
        return {"ok": True}
    raise ApiError(404, "接口不存在")


class Handler(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"

    def setup(self):
        """在服务开始受理请求前检查 SQLite 表、索引和已有数据库的升级步骤。"""
        super().setup()
        self.connection.settimeout(30)

    def log_message(self, fmt, *args):
        """覆盖 HTTP 服务器的默认访问日志行为，避免把带有用户输入的路径逐条打到控制台。"""
        pass

    def do_GET(self):
        """将只读 HTTP 请求交给统一的参数解析与路由方法。"""
        self.handle_request("GET")

    def do_POST(self):
        """把带请求体的提交操作分派给共用请求入口，后面再按具体路径解析内容。"""
        self.handle_request("POST")

    def do_DELETE(self):
        """将删除动作交给共用请求入口，具体资源由路径和当前会话确定。"""
        self.handle_request("DELETE")

    def handle_request(self, method):
        """读出 URL、查询参数和请求正文，交给路由处理，再把异常翻译成客户端约定的响应。"""
        try:
            if self.headers.get("Transfer-Encoding") is not None:
                self.close_connection = True
                raise ApiError(400, "请提供请求体长度")
            parts = urlsplit(self.path)
            route = parts.path.strip("/").split("/")
            data = {}
            if method in ("POST", "DELETE"):
                length = int(self.headers.get("Content-Length", "0"))
                check(0 <= length <= 12_000_000, "请求太大", 413)
                data = json.loads(self.rfile.read(length) or b"{}")
                check(isinstance(data, dict), "无效请求")
            with closing(self.server.connect()) as db, db:
                if method != "GET":
                    db.execute("BEGIN IMMEDIATE")
                result = self.route(db, method, route, parse_qs(parts.query), data)
            if isinstance(result, bytes):
                self.send_response(200)
                self.send_header("Content-Type", "image/jpeg")
                self.send_header("Cache-Control", "no-store")
                self.send_header("Content-Length", str(len(result)))
                self.end_headers()
                self.wfile.write(result)
            else:
                self.reply(200, result)
        except ApiError as error:
            if error.status == 413:
                self.close_connection = True
            self.reply(error.status, {"error": error.message})
        except (ValueError, TypeError, KeyError, sqlite3.IntegrityError):
            self.reply(400, {"error": "请求或数据格式不合法"})
        except Exception:
            self.reply(500, {"error": "服务暂时不可用"})

    def reply(self, status, result):
        """把处理结果序列化为响应正文，同时设置对应的 HTTP 状态、类型和长度。"""
        payload = json.dumps(result, ensure_ascii=False).encode()
        self.send_response(status)
        self.send_header("Content-Type", "application/json; charset=utf-8")
        self.send_header("Cache-Control", "no-store")
        self.send_header("Content-Length", str(len(payload)))
        self.end_headers()
        self.wfile.write(payload)

    def route(self, db, method, route, query, data):
        """根据路径和 HTTP 方法区分公开入口和需要会话的操作，再按业务模块分发。"""
        check(route[:1] == ["v1"], "接口不存在", 404)
        route = route[1:]
        if route == ["health"] and method == "GET":
            return {"ok": True}
        if route == ["auth", "capabilities"] and method == "GET":
            return {"email_codes": self.server.mailer is not None}
        if method == "POST" and route in (
            ["register"],
            ["login"],
            ["auth", "email-code"],
            ["auth", "email-login"],
            ["auth", "reset-password"],
        ):
            return self.authenticate(db, route, data)

        me, token = authenticated_user(db, self.headers.get("Authorization", ""))
        if route[:1] == ["albums"]:
            return album_request(db, method, route[1:], data, me)
        if route == ["friends"]:
            return friend_request(db, method, data, me)
        if route[:1] == ["posts"]:
            return post_request(db, method, route, query, data, me)
        if route == ["notifications"]:
            return notification_request(db, method, me)
        return account_request(db, method, route, data, me, token)

    def authenticate(self, db, route, data):
        """处理注册、登录及找回凭据的入口，验证成功后才生成对应账号的会话。"""
        self.server.allow_auth(self.client_address[0])
        if route == ["auth", "email-code"]:
            return self.server.issue_code(db, email_address(data), field(data, "purpose", 1, 12))
        if route in (["auth", "email-login"], ["auth", "reset-password"]):
            address = email_address(data)
            purpose = "login" if route[-1] == "email-login" else "reset"
            self.server.consume_code(db, address, purpose, field(data, "code", 6, 6))
            account = db.execute(
                "SELECT u.id,u.name FROM users u JOIN verified_emails e ON u.id=e.user_id WHERE e.email=?",
                (address,),
            ).fetchone()
            check(account, "邮箱未验证", 400)
            if purpose == "login":
                return issue_session(db, account["id"], account["name"])
            salt = secrets.token_hex(16)
            password = field(data, "password", 8, 128)
            db.execute(
                "UPDATE users SET salt=?,password=? WHERE id=?",
                (salt, password_hash(password, salt), account["id"]),
            )
            db.execute("DELETE FROM sessions WHERE user_id=?", (account["id"],))
            return {"ok": True}
        if route in (["register"], ["login"]):
            login = field(data, "login", 3, 120).lower()
            password = field(data, "password", 8, 128)
            if route == ["register"]:
                check(re.fullmatch(r"[a-z0-9._@+-]+", login), "账号格式不合法")
                name = field(data, "name", 1, 40)
                salt = secrets.token_hex(16)
                uid = secrets.token_hex(8)
                check(
                    not db.execute("SELECT 1 FROM users WHERE login=?", (login,)).fetchone(),
                    "账号已注册",
                    409,
                )
                verified = "@" in login and self.server.mailer is not None
                if verified:
                    self.server.consume_code(db, email_address(data), "register", field(data, "code", 6, 6))
                db.execute(
                    "INSERT INTO users VALUES(?,?,?,?,?)",
                    (uid, login, name, salt, password_hash(password, salt)),
                )
                if verified:
                    db.execute("INSERT INTO verified_emails VALUES(?,?)", (uid, login))
            else:
                user = db.execute("SELECT * FROM users WHERE login=?", (login,)).fetchone()
                matched = password_hash(password, user["salt"] if user else "00" * 16)
                check(user and hmac.compare_digest(matched, user["password"]), "账号或密码错误", 401)
                uid = user["id"]
                name = user["name"]
            return issue_session(db, uid, name)


def main():
    """解析服务地址、端口和数据库文件参数，创建 HTTP 服务器后进入请求循环。"""
    parser = argparse.ArgumentParser()
    parser.add_argument("--host", default="127.0.0.1")
    parser.add_argument("--port", type=int, default=8765)
    parser.add_argument("--db", default="community.sqlite3")
    args = parser.parse_args()
    print(f"MemoFrame service listening on {args.host}:{args.port}", flush=True)
    Service(
        (args.host, args.port), args.db, smtp_mailer(), os.environ.get("MEMOFRAME_OTP_SECRET")
    ).serve_forever()


if __name__ == "__main__":
    main()
