"""Refugio Relay — almacenamiento SQLite (solo cifrado opaco en disco).

Ninguna tabla almacena información de usuario: colas y blobs se identifican con
aleatorios de 32 bytes; los cuerpos son bytes cifrados por el cliente.
"""

import base64
import os
import secrets
import sqlite3
import time

DEFAULT_TTL = 14 * 24 * 3600
MAX_TTL = 30 * 24 * 3600
MAX_MSG = 256 * 1024
MAX_BLOB = 64 * 1024 * 1024
MAX_QUEUE_DEPTH = 1000
MAX_BLOB_CHUNK = 256 * 1024

_SCHEMA = """
CREATE TABLE IF NOT EXISTS queues (
    qid BLOB PRIMARY KEY, wtok BLOB NOT NULL, rtok BLOB NOT NULL,
    created INTEGER NOT NULL, expires INTEGER NOT NULL
);
CREATE TABLE IF NOT EXISTS msgs (
    id TEXT PRIMARY KEY, qid BLOB NOT NULL, body BLOB NOT NULL,
    created INTEGER NOT NULL
);
CREATE INDEX IF NOT EXISTS msgs_qid ON msgs(qid);
CREATE TABLE IF NOT EXISTS blobs (
    bid BLOB PRIMARY KEY, btok BLOB NOT NULL,
    created INTEGER NOT NULL, expires INTEGER NOT NULL
);
CREATE TABLE IF NOT EXISTS blob_chunks (
    bid BLOB NOT NULL, idx INTEGER NOT NULL, final INTEGER NOT NULL,
    data BLOB NOT NULL, PRIMARY KEY (bid, idx)
);
"""


def b64(data: bytes) -> str:
    return base64.b64encode(data).decode("ascii")


def unb64(token: str) -> bytes:
    return base64.b64decode(token, validate=True)


class Storage:
    """Acceso a datos con reloj inyectable (para pruebas de caducidad)."""

    def __init__(self, path: str = ":memory:", clock=time.time):
        self.clock = clock
        self.db = sqlite3.connect(path, check_same_thread=False)
        self.db.execute("PRAGMA journal_mode=WAL")
        self.db.execute("PRAGMA synchronous=NORMAL")
        self.db.executescript(_SCHEMA)
        self.db.commit()

    def close(self):
        self.db.close()

    # -- colas -------------------------------------------------------------

    def new_queue(self, ttl: int):
        ttl = max(60, min(int(ttl), MAX_TTL))
        qid, wtok, rtok = (secrets.token_bytes(32) for _ in range(3))
        now = int(self.clock())
        self.db.execute(
            "INSERT INTO queues(qid, wtok, rtok, created, expires) VALUES (?,?,?,?,?)",
            (qid, wtok, rtok, now, now + ttl),
        )
        self.db.commit()
        return qid, wtok, rtok

    def _queue(self, qid: bytes):
        row = self.db.execute(
            "SELECT wtok, rtok, expires FROM queues WHERE qid=?", (qid,)
        ).fetchone()
        return row

    def check_wtok(self, qid: bytes, wtok: bytes) -> bool:
        row = self._queue(qid)
        return bool(row) and secrets.compare_digest(row[0], wtok) and row[2] > self.clock()

    def check_rtok(self, qid: bytes, rtok: bytes) -> bool:
        row = self._queue(qid)
        return bool(row) and secrets.compare_digest(row[1], rtok) and row[2] > self.clock()

    def queue_ttl(self, qid: bytes) -> int:
        row = self._queue(qid)
        return max(0, int(row[2] - self.clock())) if row else 0

    def rotate_tokens(self, qid: bytes, rtok: bytes):
        if not self.check_rtok(qid, rtok):
            return None
        nwtok, nrtok = secrets.token_bytes(32), secrets.token_bytes(32)
        self.db.execute("UPDATE queues SET wtok=?, rtok=? WHERE qid=?",
                        (nwtok, nrtok, qid))
        self.db.commit()
        return nwtok, nrtok

    def delete_queue(self, qid: bytes, rtok: bytes) -> bool:
        if not self.check_rtok(qid, rtok):
            return False
        self.db.execute("DELETE FROM msgs WHERE qid=?", (qid,))
        self.db.execute("DELETE FROM queues WHERE qid=?", (qid,))
        self.db.commit()
        return True

    def add_msg(self, qid: bytes, body: bytes) -> str:
        depth = self.db.execute("SELECT COUNT(*) FROM msgs WHERE qid=?", (qid,)).fetchone()[0]
        if depth >= MAX_QUEUE_DEPTH:
            raise OverflowError("cola llena")
        msgid = secrets.token_bytes(16).hex()
        self.db.execute("INSERT INTO msgs(id, qid, body, created) VALUES (?,?,?,?)",
                        (msgid, qid, body, int(self.clock())))
        self.db.commit()
        return msgid

    def pull_msgs(self, qid: bytes, limit: int):
        rows = self.db.execute(
            "SELECT id, body FROM msgs WHERE qid=? ORDER BY created, id LIMIT ?",
            (qid, max(1, min(int(limit), 100))),
        ).fetchall()
        return [(r[0], r[1]) for r in rows]

    def del_msgs(self, qid: bytes, msgids) -> int:
        n = 0
        for mid in msgids:
            cur = self.db.execute("DELETE FROM msgs WHERE id=? AND qid=?", (mid, qid))
            n += cur.rowcount
        self.db.commit()
        return n

    def count_msgs(self, qid: bytes) -> int:
        return self.db.execute("SELECT COUNT(*) FROM msgs WHERE qid=?", (qid,)).fetchone()[0]

    # -- blobs -------------------------------------------------------------

    def new_blob(self, ttl: int):
        ttl = max(60, min(int(ttl), MAX_TTL))
        bid, btok = secrets.token_bytes(32), secrets.token_bytes(32)
        now = int(self.clock())
        self.db.execute("INSERT INTO blobs(bid, btok, created, expires) VALUES (?,?,?,?)",
                        (bid, btok, now, now + ttl))
        self.db.commit()
        return bid, btok

    def check_btok(self, bid: bytes, btok: bytes) -> bool:
        row = self.db.execute("SELECT btok, expires FROM blobs WHERE bid=?", (bid,)).fetchone()
        return bool(row) and secrets.compare_digest(row[0], btok) and row[1] > self.clock()

    def put_chunk(self, bid: bytes, idx: int, final: bool, data: bytes) -> bool:
        total = self.db.execute(
            "SELECT COALESCE(SUM(LENGTH(data)),0) FROM blob_chunks WHERE bid=?", (bid,)
        ).fetchone()[0]
        if total + len(data) > MAX_BLOB:
            return False
        self.db.execute(
            "INSERT OR REPLACE INTO blob_chunks(bid, idx, final, data) VALUES (?,?,?,?)",
            (bid, int(idx), 1 if final else 0, data),
        )
        self.db.commit()
        return True

    def get_chunk(self, bid: bytes, idx: int):
        row = self.db.execute(
            "SELECT data, final FROM blob_chunks WHERE bid=? AND idx=?", (bid, int(idx))
        ).fetchone()
        return (row[0], bool(row[1])) if row else None

    def delete_blob(self, bid: bytes, btok: bytes) -> bool:
        if not self.check_btok(bid, btok):
            return False
        self.db.execute("DELETE FROM blob_chunks WHERE bid=?", (bid,))
        self.db.execute("DELETE FROM blobs WHERE bid=?", (bid,))
        self.db.commit()
        return True

    # -- caducidad ---------------------------------------------------------

    def sweep(self) -> int:
        now = int(self.clock())
        expired = self.db.execute("SELECT qid FROM queues WHERE expires<=?", (now,)).fetchall()
        for (qid,) in expired:
            self.db.execute("DELETE FROM msgs WHERE qid=?", (qid,))
        self.db.execute("DELETE FROM queues WHERE expires<=?", (now,))
        eblobs = self.db.execute("SELECT bid FROM blobs WHERE expires<=?", (now,)).fetchall()
        for (bid,) in eblobs:
            self.db.execute("DELETE FROM blob_chunks WHERE bid=?", (bid,))
        self.db.execute("DELETE FROM blobs WHERE expires<=?", (now,))
        self.db.commit()
        return len(expired) + len(eblobs)
