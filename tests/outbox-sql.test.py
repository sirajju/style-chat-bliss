"""Reduced SQLite tests of the actual outbox ledger statements, not Go HTTP tests."""
from pathlib import Path
import re
import sqlite3
import unittest

SOURCE = (Path(__file__).resolve().parents[1] / "backend/outbox.go").read_text()
SCHEMA = re.search(r'const outboxSchema = `([\s\S]*?)`', SOURCE).group(1)
def statement(prefix):
    matches = [q for q in re.findall(r'"([^"\n]+)"', SOURCE) if q.startswith(prefix)]
    assert len(matches) == 1, (prefix, matches)
    return matches[0]

INSERT_MESSAGE = statement("INSERT INTO messages")
INSERT_SENT = statement("INSERT INTO outbox_outcomes(owner,operation,chat_id,state,message_id")
INSERT_CANCELLED = statement("INSERT INTO outbox_outcomes(owner,operation,chat_id,state,created")
LOOKUP = statement("SELECT chat_id,state,message_id,created FROM outbox_outcomes")

class OutboxSQL(unittest.TestCase):
    def setUp(self):
        self.db = sqlite3.connect(":memory:", isolation_level=None)
        self.db.executescript("""
PRAGMA foreign_keys=ON;
CREATE TABLE users(id TEXT PRIMARY KEY);
INSERT INTO users VALUES('a'),('b');
CREATE TABLE messages(id INTEGER PRIMARY KEY,chat_id TEXT,sender_id TEXT,body TEXT,created INTEGER,e2ee TEXT);
""")
        self.db.executescript(SCHEMA)

    def tearDown(self):
        self.db.close()

    def send(self, owner, operation, chat):
        self.db.execute("BEGIN")
        try:
            mid = self.db.execute(INSERT_MESSAGE,(chat,owner,100,"ciphertext")).lastrowid
            self.db.execute(INSERT_SENT,(owner,operation,chat,mid,100))
            self.db.commit()
            return mid
        except Exception:
            self.db.rollback()
            raise

    def test_ledger_and_message_insert_are_atomic_on_failure(self):
        self.db.execute("CREATE TRIGGER fail_outbox BEFORE INSERT ON outbox_outcomes BEGIN SELECT RAISE(ABORT,'failure'); END")
        with self.assertRaises(sqlite3.IntegrityError):
            self.send("a","id","ab")
        self.assertEqual(self.db.execute("SELECT COUNT(*) FROM messages").fetchone(),(0,))
        self.assertIsNone(self.db.execute(LOOKUP,("a","id")).fetchone())
        self.db.execute("DROP TRIGGER fail_outbox")
        mid=self.send("a","id","ab")
        self.assertEqual(self.db.execute(LOOKUP,("a","id")).fetchone(),("ab","sent",mid,100))
        with self.assertRaises(sqlite3.IntegrityError):
            self.send("a","id","ab")
        self.assertEqual(self.db.execute("SELECT COUNT(*) FROM messages").fetchone(),(1,))
        self.assertEqual(self.db.execute("SELECT body,e2ee FROM messages").fetchone(),("","ciphertext"))

    def test_cancel_barrier_and_owner_isolation(self):
        self.db.execute(INSERT_CANCELLED,("a","id","ab",100))
        self.assertEqual(self.db.execute(LOOKUP,("a","id")).fetchone(),("ab","cancelled",None,100))
        self.assertIsNone(self.db.execute(LOOKUP,("b","id")).fetchone())
        with self.assertRaises(sqlite3.IntegrityError):
            self.send("a","id","ab")
        self.assertEqual(self.db.execute("SELECT COUNT(*) FROM messages").fetchone(),(0,))
        self.send("b","id","ab")
        self.assertEqual(self.db.execute("SELECT COUNT(*) FROM messages").fetchone(),(1,))

    def test_tombstone_survives_message_deletion_without_content(self):
        mid=self.send("a","id","ab")
        self.db.execute("DELETE FROM messages WHERE id=?",(mid,))
        self.assertEqual(self.db.execute(LOOKUP,("a","id")).fetchone(),("ab","sent",mid,100))
        self.assertEqual({c[1] for c in self.db.execute("PRAGMA table_info(outbox_outcomes)")},
                         {"owner","operation","chat_id","state","message_id","created"})

if __name__ == "__main__":
    unittest.main()
