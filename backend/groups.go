package main

import (
	"database/sql"
	"net/http"
	"strings"
)

// Existing direct conversations keep their identifiers and foreign keys.
// A null pair denotes a group. Direct-only features continue to match a or b.
func groupSchema(db *sql.DB) error {
	var required int
	if err := db.QueryRow(`SELECT "notnull" FROM pragma_table_info('chats') WHERE name='a'`).Scan(&required); err != nil {
		return err
	}
	if required != 0 {
		if _, err := db.Exec("PRAGMA foreign_keys=OFF"); err != nil {
			return err
		}
		tx, err := db.Begin()
		if err == nil {
			_, err = tx.Exec(`CREATE TABLE chats_new(id TEXT PRIMARY KEY,a TEXT REFERENCES users(id),b TEXT REFERENCES users(id),UNIQUE(a,b),CHECK((a IS NULL AND b IS NULL) OR (a IS NOT NULL AND b IS NOT NULL AND a<b)));
 INSERT INTO chats_new SELECT * FROM chats;
 DROP TABLE chats;
 ALTER TABLE chats_new RENAME TO chats;`)
			if err == nil {
				err = tx.Commit()
			} else {
				tx.Rollback()
			}
		}
		if _, e := db.Exec("PRAGMA foreign_keys=ON"); e != nil {
			return e
		}
		if err != nil {
			return err
		}
	}
	_, err := db.Exec(`
 CREATE TABLE IF NOT EXISTS groups_meta(chat_id TEXT PRIMARY KEY REFERENCES chats(id), name TEXT NOT NULL);
 CREATE TABLE IF NOT EXISTS group_members(chat_id TEXT REFERENCES groups_meta(chat_id), user_id TEXT REFERENCES users(id), admin INTEGER NOT NULL DEFAULT 0, PRIMARY KEY(chat_id,user_id));
 CREATE INDEX IF NOT EXISTS groups_by_user ON group_members(user_id,chat_id);
 CREATE VIEW IF NOT EXISTS participants AS SELECT id AS chat_id,a AS user_id FROM chats WHERE a IS NOT NULL UNION ALL SELECT id,b FROM chats WHERE b IS NOT NULL UNION ALL SELECT chat_id,user_id FROM group_members;
 CREATE TRIGGER IF NOT EXISTS require_membership BEFORE INSERT ON messages WHEN NOT EXISTS(SELECT 1 FROM participants WHERE chat_id=NEW.chat_id AND user_id=NEW.sender_id) BEGIN SELECT RAISE(ABORT,'not a participant'); END;
 `)
	return err
}

func (s *server) group(w http.ResponseWriter, r *http.Request, u user) {
	id := r.PathValue("chat")
	if r.Method == "GET" {
		rows, err := s.db.Query(`SELECT m.user_id,u.name,m.admin,COALESCE((SELECT version FROM profile_photos pp WHERE pp.user_id=m.user_id AND `+photoVisibleSQL("m.user_id")+`),'') FROM group_members m JOIN users u ON u.id=m.user_id WHERE m.chat_id=? AND EXISTS(SELECT 1 FROM group_members WHERE chat_id=? AND user_id=?) ORDER BY m.admin DESC,u.name`, u.ID, u.ID, id, id, u.ID)
		if err != nil {
			fail(w, 500, "GROUP_FAILED")
			return
		}
		defer rows.Close()
		var list []map[string]any
		for rows.Next() {
			var uid, name, photo string
			var admin bool
			if rows.Scan(&uid, &name, &admin, &photo) != nil {
				fail(w, 500, "GROUP_FAILED")
				return
			}
			list = append(list, map[string]any{"id": uid, "name": name, "admin": admin, "self": uid == u.ID, "avatar": photoPath(photo)})
		}
		if rows.Err() != nil {
			fail(w, 500, "GROUP_FAILED")
			return
		}
		if len(list) == 0 {
			fail(w, 404, "GROUP_NOT_FOUND")
			return
		}
		send(w, 200, list)
		return
	}
	var x struct {
		Name, Action, Target string
		Emails               []string
	}
	if !decode(w, r, &x) {
		return
	}
	x.Name = strings.TrimSpace(x.Name)
	tx, err := s.db.BeginTx(r.Context(), nil)
	if err != nil {
		fail(w, 500, "GROUP_FAILED")
		return
	}
	defer tx.Rollback()
	if id == "" {
		id = "group-" + token()
		if len(x.Name) == 0 || len(x.Name) > 120 {
			fail(w, 400, "INVALID_NAME")
			return
		}
		if _, err = tx.Exec("INSERT INTO chats(id) VALUES(?)", id); err == nil {
			_, err = tx.Exec("INSERT INTO groups_meta VALUES(?,?)", id, x.Name)
		}
		if err == nil {
			_, err = tx.Exec("INSERT INTO group_members VALUES(?,?,1)", id, u.ID)
		}
		if err != nil {
			fail(w, 500, "GROUP_FAILED")
			return
		}
		x.Action = "add"
	} else {
		var admin bool
		if tx.QueryRow("SELECT admin FROM group_members WHERE chat_id=? AND user_id=?", id, u.ID).Scan(&admin) != nil {
			fail(w, 404, "GROUP_NOT_FOUND")
			return
		}
		if x.Action == "leave" {
			x.Action = "remove"
			x.Target = u.ID
		} else if !admin {
			fail(w, 403, "ADMIN_REQUIRED")
			return
		}
	}
	switch x.Action {
	case "add":
		var count int
		if tx.QueryRow("SELECT COUNT(*) FROM group_members WHERE chat_id=?", id).Scan(&count) != nil || len(x.Emails) == 0 || len(x.Emails)+count > 100 {
			fail(w, 400, "CHECK_MEMBERS")
			return
		}
		for _, email := range x.Emails {
			var target string
			if tx.QueryRow("SELECT id FROM users WHERE email=? AND id NOT IN (SELECT user_id FROM account_status)", strings.ToLower(strings.TrimSpace(email))).Scan(&target) != nil {
				fail(w, 400, "CHECK_MEMBERS")
				return
			}
			if _, err = tx.Exec("INSERT INTO group_members VALUES(?,?,0)", id, target); err != nil {
				fail(w, 400, "CHECK_MEMBERS")
				return
			}
		}
	case "rename":
		if len(x.Name) == 0 || len(x.Name) > 120 {
			fail(w, 400, "INVALID_NAME")
			return
		}
		_, err = tx.Exec("UPDATE groups_meta SET name=? WHERE chat_id=?", x.Name, id)
	case "remove", "promote", "demote":
		var result sql.Result
		if x.Action == "remove" {
			result, err = tx.Exec("DELETE FROM group_members WHERE chat_id=? AND user_id=?", id, x.Target)
		} else {
			result, err = tx.Exec("UPDATE group_members SET admin=? WHERE chat_id=? AND user_id=?", x.Action == "promote", id, x.Target)
		}
		if err == nil {
			if n, _ := result.RowsAffected(); n == 0 {
				fail(w, 404, "MEMBER_NOT_FOUND")
				return
			}
		}
		var total, admins int
		if err == nil {
			err = tx.QueryRow("SELECT COUNT(*),COUNT(*) FILTER(WHERE admin=1) FROM group_members WHERE chat_id=?", id).Scan(&total, &admins)
		}
		if total > 0 && admins == 0 {
			fail(w, 409, "LAST_ADMIN")
			return
		}
	default:
		fail(w, 400, "INVALID_ACTION")
		return
	}
	if err != nil || tx.Commit() != nil {
		fail(w, 500, "GROUP_FAILED")
		return
	}
	if x.Action == "remove" {
		s.events.notify(x.Target)
	}
	s.notifyChat(r.Context(), id)
	send(w, 200, map[string]string{"id": id})
}
