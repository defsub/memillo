// Copyright 2026 defsub
// SPDX-License-Identifier: AGPL-3.0-or-later

// Package backup copies the database while the server runs.
package backup

import (
	"context"
	"database/sql"
	"fmt"
	"log/slog"
	"net/url"
	"os"
	"path/filepath"
	"slices"
	"time"

	"memillo.app/server/internal/store"
)

// To writes a copy of the database to a new file.
func To(ctx context.Context, s *store.Store, path string) error {
	path, err := filepath.Abs(path)
	if err != nil {
		return err
	}
	if _, err := os.Lstat(path); err == nil {
		return fmt.Errorf("%s is already there", path)
	}
	tmp := path + ".part"
	os.Remove(tmp)
	// SQLite fills an empty file; made here, only this user can read it.
	f, err := os.OpenFile(tmp, os.O_CREATE|os.O_EXCL|os.O_RDWR, 0o600)
	if err != nil {
		return err
	}
	f.Close()
	defer os.Remove(tmp)
	if err := s.CopyTo(ctx, tmp); err != nil {
		return err
	}

	db, err := sql.Open("sqlite", "file:"+(&url.URL{Path: tmp}).EscapedPath())
	if err != nil {
		return err
	}
	defer db.Close()
	db.SetMaxOpenConns(1)
	var fine string
	if err := db.QueryRowContext(ctx, "PRAGMA quick_check").Scan(&fine); err != nil {
		return err
	} else if fine != "ok" {
		return fmt.Errorf("the copy is damaged: %s", fine)
	}
	// Whoever opens this copy gives it an epoch of its own, so that the apps
	// notice that the server went back in time.
	if _, err := db.ExecContext(ctx, "UPDATE meta SET epoch = ''"); err != nil {
		return err
	}
	if err := db.Close(); err != nil {
		return err
	}
	if f, err = os.Open(tmp); err != nil {
		return err
	}
	err = f.Sync()
	f.Close()
	if err != nil {
		return err
	}
	return os.Rename(tmp, path)
}

const pattern = "memillo-????-??-??.db"

// Daily makes today's backup if there is none, and deletes the oldest beyond keep.
func Daily(ctx context.Context, s *store.Store, dir string, keep int, now time.Time) error {
	if err := os.MkdirAll(dir, 0o700); err != nil {
		return err
	}
	today := filepath.Join(dir, "memillo-"+now.Format(time.DateOnly)+".db")
	if _, err := os.Stat(today); err == nil {
		return nil
	}
	if err := To(ctx, s, today); err != nil {
		return err
	}
	slog.Info("backup made", "file", today)
	old, err := filepath.Glob(filepath.Join(dir, pattern))
	if err != nil {
		return err
	}
	slices.Sort(old)
	for len(old) > keep {
		if err := os.Remove(old[0]); err != nil {
			return err
		}
		old = old[1:]
	}
	return nil
}

// Run makes a backup at the start if today has none, then one each night at three.
func Run(ctx context.Context, s *store.Store, dir string, keep int) {
	for {
		now := time.Now()
		if err := Daily(ctx, s, dir, keep, now); err != nil && ctx.Err() == nil {
			slog.Error("backup failed", "error", err)
		}
		next := time.Date(now.Year(), now.Month(), now.Day(), 3, 0, 0, 0, time.Local)
		if !next.After(now) {
			next = time.Date(now.Year(), now.Month(), now.Day()+1, 3, 0, 0, 0, time.Local)
		}
		// Waking up each hour copes with a computer that sleeps.
		for time.Now().Before(next) {
			select {
			case <-ctx.Done():
				return
			case <-time.After(min(time.Hour, time.Until(next)+time.Second)):
			}
		}
	}
}
