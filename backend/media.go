package main

import (
	"bytes"
	"context"
	"crypto/rand"
	"crypto/sha256"
	"database/sql"
	"encoding/hex"
	"errors"
	"io"
	"io/fs"
	"log"
	"mime"
	"net/http"
	"os"
	"path/filepath"
	"strings"
	"sync"
	"time"
)

// Attachments live as files under the media directory, named by a random id,
// with type, size and checksum in the media table. Files are never inside the
// web root and are only served to chat members by the attachment handler.

const mediaSchema = `
CREATE TABLE IF NOT EXISTS media(id TEXT PRIMARY KEY, owner TEXT NOT NULL REFERENCES users(id), mime TEXT NOT NULL, size INTEGER NOT NULL, sha256 TEXT NOT NULL, created INTEGER NOT NULL);
CREATE INDEX IF NOT EXISTS media_by_owner ON media(owner);
`

// orphanAge protects a file that has been renamed into place but whose
// database transaction has not committed yet.
const orphanAge = time.Hour

var (
	errEmptyMedia = errors.New("empty media")
	errMediaRead  = errors.New("media read failed")
	sweepMu       sync.Mutex
)

type mediaFile struct {
	id, mime, sum string
	size          int64
}

func migrateMediaSchema(db *sql.DB) error {
	if _, err := db.Exec(mediaSchema); err != nil {
		return err
	}
	var n int
	if err := db.QueryRow(`SELECT COUNT(*) FROM pragma_table_info('message_attachments') WHERE name='media_id'`).Scan(&n); err != nil {
		return err
	}
	if n == 0 {
		if _, err := db.Exec(`ALTER TABLE message_attachments ADD COLUMN media_id TEXT REFERENCES media(id)`); err != nil {
			return err
		}
	}
	_, err := db.Exec(`CREATE INDEX IF NOT EXISTS attachments_by_media ON message_attachments(media_id)`)
	return err
}

func mediaDirFor(dbPath string) string {
	if d := os.Getenv("BLISS_MEDIA_DIR"); d != "" {
		return d
	}
	return filepath.Join(filepath.Dir(dbPath), "media")
}

func validMediaID(id string) bool {
	if len(id) != 32 {
		return false
	}
	_, err := hex.DecodeString(id)
	return err == nil && strings.ToLower(id) == id
}

func (s *server) mediaPath(id string) string {
	return filepath.Join(s.mediaDir, id[:2], id)
}

// sniffMIME trusts content first; the file extension only refines generic
// results (audio containers, office documents) and never overrides a match.
func sniffMIME(head []byte, name string) string {
	t, _, err := mime.ParseMediaType(http.DetectContentType(head))
	if err != nil {
		t = "application/octet-stream"
	}
	ext := strings.ToLower(filepath.Ext(name))
	refine := map[string]string{
		".m4a": "audio/mp4", ".aac": "audio/aac", ".opus": "audio/ogg", ".oga": "audio/ogg", ".ogg": "audio/ogg",
		".mov": "video/quicktime", ".heic": "image/heic", ".heif": "image/heif",
		".docx": "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
		".xlsx": "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
		".pptx": "application/vnd.openxmlformats-officedocument.presentationml.presentation",
	}
	switch t {
	case "application/octet-stream", "application/ogg", "application/zip", "video/mp4":
		if r, ok := refine[ext]; ok && (t != "video/mp4" || ext == ".m4a") {
			return r
		}
	}
	return t
}

// storeMedia streams r into a new file and returns its metadata. The caller
// owns the file and must remove it if the database transaction fails.
func (s *server) storeMedia(r io.Reader, name string) (mediaFile, error) {
	var m mediaFile
	if s.mediaDir == "" {
		return m, errors.New("media directory not configured")
	}
	tmpDir := filepath.Join(s.mediaDir, "tmp")
	if err := os.MkdirAll(tmpDir, 0o700); err != nil {
		return m, err
	}
	f, err := os.CreateTemp(tmpDir, "up-*")
	if err != nil {
		return m, err
	}
	tmp := f.Name()
	ok := false
	defer func() {
		if !ok {
			f.Close()
			os.Remove(tmp)
		}
	}()
	h := sha256.New()
	out := io.MultiWriter(f, h)
	head := make([]byte, 512)
	n, err := io.ReadFull(r, head)
	if err != nil && !errors.Is(err, io.ErrUnexpectedEOF) && !errors.Is(err, io.EOF) {
		return m, errors.Join(errMediaRead, err)
	}
	head = head[:n]
	if _, err := out.Write(head); err != nil {
		return m, err
	}
	rest, err := io.Copy(out, readerOnly{r})
	if err != nil {
		var re readError
		if errors.As(err, &re) {
			return m, errors.Join(errMediaRead, re.err)
		}
		return m, err
	}
	m.size = int64(n) + rest
	if m.size == 0 {
		return m, errEmptyMedia
	}
	if err := f.Sync(); err != nil {
		return m, err
	}
	if err := f.Close(); err != nil {
		return m, err
	}
	var raw [16]byte
	if _, err := rand.Read(raw[:]); err != nil {
		return m, err
	}
	m.id = hex.EncodeToString(raw[:])
	m.mime = sniffMIME(head, name)
	m.sum = hex.EncodeToString(h.Sum(nil))
	if err := os.MkdirAll(filepath.Join(s.mediaDir, m.id[:2]), 0o700); err != nil {
		return m, err
	}
	if err := os.Rename(tmp, s.mediaPath(m.id)); err != nil {
		return m, err
	}
	ok = true
	return m, nil
}

// readerOnly marks errors from the source so they can be told apart from
// disk errors (a client that sends too much or disconnects is not a 500).
type readerOnly struct{ r io.Reader }
type readError struct{ err error }

func (e readError) Error() string { return e.err.Error() }
func (r readerOnly) Read(p []byte) (int, error) {
	n, err := r.r.Read(p)
	if err != nil && err != io.EOF {
		return n, readError{err}
	}
	return n, err
}

func insertMedia(ctx context.Context, tx *sql.Tx, m mediaFile, owner string) error {
	_, err := tx.ExecContext(ctx, "INSERT INTO media(id,owner,mime,size,sha256,created) VALUES(?,?,?,?,?,?)", m.id, owner, m.mime, m.size, m.sum, time.Now().Unix())
	return err
}

// migrateMedia moves attachments still stored as BLOBs into media files, one
// at a time to bound memory, then vacuums so the old bytes leave the database.
func (s *server) migrateMedia(ctx context.Context) error {
	moved := 0
	for {
		var mid int64
		var name, owner string
		var data []byte
		err := s.db.QueryRowContext(ctx, `SELECT a.message_id,a.name,m.sender_id,a.data FROM message_attachments a JOIN messages m ON m.id=a.message_id WHERE a.media_id IS NULL AND length(a.data)>0 LIMIT 1`).Scan(&mid, &name, &owner, &data)
		if errors.Is(err, sql.ErrNoRows) {
			break
		}
		if err != nil {
			return err
		}
		m, err := s.storeMedia(bytes.NewReader(data), name)
		if err != nil {
			return err
		}
		tx, err := s.db.BeginTx(ctx, nil)
		if err == nil {
			err = insertMedia(ctx, tx, m, owner)
			if err == nil {
				_, err = tx.ExecContext(ctx, "UPDATE message_attachments SET media_id=?,data=X'' WHERE message_id=? AND media_id IS NULL", m.id, mid)
			}
			if err == nil {
				err = tx.Commit()
			} else {
				tx.Rollback()
			}
		}
		if err != nil {
			os.Remove(s.mediaPath(m.id))
			return err
		}
		moved++
	}
	if moved > 0 {
		log.Printf("moved %d attachments to %s", moved, s.mediaDir)
		// In WAL mode VACUUM lands in the -wal file; checkpoint so the main
		// file shrinks and the old attachment bytes are gone from disk now.
		if _, err := s.db.ExecContext(ctx, "VACUUM"); err != nil {
			log.Printf("vacuum after media migration: %v", err)
		} else if _, err := s.db.ExecContext(ctx, "PRAGMA wal_checkpoint(TRUNCATE)"); err != nil {
			log.Printf("checkpoint after media migration: %v", err)
		}
	}
	return nil
}

// unreferencedMedia matches media no attachment uses, as file or thumbnail.
// A pending thumbnail is kept for orphanAge while its upload is in flight.
const unreferencedMedia = "NOT EXISTS(SELECT 1 FROM message_attachments WHERE media_id=media.id OR thumb_id=media.id) AND NOT EXISTS(SELECT 1 FROM status_media WHERE media_id=media.id) AND (pending=0 OR created<?)"

// sweepMedia removes media no attachment references (deleted messages) and
// files left behind without a database row.
func (s *server) sweepMedia(ctx context.Context) {
	if s.mediaDir == "" {
		return
	}
	sweepMu.Lock()
	defer sweepMu.Unlock()
	rows, err := s.db.QueryContext(ctx, "SELECT id FROM media WHERE "+unreferencedMedia, time.Now().Add(-orphanAge).Unix())
	if err != nil {
		return
	}
	var ids []string
	for rows.Next() {
		var id string
		if rows.Scan(&id) == nil {
			ids = append(ids, id)
		}
	}
	rows.Close()
	for _, id := range ids {
		res, err := s.db.ExecContext(ctx, "DELETE FROM media WHERE id=? AND "+unreferencedMedia, id, time.Now().Add(-orphanAge).Unix())
		if err != nil {
			continue
		}
		if n, _ := res.RowsAffected(); n == 1 && validMediaID(id) {
			if err := os.Remove(s.mediaPath(id)); err != nil && !errors.Is(err, fs.ErrNotExist) {
				log.Printf("media sweep: %v", err)
			}
		}
	}
	cutoff := time.Now().Add(-orphanAge)
	_ = filepath.WalkDir(s.mediaDir, func(path string, d fs.DirEntry, err error) error {
		if err != nil || d.IsDir() {
			return nil
		}
		info, err := d.Info()
		if err != nil || info.ModTime().After(cutoff) {
			return nil
		}
		name := d.Name()
		if filepath.Base(filepath.Dir(path)) == "tmp" {
			os.Remove(path)
			return nil
		}
		if !validMediaID(name) || filepath.Base(filepath.Dir(path)) != name[:2] {
			return nil
		}
		var one int
		if s.db.QueryRowContext(ctx, "SELECT 1 FROM media WHERE id=?", name).Scan(&one) == sql.ErrNoRows {
			os.Remove(path)
		}
		return nil
	})
}
