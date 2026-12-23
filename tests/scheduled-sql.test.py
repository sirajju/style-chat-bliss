"""Reduced SQLite smoke test of the exact scheduling SQL; not a Go or crypto test."""
from pathlib import Path
import re
import sqlite3
import unittest

SOURCE = (Path(__file__).resolve().parents[1] / "backend/scheduled.go").read_text()
SQL = re.findall(r'`([\s\S]*?)`', SOURCE)
def statement(prefix):
    candidates = [q.strip() for q in SQL if q.strip().startswith(prefix)]
    assert len(candidates) == 1, (prefix, candidates)
    return candidates[0]

class ScheduleSQL(unittest.TestCase):
    def setUp(self):
        self.db = sqlite3.connect(":memory:", isolation_level=None)
        self.db.executescript("""
PRAGMA foreign_keys=ON;
CREATE TABLE users(id TEXT PRIMARY KEY);
CREATE TABLE chats(id TEXT PRIMARY KEY,a TEXT,b TEXT);
CREATE TABLE groups_meta(chat_id TEXT);
CREATE TABLE user_blocks(blocker TEXT,blocked TEXT);
CREATE TABLE participants(chat_id TEXT,user_id TEXT);
CREATE TABLE user_devices(id TEXT,user_id TEXT,revoked INTEGER,backup INTEGER);
CREATE TABLE messages(id INTEGER PRIMARY KEY,chat_id TEXT,sender_id TEXT,body TEXT,created INTEGER,e2ee TEXT);
CREATE TABLE chat_e2ee(chat_id TEXT PRIMARY KEY,since INTEGER);
INSERT INTO users VALUES('a'),('b'),('c');
INSERT INTO chats VALUES('ab','a','b');
INSERT INTO participants VALUES('ab','a'),('ab','b');
INSERT INTO user_devices VALUES('a1','a',0,0),('b1','b',0,0),('backup','a',0,1);
""")
        self.db.executescript(statement("CREATE TABLE IF NOT EXISTS scheduled_messages"))
        self.db.execute(statement("INSERT INTO scheduled_messages"), ("a","test","ab",200,"ciphertext",100))

    def tearDown(self): self.db.close()

    def test_authorization_and_device_counts(self):
        q=statement("SELECT EXISTS(SELECT 1 FROM chats c\n")
        self.assertEqual(self.db.execute(q,("ab","a","a")).fetchone(), (1,))
        self.assertEqual(self.db.execute(q,("ab","c","c")).fetchone(), (0,))
        q=statement("SELECT COUNT(*),COUNT(DISTINCT")
        self.assertEqual(self.db.execute(q,("ab",)).fetchone(),(3,2))
        self.db.execute("UPDATE user_devices SET revoked=1 WHERE id='b1'")
        self.assertEqual(self.db.execute(q,("ab",)).fetchone(),(2,1))

    def test_due_and_review_no_message(self):
        select=statement("SELECT owner,id FROM scheduled_messages WHERE state")
        self.assertEqual(self.db.execute(select,(199,)).fetchall(),[])
        self.assertEqual(self.db.execute(select,(200,)).fetchall(),[("a","test")])
        self.db.execute(statement("UPDATE scheduled_messages SET state='review'"),("DEVICE_REVIEW",200,"a","test"))
        self.assertEqual(self.db.execute(select,(201,)).fetchall(),[])
        self.assertEqual(self.db.execute("SELECT state,envelope FROM scheduled_messages").fetchone(),("review","ciphertext"))
        self.assertEqual(self.db.execute("SELECT COUNT(*) FROM messages").fetchone(),(0,))

    def test_transaction_rollback_and_terminal_ciphertext_removal(self):
        insert=statement("INSERT INTO messages(chat_id")
        transition=statement("UPDATE scheduled_messages SET state='sent'")
        self.db.execute("BEGIN")
        mid=self.db.execute(insert,("ab","a",200,"ciphertext")).lastrowid
        self.db.execute(transition,(mid,200,"a","test"))
        self.db.rollback()
        self.assertEqual(self.db.execute("SELECT state FROM scheduled_messages").fetchone(),("pending",))
        self.assertEqual(self.db.execute("SELECT COUNT(*) FROM messages").fetchone(),(0,))
        self.db.execute("BEGIN")
        mid=self.db.execute(insert,("ab","a",200,"ciphertext")).lastrowid
        self.db.execute(transition,(mid,200,"a","test"))
        self.db.commit()
        self.assertEqual(self.db.execute("SELECT state,envelope,message_id FROM scheduled_messages").fetchone(),("sent",None,mid))
        self.assertEqual(self.db.execute("SELECT body,e2ee FROM messages").fetchone(),("","ciphertext"))
        select=statement("SELECT owner,id FROM scheduled_messages WHERE state")
        self.assertEqual(self.db.execute(select,(300,)).fetchall(),[])

if __name__ == "__main__":
    unittest.main()
