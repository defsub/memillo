// Copyright 2026 defsub
// SPDX-License-Identifier: AGPL-3.0-or-later

// Package syncer applies changes and reports what changed since. Every write to
// notes goes through here, whether an app's or a script's. The rules are in
// docs/design/sync.md.
package syncer

import (
	"context"
	"database/sql"
	"errors"
	"sync"
	"time"

	"memillo.app/server/internal/store"
)

type Syncer struct {
	store *store.Store
	// Now is the time in milliseconds; tests change it.
	Now func() int64

	mu      sync.Mutex
	changed chan struct{} // closed at the next change
}

func New(s *store.Store) *Syncer {
	return &Syncer{
		store:   s,
		Now:     func() int64 { return time.Now().UnixMilli() },
		changed: make(chan struct{}),
	}
}

// Changed returns a channel that is closed at the next change. Get it before
// looking for changes, so that none falls in between.
func (s *Syncer) Changed() <-chan struct{} {
	s.mu.Lock()
	defer s.mu.Unlock()
	return s.changed
}

func (s *Syncer) notify() {
	s.mu.Lock()
	defer s.mu.Unlock()
	close(s.changed)
	s.changed = make(chan struct{})
}

// tx is one write transaction. The first database error stays in err, and
// after it nothing more is done; the caller then rolls everything back.
type tx struct {
	*sql.Tx
	user    string
	now     int64
	rev     int64           // 0 until something changes
	touched map[string]bool // notes to index for search again
	err     error

	restored bool // the changes were made to a later state of the database than this
}

// write runs f in a transaction and commits unless f returns false.
func (s *Syncer) write(ctx context.Context, user string, f func(t *tx) bool) error {
	db, err := s.store.Write.BeginTx(ctx, nil)
	if err != nil {
		return err
	}
	defer db.Rollback()
	t := &tx{Tx: db, user: user, now: s.Now(), touched: map[string]bool{}}
	keep := f(t)
	t.index()
	if t.err != nil || !keep {
		return t.err
	}
	if err := db.Commit(); err != nil {
		return err
	}
	if t.rev != 0 {
		s.notify()
	}
	return nil
}

func (t *tx) exec(query string, args ...any) int64 {
	if t.err != nil {
		return 0
	}
	res, err := t.Exec(query, args...)
	if err != nil {
		t.err = err
		return 0
	}
	n, err := res.RowsAffected()
	if err != nil {
		t.err = err
	}
	return n
}

// get reads one row, and reports whether there was one.
func (t *tx) get(dest []any, query string, args ...any) bool {
	if t.err != nil {
		return false
	}
	err := t.QueryRow(query, args...).Scan(dest...)
	if errors.Is(err, sql.ErrNoRows) {
		return false
	}
	t.err = err
	return err == nil
}

func (t *tx) strings(query string, args ...any) []string {
	if t.err != nil {
		return nil
	}
	rows, err := t.Query(query, args...)
	if err != nil {
		t.err = err
		return nil
	}
	defer rows.Close()
	var all []string
	for rows.Next() {
		var s string
		if t.err = rows.Scan(&s); t.err != nil {
			return nil
		}
		all = append(all, s)
	}
	t.err = rows.Err()
	return all
}

// next is the rev for every row this transaction changes.
func (t *tx) next() int64 {
	if t.rev == 0 {
		t.get([]any{&t.rev}, "UPDATE meta SET rev = rev + 1 RETURNING rev")
	}
	return t.rev
}

// index brings the search table up to date with the notes that changed.
func (t *tx) index() {
	for id := range t.touched {
		t.exec("DELETE FROM search WHERE rowid = (SELECT n FROM note WHERE id = ?)", id)
		t.exec(`INSERT INTO search (rowid, title, body, items)
			SELECT n, title, body, coalesce(
				(SELECT group_concat(text, char(10)) FROM item WHERE note = note.id AND deleted = 0), '')
			FROM note WHERE id = ? AND deleted = 0`, id)
	}
}
