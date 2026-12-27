// Copyright 2026 defsub
// SPDX-License-Identifier: AGPL-3.0-or-later

package api_test

import (
	"bytes"
	"context"
	"encoding/json"
	"fmt"
	"math/rand/v2"
	"net/http"
	"net/http/httptest"
	"path/filepath"
	"slices"
	"strings"
	"sync"
	"testing"

	"memillo.app/server/internal/api"
	"memillo.app/server/internal/auth"
	"memillo.app/server/internal/position"
	"memillo.app/server/internal/store"
	"memillo.app/server/internal/syncer"
)

// The test that matters most: several people, each with several devices, edit
// at random, go offline, and lose requests and answers, while the server is
// restarted and cleaned. In the end every device must show the same, and no
// text that someone wrote, and nobody took out, may be missing.

type world struct {
	t    *testing.T
	path string

	mu      sync.Mutex
	store   *store.Store
	sync    *syncer.Syncer
	handler http.Handler
	clock   int64

	lines   int
	removed map[string]bool   // lines someone took out
	home    map[string]string // the note where the server put each line
	doomed  map[string]bool   // notes put in the trash or deleted
	items   map[string]string // accepted items and their notes
	dropped map[string]bool   // items someone deleted
	copies  int
	resets  int
}

func newWorld(t *testing.T, users ...string) *world {
	w := &world{t: t, path: filepath.Join(t.TempDir(), "memillo.db"), clock: 1_800_000_000_000,
		removed: map[string]bool{}, home: map[string]string{}, doomed: map[string]bool{},
		items: map[string]string{}, dropped: map[string]bool{}}
	w.open()
	t.Cleanup(func() { w.store.Close() })
	for _, u := range users {
		if err := auth.New(w.store).AddUser(context.Background(), u, "password of "+u); err != nil {
			t.Fatal(err)
		}
	}
	return w
}

func (w *world) open() {
	s, err := store.Open(w.path)
	if err != nil {
		w.t.Fatal(err)
	}
	w.store = s
	w.sync = syncer.New(s)
	w.sync.Now = func() int64 { return w.now() }
	w.handler = api.New(auth.New(s), w.sync).Handler()
}

func (w *world) now() int64 {
	w.mu.Lock()
	defer w.mu.Unlock()
	return w.clock
}

func (w *world) pass(ms int64) {
	w.mu.Lock()
	defer w.mu.Unlock()
	w.clock += ms
}

func (w *world) call(token, method, path string, in, out any) int {
	w.t.Helper()
	b, _ := json.Marshal(in)
	req := httptest.NewRequest(method, path, bytes.NewReader(b))
	req.Header.Set("Authorization", "Bearer "+token)
	rec := httptest.NewRecorder()
	w.handler.ServeHTTP(rec, req)
	if out != nil && rec.Code == 200 {
		if err := json.Unmarshal(rec.Body.Bytes(), out); err != nil {
			w.t.Fatalf("%s %s: %v: %s", method, path, err, rec.Body)
		}
	}
	return rec.Code
}

func (w *world) login(user string) string {
	w.t.Helper()
	var out struct{ Token string }
	if code := w.call("", "POST", "/api/token", map[string]string{"user": user, "password": "password of " + user, "device": "test"}, &out); code != 200 {
		w.t.Fatalf("sign-in: %d", code)
	}
	return out.Token
}

// device does what an app does: it keeps the server's rows and, apart from
// them, the changes not yet sent.
type device struct {
	w     *world
	r     *rand.Rand
	name  string
	user  string
	token string

	epoch     string
	rev       int64
	notes     map[string]syncer.Note
	itemRows  map[string]syncer.Item
	sections  map[string]syncer.Section
	members   map[string]syncer.Member
	labels    map[string]syncer.Label
	reminders map[string]syncer.Reminder

	queue []syncer.Change
	sent  int // how many of the queue the server may already have
}

func (w *world) device(user, name string, seed uint64) *device {
	d := &device{w: w, r: rand.New(rand.NewPCG(seed, 7)), user: user, name: name, token: w.login(user)}
	d.forget()
	return d
}

func (d *device) forget() {
	d.notes, d.itemRows, d.sections = map[string]syncer.Note{}, map[string]syncer.Item{}, map[string]syncer.Section{}
	d.members, d.labels, d.reminders = map[string]syncer.Member{}, map[string]syncer.Label{}, map[string]syncer.Reminder{}
}

func (d *device) add(c syncer.Change) {
	c.ID, c.Time = store.NewID(), d.w.now()
	d.queue = append(d.queue, c)
}

func ptr[T any](v T) *T { return &v }

func pick[K ~string, V any](r *rand.Rand, m map[K]V, ok func(V) bool) (K, bool) {
	var keys []K
	for k, v := range m {
		if ok(v) {
			keys = append(keys, k)
		}
	}
	if len(keys) == 0 {
		return "", false
	}
	slices.Sort(keys)
	return keys[r.IntN(len(keys))], true
}

// body is a note's text as this device shows it.
func (d *device) body(note string) string {
	for _, c := range slices.Backward(d.queue) {
		if c.Row == note && c.Set.Body != nil {
			return *c.Set.Body
		}
	}
	return d.notes[note].Body
}

func (d *device) newLine() string {
	d.w.mu.Lock()
	defer d.w.mu.Unlock()
	d.w.lines++
	return fmt.Sprintf("line %d by %s", d.w.lines, d.name)
}

func (d *device) mark(m map[string]bool, key string) {
	d.w.mu.Lock()
	defer d.w.mu.Unlock()
	m[key] = true
}

func (d *device) editText(note string) {
	before := d.body(note)
	lines := []string{}
	if before != "" {
		lines = strings.Split(before, "\n")
	}
	for range 1 + d.r.IntN(3) {
		at := d.r.IntN(len(lines) + 1)
		switch n := d.r.IntN(10); {
		case n < 6 || at == len(lines):
			lines = slices.Insert(lines, at, d.newLine())
		case n < 8:
			d.mark(d.w.removed, lines[at])
			lines[at] = d.newLine()
		default:
			d.mark(d.w.removed, lines[at])
			lines = slices.Delete(lines, at, at+1)
		}
	}
	after := strings.Join(lines, "\n")
	// Typing on: one change, unless the server may already have it.
	for i := len(d.queue) - 1; i >= d.sent; i-- {
		if c := &d.queue[i]; c.Row == note && c.Set.Body != nil {
			c.Set.Body = &after
			return
		}
	}
	d.add(syncer.Change{Type: "note", Row: note, Base: &before, Set: syncer.Set{Body: &after}})
}

func (d *device) edit(users []string) {
	id := store.NewID()
	live := func(n syncer.Note) bool { return true }
	mine := func(n syncer.Note) bool { return n.Owner == d.user }
	note, ok := pick(d.r, d.notes, live)
	n := d.r.IntN(100)
	if !ok || n < 5 {
		body := d.newLine()
		kind := []string{"text", "list"}[d.r.IntN(2)]
		d.add(syncer.Change{Type: "note", Row: id, Set: syncer.Set{Kind: &kind, Title: ptr("Note by " + d.name), Body: &body}})
		if d.r.IntN(2) == 0 {
			d.editText(id) // a note the server hasn't seen
		}
		return
	}
	item, hasItem := pick(d.r, d.itemRows, func(i syncer.Item) bool { return !i.Deleted })
	switch {
	case n < 45:
		d.editText(note)
	case n < 48:
		d.add(syncer.Change{Type: "note", Row: note, Set: syncer.Set{Title: ptr(d.newLine())}})
	case n < 60:
		set := syncer.Set{Note: &note, Text: ptr(d.newLine())}
		if d.r.IntN(2) == 0 {
			set.Position = ptr(position.Between("", ""))
		}
		if s, ok := pick(d.r, d.sections, func(s syncer.Section) bool { return s.Note == note }); ok {
			set.Section = &s
		}
		d.add(syncer.Change{Type: "item", Row: id, Set: set})
	case n < 72 && hasItem:
		set := syncer.Set{}
		switch d.r.IntN(5) {
		case 0:
			set.Text = ptr(d.newLine())
		case 1:
			set.Due = ptr("2027-01-02")
		case 2:
			set.Parent = &item // refused if it's the item itself
			if p, ok := pick(d.r, d.itemRows, func(i syncer.Item) bool { return i.Note == d.itemRows[item].Note }); ok {
				set.Parent = &p
			}
		default:
			set.Checked = ptr(d.r.IntN(2) == 0)
		}
		d.add(syncer.Change{Type: "item", Row: item, Set: set})
	case n < 75 && hasItem:
		d.mark(d.w.dropped, item)
		d.add(syncer.Change{Type: "item", Row: item, Set: syncer.Set{Deleted: ptr(true)}})
	case n < 78:
		d.add(syncer.Change{Type: "section", Row: id, Set: syncer.Set{Note: &note, Name: ptr("Dairy")}})
	case n < 79:
		if s, ok := pick(d.r, d.sections, func(s syncer.Section) bool { return !s.Deleted }); ok {
			d.add(syncer.Change{Type: "section", Row: s, Set: syncer.Set{Deleted: ptr(true)}})
		}
	case n < 82:
		d.add(syncer.Change{Type: "member", Row: note, Set: syncer.Set{Pinned: ptr(d.r.IntN(2) == 0), Color: ptr("red")}})
	case n < 84:
		d.add(syncer.Change{Type: "label", Row: id, Set: syncer.Set{Name: ptr([]string{"home", "Home", "work"}[d.r.IntN(3)])}})
	case n < 88:
		if l, ok := pick(d.r, d.labels, func(syncer.Label) bool { return true }); ok {
			d.add(syncer.Change{Type: "member", Row: note, Set: syncer.Set{Labels: map[string]bool{l: d.r.IntN(3) > 0}}})
		}
	case n < 89:
		if l, ok := pick(d.r, d.labels, func(l syncer.Label) bool { return !l.Deleted }); ok {
			d.add(syncer.Change{Type: "label", Row: l, Set: syncer.Set{Deleted: ptr(true)}})
		}
	case n < 91:
		d.add(syncer.Change{Type: "reminder", Row: id, Set: syncer.Set{Note: &note, Time: ptr(d.w.now())}})
	case n < 97:
		if o, ok := pick(d.r, d.notes, mine); ok {
			who := users[d.r.IntN(len(users))]
			d.add(syncer.Change{Type: "share", Row: o, Set: syncer.Set{User: &who, Member: ptr(d.r.IntN(3) > 0)}})
		}
	case n < 98:
		d.add(syncer.Change{Type: "share", Row: note, Set: syncer.Set{User: &d.user, Member: ptr(false)}})
	case n < 99:
		d.mark(d.w.doomed, note)
		d.add(syncer.Change{Type: "note", Row: note, Set: syncer.Set{Trashed: ptr(d.r.IntN(2) == 0)}})
	default:
		if o, ok := pick(d.r, d.notes, mine); ok && d.r.IntN(2) == 0 {
			d.mark(d.w.doomed, o)
			d.add(syncer.Change{Type: "note", Row: o, Set: syncer.Set{Deleted: ptr(true)}})
		}
	}
}

type answer struct {
	Results []syncer.Result
	syncer.Changes
}

func (d *device) sync(lossy bool) {
	luck := 99
	if lossy {
		luck = d.r.IntN(100)
	}
	if luck < 15 {
		return // the request never arrived
	}
	n := min(len(d.queue), 20)
	var a answer
	code := d.w.call(d.token, "POST", "/api/sync", map[string]any{"epoch": d.epoch, "after": d.rev, "changes": d.queue[:n]}, &a)
	if code != 200 {
		d.w.t.Errorf("sync: %d", code)
		return
	}
	d.sent = max(d.sent, n)
	if luck < 30 {
		return // the answer never arrived
	}
	d.w.record(d.w.t, d.queue[:n], a.Results)
	d.queue = slices.Clone(d.queue[n:])
	d.sent = max(0, d.sent-n)
	d.take(&a.Changes)
}

func (d *device) take(c *syncer.Changes) {
	if c.Reset {
		d.forget()
		d.w.mu.Lock()
		d.w.resets++
		d.w.mu.Unlock()
	}
	d.epoch, d.rev = c.Epoch, c.Rev
	for _, n := range c.Notes {
		d.notes[n.ID] = n
	}
	for _, i := range c.Items {
		d.itemRows[i.ID] = i
	}
	for _, s := range c.Sections {
		d.sections[s.ID] = s
	}
	for _, m := range c.Members {
		d.members[m.Note] = m
	}
	for _, l := range c.Labels {
		d.labels[l.ID] = l
	}
	for _, r := range c.Reminders {
		d.reminders[r.ID] = r
	}
	for _, id := range c.Gone {
		delete(d.notes, id)
		delete(d.members, id)
		drop(d.itemRows, func(i syncer.Item) bool { return i.Note == id })
		drop(d.sections, func(s syncer.Section) bool { return s.Note == id })
		drop(d.reminders, func(r syncer.Reminder) bool { return r.Note == id })
	}
}

func drop[V any](m map[string]V, f func(V) bool) {
	for k, v := range m {
		if f(v) {
			delete(m, k)
		}
	}
}

// record notes where the server says it put each new line and item.
func (w *world) record(t *testing.T, sent []syncer.Change, results []syncer.Result) {
	if len(sent) != len(results) {
		t.Errorf("%d results for %d changes", len(results), len(sent))
		return
	}
	w.mu.Lock()
	defer w.mu.Unlock()
	for i, c := range sent {
		r := results[i]
		if r.ID != c.ID || r.Status == syncer.Invalid && c.Type != "share" {
			t.Errorf("%s: %+v", c.Type, r)
		}
		if r.Copy != "" {
			w.copies++
		}
		if c.Type == "item" && c.Set.Note != nil && r.Status == syncer.OK {
			w.items[c.Row] = *c.Set.Note
		}
		if c.Set.Body == nil {
			continue
		}
		var old []string
		if c.Base != nil {
			old = strings.Split(*c.Base, "\n")
		}
		for _, line := range strings.Split(*c.Set.Body, "\n") {
			if line == "" || slices.Contains(old, line) {
				continue
			}
			switch {
			case r.Copy != "":
				w.home[line] = r.Copy
			case r.Status == syncer.OK:
				w.home[line] = c.Row
			default:
				t.Errorf("%q was refused (%s) and not kept", line, r.Status)
			}
		}
	}
}

// shown is all that a device shows, as text.
func (d *device) shown() string {
	// Deletions are forgotten in time, so those don't count.
	drop(d.itemRows, func(i syncer.Item) bool { return i.Deleted })
	drop(d.sections, func(s syncer.Section) bool { return s.Deleted })
	drop(d.labels, func(l syncer.Label) bool { return l.Deleted })
	drop(d.reminders, func(r syncer.Reminder) bool { return r.Deleted })
	b, _ := json.MarshalIndent([]any{d.notes, d.itemRows, d.sections, d.members, d.labels, d.reminders}, "", " ")
	return string(b)
}

func (w *world) check(devices []*device) {
	t := w.t
	for range 3 { // the last to send may change what the first has
		for _, d := range devices {
			for {
				d.sync(false)
				if len(d.queue) == 0 || t.Failed() {
					break
				}
			}
		}
	}
	fresh := map[string]*device{}
	for _, d := range devices {
		if fresh[d.user] == nil {
			f := w.device(d.user, "fresh", 1)
			f.sync(false)
			fresh[d.user] = f
		}
		if a, b := d.shown(), fresh[d.user].shown(); a != b {
			la, lb := strings.Split(a, "\n"), strings.Split(b, "\n")
			for i := range min(len(la), len(lb)) {
				if la[i] != lb[i] {
					t.Errorf("%s differs from a new device at %q, %q", d.name, la[i], lb[i])
					break
				}
			}
			t.Errorf("%s: %d rows of text, a new device %d", d.name, len(la), len(lb))
		}
	}

	bodies := map[string]string{}
	rows, err := w.store.Read.Query("SELECT id, body FROM note WHERE deleted = 0")
	if err != nil {
		t.Fatal(err)
	}
	for rows.Next() {
		var id, body string
		rows.Scan(&id, &body)
		bodies[id] = "\n" + body + "\n"
	}
	rows.Close()
	kept := 0
	for line, note := range w.home {
		if w.removed[line] || w.doomed[note] {
			continue
		}
		kept++
		if !strings.Contains(bodies[note], "\n"+line+"\n") {
			t.Errorf("%q is lost from note %s", line, note)
		}
	}
	items := 0
	for item, note := range w.items {
		if w.dropped[item] || w.doomed[note] {
			continue
		}
		items++
		var deleted int
		if err := w.store.Read.QueryRow("SELECT deleted FROM item WHERE id = ?", item).Scan(&deleted); err != nil || deleted != 0 {
			t.Errorf("item %s is lost (%v)", item, err)
		}
	}
	var bad int
	w.store.Read.QueryRow(`SELECT count(*) FROM item i JOIN item p ON p.id = i.parent WHERE p.parent != ''`).Scan(&bad)
	if bad != 0 {
		t.Errorf("%d items are too deep", bad)
	}
	var fine string
	w.store.Read.QueryRow("PRAGMA integrity_check").Scan(&fine)
	if fine != "ok" {
		t.Error(fine)
	}
	t.Logf("%d lines and %d items kept, %d copies, %d full loads", kept, items, w.copies, w.resets)
	if kept < 50 || w.copies == 0 {
		t.Error("the test did too little to prove anything")
	}
}

var people = []string{"ana", "ben", "cleo"}

func devices(w *world, seed uint64) []*device {
	var list []*device
	for i, name := range []string{"ana 1", "ana 2", "ana 3", "ben 1", "ben 2", "cleo 1"} {
		list = append(list, w.device(name[:len(name)-2], name, seed*100+uint64(i)))
	}
	return list
}

func TestRandom(t *testing.T) {
	seeds := 12
	if testing.Short() {
		seeds = 3
	}
	for seed := range seeds {
		t.Run(fmt.Sprint(seed), func(t *testing.T) {
			t.Parallel()
			w := newWorld(t, people...)
			all := devices(w, uint64(seed))
			r := rand.New(rand.NewPCG(uint64(seed), 1))
			away := map[*device]int{}
			for step := range 2500 {
				w.pass(r.Int64N(4 * 3600 * 1000)) // more than 200 days in all
				d := all[r.IntN(len(all))]
				switch n := r.IntN(1000); {
				case n < 3:
					away[d] = step + 200 + r.IntN(1500) // for weeks or months
				case n < 6:
					w.store.Close()
					w.open()
				case n < 16:
					if err := w.sync.Clean(t.Context()); err != nil {
						t.Fatal(err)
					}
				}
				if r.IntN(3) > 0 {
					d.edit(people)
				} else if step >= away[d] {
					d.sync(true)
				}
			}
			w.check(all)
		})
	}
}

// The same, all at once, to find what only goes wrong in parallel.
func TestRandomInParallel(t *testing.T) {
	w := newWorld(t, people...)
	all := devices(w, 99)
	var wg sync.WaitGroup
	for _, d := range all {
		wg.Go(func() {
			for range 400 {
				w.pass(1000)
				if d.r.IntN(3) > 0 {
					d.edit(people)
				} else {
					d.sync(true)
				}
			}
		})
	}
	wg.Wait()
	w.check(all)
}
