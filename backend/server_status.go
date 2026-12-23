package main

import (
	"net/http"
	"runtime"
	"time"
)

var serverStartedAt = time.Now()

type serverStatusResponse struct {
	OK              bool   `json:"ok"`
	UptimeSeconds   int64  `json:"uptimeSeconds"`
	GoVersion       string `json:"goVersion"`
	Goroutines      int    `json:"goroutines"`
	AllocBytes      uint64 `json:"allocBytes"`
	SysBytes        uint64 `json:"sysBytes"`
	MediaUsedBytes  int64  `json:"mediaUsedBytes"`
	MediaQuotaBytes int64  `json:"mediaQuotaBytes"`
	StickerCount    int    `json:"stickerCount"`
	StickerQuota    int    `json:"stickerQuota"`
	PackCount       int    `json:"packCount"`
	PackQuota       int    `json:"packQuota"`
	VaultCount      int    `json:"vaultCount"`
	VaultQuota      int    `json:"vaultQuota"`
	TransferCount   int    `json:"transferCount"`
	TransferQuota   int    `json:"transferQuota"`
}

// serverStatus handles GET /server/status.
// Strictly read-only, authenticated, and scoped to the caller's own quotas plus
// general runtime health — exposes no secrets, filesystem paths, logs, or other users' data.
func (s *server) serverStatus(w http.ResponseWriter, r *http.Request, u user) {
	ctx := r.Context()
	ok := s.db.PingContext(ctx) == nil
	var mem runtime.MemStats
	runtime.ReadMemStats(&mem)

	var mediaUsed int64
	_ = s.db.QueryRowContext(ctx, "SELECT COALESCE(SUM(size),0) FROM media WHERE owner=?", u.ID).Scan(&mediaUsed)
	var stickerCount, packCount, vaultCount, transferCount int
	_ = s.db.QueryRowContext(ctx, "SELECT COUNT(*) FROM user_stickers WHERE user_id=?", u.ID).Scan(&stickerCount)
	_ = s.db.QueryRowContext(ctx, "SELECT COUNT(*) FROM sticker_packs WHERE user_id=?", u.ID).Scan(&packCount)
	_ = s.db.QueryRowContext(ctx, "SELECT COUNT(*) FROM vault_notes WHERE user_id=?", u.ID).Scan(&vaultCount)
	_ = s.db.QueryRowContext(ctx, "SELECT COUNT(*) FROM device_transfers WHERE user_id=? AND expires>?", u.ID, time.Now().Unix()).Scan(&transferCount)

	uptime := int64(time.Since(serverStartedAt).Seconds())
	if uptime < 0 {
		uptime = 0
	}
	send(w, 200, serverStatusResponse{
		OK:              ok,
		UptimeSeconds:   uptime,
		GoVersion:       runtime.Version(),
		Goroutines:      runtime.NumGoroutine(),
		AllocBytes:      mem.Alloc,
		SysBytes:        mem.Sys,
		MediaUsedBytes:  mediaUsed,
		MediaQuotaBytes: maxUserAttachments,
		StickerCount:    stickerCount,
		StickerQuota:    maxStickers,
		PackCount:       packCount,
		PackQuota:       maxStickerPacks,
		VaultCount:      vaultCount,
		VaultQuota:      maxVaultNotes,
		TransferCount:   transferCount,
		TransferQuota:   maxActiveTransfers,
	})
}
