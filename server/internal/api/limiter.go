// Copyright 2026 defsub
// SPDX-License-Identifier: AGPL-3.0-or-later

package api

import (
	"sync"
	"time"
)

// limiter allows each key so many tries within a time.
type limiter struct {
	max int
	per time.Duration
	now func() time.Time

	mu   sync.Mutex
	keys map[string]*tries
}

type tries struct {
	n     int
	until time.Time
}

func newLimiter(max int, per time.Duration) *limiter {
	return &limiter{max: max, per: per, now: time.Now, keys: map[string]*tries{}}
}

func (l *limiter) allow(key string) bool {
	l.mu.Lock()
	defer l.mu.Unlock()
	t := l.keys[key]
	return t == nil || t.n < l.max || !l.now().Before(t.until)
}

func (l *limiter) count(key string) {
	l.mu.Lock()
	defer l.mu.Unlock()
	now := l.now()
	if len(l.keys) > 10_000 {
		for k, t := range l.keys {
			if !now.Before(t.until) {
				delete(l.keys, k)
			}
		}
	}
	t := l.keys[key]
	if t == nil || !now.Before(t.until) {
		t = &tries{until: now.Add(l.per)}
		l.keys[key] = t
	}
	t.n++
}

func (l *limiter) clear(key string) {
	l.mu.Lock()
	defer l.mu.Unlock()
	delete(l.keys, key)
}
