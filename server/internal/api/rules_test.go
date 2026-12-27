// Copyright 2026 defsub
// SPDX-License-Identifier: AGPL-3.0-or-later

package api_test

import (
	"fmt"
	"slices"
	"strings"
	"sync"
	"testing"
	"time"

	"memillo.app/server/internal/store"
	"memillo.app/server/internal/syncer"
)

// Each rule in docs/design/sync.md, by itself.

const dayMS = 24 * 3600 * 1000

func (d *device) send(cs ...syncer.Change) []syncer.Result {
	d.w.t.Helper()
	for _, c := range cs {
		d.add(c)
	}
	var a answer
	if code := d.w.call(d.token, "POST", "/api/sync", map[string]any{"epoch": d.epoch, "after": d.rev, "changes": d.queue}, &a); code != 200 {
		d.w.t.Fatalf("sync: %d", code)
	}
	d.queue = nil
	d.take(&a.Changes)
	return a.Results
}

func (d *device) want(status string, c syncer.Change) syncer.Result {
	d.w.t.Helper()
	r := d.send(c)[0]
	if r.Status != status {
		d.w.t.Fatalf("got %+v, want %s", r, status)
	}
	return r
}

func change(kind, row string, set syncer.Set) syncer.Change {
	return syncer.Change{Type: kind, Row: row, Set: set}
}

func text(note, base, body string) syncer.Change {
	return syncer.Change{Type: "note", Row: note, Base: &base, Set: syncer.Set{Body: &body}}
}

func (d *device) newNote(body string) string {
	d.w.t.Helper()
	id := store.NewID()
	d.want("ok", change("note", id, syncer.Set{Kind: ptr("text"), Title: ptr("T"), Body: &body}))
	return id
}

func (d *device) newItem(note string) string {
	d.w.t.Helper()
	id := store.NewID()
	d.want("ok", change("item", id, syncer.Set{Note: &note, Text: ptr("milk")}))
	return id
}

func shareWith(note, user string, on bool) syncer.Change {
	return change("share", note, syncer.Set{User: &user, Member: &on})
}

func three(t *testing.T) (w *world, ana, ana2, ben *device) {
	w = newWorld(t, "ana", "ben")
	return w, w.device("ana", "ana 1", 1), w.device("ana", "ana 2", 2), w.device("ben", "ben 1", 3)
}

func TestTextIsMerged(t *testing.T) {
	_, ana, ana2, _ := three(t)
	n := ana.newNote("a\nb\nc")
	ana.want("ok", text(n, "a\nb\nc", "A\nb\nc"))
	if r := ana2.want("ok", text(n, "a\nb\nc", "a\nb\nC")); r.Copy != "" || ana2.notes[n].Body != "A\nb\nC" {
		t.Fatalf("%+v %q", r, ana2.notes[n].Body)
	}
	// On the same line: the server's stays, the other is kept beside it.
	ana.want("ok", text(n, "A\nb\nC", "A\nfirst\nC"))
	r := ana2.want("ok", text(n, "A\nb\nC", "A\nsecond\nC"))
	if ana2.notes[n].Body != "A\nfirst\nC" {
		t.Fatalf("%q", ana2.notes[n].Body)
	}
	if c := ana2.notes[r.Copy]; c.Body != "A\nsecond\nC" || c.CopyOf != n || c.Title != "T (conflict copy)" {
		t.Fatalf("%+v", c)
	}
}

func TestTheSameChangeTwice(t *testing.T) {
	_, ana, ana2, _ := three(t)
	n := ana.newNote("a")
	c := text(n, "a", "a\nb")
	c.ID, c.Time = store.NewID(), 1
	ana.queue = []syncer.Change{c}
	ana.send()
	ana2.want("ok", text(n, "a\nb", "a")) // taken out again
	ana.queue = []syncer.Change{c, c}
	if r := ana.send(); r[0] != r[1] || ana.notes[n].Body != "a" {
		t.Fatalf("%+v %q", r, ana.notes[n].Body)
	}
}

func TestABadChangeDoesNotStopTheRest(t *testing.T) {
	_, ana, _, _ := three(t)
	n := ana.newNote("a")
	r := ana.send(
		change("note", n, syncer.Set{Kind: ptr("drawing")}),
		change("item", "x", syncer.Set{}),
		change("nonsense", n, syncer.Set{}),
		change("note", n, syncer.Set{Title: ptr("after")}),
	)
	for i, want := range []string{"invalid", "invalid", "invalid", "ok"} {
		if r[i].Status != want {
			t.Errorf("%d: %+v", i, r[i])
		}
	}
	if ana.notes[n].Title != "after" {
		t.Fatal(ana.notes[n])
	}
}

func TestSharing(t *testing.T) {
	_, ana, _, ben := three(t)
	n := ana.newNote("a")
	i := ana.newItem(n)
	ben.send()
	ben.want("gone", change("note", n, syncer.Set{Title: ptr("mine")}))
	ben.want("gone", change("item", i, syncer.Set{Checked: ptr(true)}))
	ben.want("gone", shareWith(n, "ben", true))
	ana.want("invalid", shareWith(n, "nobody", true))
	ana.want("invalid", shareWith(n, "ana", false))

	// Its rows are older than what Ben has seen, and he gets them all the same.
	ana.newNote("later")
	ben.send()
	ana.want("ok", shareWith(n, "Ben", true))
	ben.send()
	if ben.notes[n].Body != "a" || ben.itemRows[i].Text != "milk" || len(ben.notes) != 1 || !slices.Equal(ben.notes[n].Members, []string{"ben"}) {
		t.Fatalf("%+v", ben.notes)
	}
	ben.want("ok", change("item", i, syncer.Set{Checked: ptr(true)}))
	ben.want("ok", change("member", n, syncer.Set{Pinned: ptr(true), Color: ptr("red"), Archived: ptr(true)}))
	ana.send()
	if !ana.itemRows[i].Checked || ana.members[n].Pinned || ana.members[n].Color != "" || ana.members[n].Archived {
		t.Fatalf("%+v %+v", ana.itemRows[i], ana.members[n])
	}
	ben.want("denied", change("note", n, syncer.Set{Deleted: ptr(true)}))
	ben.want("denied", change("note", n, syncer.Set{Trashed: ptr(true)}))
	ben.want("denied", shareWith(n, "ana", false))

	// Removed while editing: he keeps his text, and nothing else.
	ana.want("ok", shareWith(n, "ben", false))
	r := ben.want("gone", text(n, "a", "a\nby Ben"))
	if len(ben.notes) != 1 || ben.notes[r.Copy].Body != "a\nby Ben" || ben.notes[r.Copy].Owner != "ben" || len(ben.itemRows) != 0 {
		t.Fatalf("%+v %+v", ben.notes, ben.itemRows)
	}
	// Leaving.
	ana.want("ok", shareWith(n, "ben", true))
	ben.want("ok", shareWith(n, "ben", false))
	if _, ok := ben.notes[n]; ok {
		t.Fatal("still there")
	}
}

func TestSharedAgainWhileAway(t *testing.T) {
	_, ana, _, ben := three(t)
	n := ana.newNote("a")
	ana.want("ok", shareWith(n, "ben", true))
	id := store.NewID()
	ben.want("ok", change("reminder", id, syncer.Set{Note: &n, Time: ptr(int64(5))}))
	ana.want("ok", shareWith(n, "ben", false))
	ana.want("ok", shareWith(n, "ben", true))
	ben.send()
	if _, ok := ben.notes[n]; !ok || !ben.reminders[id].Deleted {
		t.Fatalf("%+v %+v", ben.notes, ben.reminders)
	}
}

func TestDeleting(t *testing.T) {
	w, ana, ana2, _ := three(t)
	n := ana.newNote("a")
	i := ana.newItem(n)
	ana2.send()

	ana.want("ok", change("item", i, syncer.Set{Deleted: ptr(true)}))
	ana2.want("ok", change("item", i, syncer.Set{Text: ptr("oat milk")}))
	if !ana2.itemRows[i].Deleted {
		t.Fatal("an edit brought back a deleted item")
	}
	ana.want("ok", change("item", i, syncer.Set{Deleted: ptr(false)}))
	if x := ana.itemRows[i]; x.Deleted || x.Text != "oat milk" {
		t.Fatalf("not undone: %+v", x)
	}

	// In the trash, an edit is kept and it stays there.
	ana.want("ok", change("note", n, syncer.Set{Trashed: ptr(true)}))
	ana2.want("ok", text(n, "a", "b"))
	if x := ana2.notes[n]; x.Trashed == 0 || x.Body != "b" {
		t.Fatalf("%+v", x)
	}

	// Emptied after 30 days; then the text of a late edit becomes a new note.
	w.pass(29 * dayMS)
	w.sync.Clean(t.Context())
	if ana.send(); ana.notes[n].Body != "b" {
		t.Fatal("deleted too soon")
	}
	w.pass(2 * dayMS)
	w.sync.Clean(t.Context())
	if ana.send(); len(ana.notes) != 0 || len(ana.itemRows) != 0 {
		t.Fatalf("%+v", ana.notes)
	}
	r := ana2.want("gone", text(n, "b", "b\nlate"))
	if ana2.notes[r.Copy].Body != "b\nlate" {
		t.Fatalf("%+v", ana2.notes)
	}
	ana2.want("gone", change("item", store.NewID(), syncer.Set{Note: &n, Text: ptr("x")}))
}

func TestAwayForLong(t *testing.T) {
	w, ana, ana2, _ := three(t)
	n := ana.newNote("a")
	i := ana.newItem(n)
	ana2.send()
	w.resets = 0
	ana.want("ok", change("item", i, syncer.Set{Deleted: ptr(true)}))
	w.pass(91 * dayMS)
	w.sync.Clean(t.Context())
	ana.send()
	if w.resets != 0 {
		t.Fatal("a device that was up to date loaded everything")
	}
	if ana2.send(); w.resets != 1 || len(ana2.itemRows) != 0 {
		t.Fatalf("%d full loads, %+v", w.resets, ana2.itemRows)
	}
}

func TestRestoredFromBackup(t *testing.T) {
	w, ana, _, _ := three(t)
	ana.newNote("a")
	w.resets = 0
	w.store.Write.Exec("UPDATE meta SET epoch = 'other'")
	if ana.send(); w.resets != 1 || ana.epoch != "other" {
		t.Fatal(w.resets, ana.epoch)
	}
	ana.rev += 100 // the same epoch, but from its future
	if ana.send(); w.resets != 2 {
		t.Fatal(w.resets)
	}
}

func TestLabels(t *testing.T) {
	_, ana, ana2, ben := three(t)
	n := ana.newNote("a")
	a, b, c := store.NewID(), store.NewID(), store.NewID()
	ana.want("ok", change("label", a, syncer.Set{Name: ptr("Home")}))
	// Each adds one: both stay.
	ana.want("ok", change("label", c, syncer.Set{Name: ptr("work")}))
	ana.want("ok", change("member", n, syncer.Set{Labels: map[string]bool{a: true}}))
	ana2.want("ok", change("member", n, syncer.Set{Labels: map[string]bool{c: true}}))
	// The same label made twice becomes one, also for changes that name the second.
	ana2.want("ok", change("label", b, syncer.Set{Name: ptr("home")}))
	if !ana2.labels[b].Deleted || ana2.labels[b].Into != a {
		t.Fatalf("%+v", ana2.labels)
	}
	m := ana2.newNote("b")
	ana2.want("ok", change("member", m, syncer.Set{Labels: map[string]bool{b: true}}))
	if got := ana2.members[m].Labels; !slices.Equal(got, []string{a}) || len(ana2.members[n].Labels) != 2 {
		t.Fatal(got, ana2.members[n].Labels)
	}
	ben.want("gone", change("label", a, syncer.Set{Name: ptr("x")}))
	ana.want("ok", change("label", a, syncer.Set{Deleted: ptr(true)}))
	if got := ana.members[n].Labels; !slices.Equal(got, []string{c}) {
		t.Fatal(got)
	}
}

func TestParents(t *testing.T) {
	_, ana, _, _ := three(t)
	n := ana.newNote("")
	a, b, c := ana.newItem(n), ana.newItem(n), ana.newItem(n)
	under := func(x, y string) string {
		ana.want("ok", change("item", x, syncer.Set{Parent: &y}))
		return ana.itemRows[x].Parent
	}
	if under(b, a) != a || under(c, b) != "" || under(a, c) != "" || under(a, a) != "" {
		t.Fatalf("%+v", ana.itemRows)
	}
	ana.want("ok", change("item", a, syncer.Set{Deleted: ptr(true)}))
	if ana.itemRows[b].Parent != "" {
		t.Fatal("under a deleted item")
	}
	if !(ana.itemRows[a].Position < ana.itemRows[b].Position && ana.itemRows[b].Position < ana.itemRows[c].Position) {
		t.Fatal("not in the order they were added")
	}
}

func TestVersions(t *testing.T) {
	w, ana, _, ben := three(t)
	n := ana.newNote("0")
	bodies := func() string {
		var list []syncer.Version
		w.call(ana.token, "GET", "/api/notes/"+n+"/versions", nil, &list)
		var s []string
		for _, v := range list {
			s = append(s, v.Body)
		}
		return strings.Join(s, " ")
	}
	for i := range 5 {
		ana.want("ok", text(n, fmt.Sprint(i), fmt.Sprint(i+1))) // typing
	}
	if got := bodies(); got != "0" {
		t.Fatal(got)
	}
	w.pass(11 * 60 * 1000)
	ana.want("ok", text(n, "5", "6"))
	// With no base it simply replaces the text, so that is always kept.
	ana.want("ok", change("note", n, syncer.Set{Body: ptr("7")}))
	if got := bodies(); got != "6 5 0" {
		t.Fatal(got)
	}
	if code := w.call(ben.token, "GET", "/api/notes/"+n+"/versions", nil, nil); code != 404 {
		t.Fatal(code)
	}
}

func TestREST(t *testing.T) {
	w, ana, _, ben := three(t)
	var n syncer.FullNote
	call := func(want int, method, path string, in any) {
		t.Helper()
		n = syncer.FullNote{}
		var out any = &n
		if method == "DELETE" || method == "PUT" || strings.HasPrefix(path, "/api/items") {
			out = nil
		}
		if code := w.call(ana.token, method, path, in, out); code != want {
			t.Fatalf("%s %s: %d", method, path, code)
		}
	}
	type m = map[string]any
	call(200, "POST", "/api/notes", m{"title": "Groceries", "pinned": true, "items": []any{"Milk", m{"text": "Crème fraîche", "checked": true}}})
	id := n.ID
	if n.Kind != "list" || !n.Pinned || len(n.Items) != 2 || n.Items[0].Text != "Milk" || !n.Items[1].Checked {
		t.Fatalf("%+v", n)
	}
	item := n.Items[0].ID
	call(200, "POST", "/api/notes/"+id+"/items", m{"text": "Bread"})
	if len(n.Items) != 3 || n.Items[2].Text != "Bread" {
		t.Fatalf("%+v", n.Items)
	}
	call(400, "POST", "/api/notes/"+id+"/items", m{})
	call(200, "PATCH", "/api/items/"+item, m{"checked": true})
	call(404, "PATCH", "/api/items/"+store.NewID(), m{"checked": true})
	call(200, "PATCH", "/api/notes/"+id, m{"title": "Food", "color": "green"})
	if n.Title != "Food" || n.Color != "green" || !n.Items[0].Checked {
		t.Fatalf("%+v", n)
	}
	call(400, "PATCH", "/api/notes/"+id, m{"color": "#fff"})

	search := func(token, q string) int {
		var list []syncer.FullNote
		if code := w.call(token, "GET", "/api/search?q="+q, nil, &list); code != 200 {
			t.Fatalf("search: %d", code)
		}
		return len(list)
	}
	for q, want := range map[string]int{"creme": 1, "foo+bre": 1, "Groceries": 0, "%22": 0, "a+OR+*+(": 0, "": 0} {
		if got := search(ana.token, q); got != want {
			t.Errorf("search %q: got %d, want %d", q, got, want)
		}
	}
	if search(ben.token, "bread") != 0 {
		t.Fatal("found someone else's note")
	}
	// What a script does shows up on the phone.
	ana.send()
	if ana.notes[id].Title != "Food" || !ana.itemRows[item].Checked {
		t.Fatal(ana.notes)
	}

	call(200, "PUT", "/api/notes/"+id+"/members/ben", nil)
	if code := w.call(ben.token, "PATCH", "/api/notes/"+id, m{"trashed": true, "pinned": true}, nil); code != 403 {
		t.Fatal(code)
	}
	if ben.send(); ben.members[id].Pinned {
		t.Fatal("half of a refused request was applied")
	}
	call(200, "DELETE", "/api/notes/"+id, nil)
	call(200, "GET", "/api/notes/"+id, nil)
	if n.Trashed == 0 {
		t.Fatal("not in the trash")
	}
	call(200, "DELETE", "/api/notes/"+id+"?forever=true", nil)
	call(404, "GET", "/api/notes/"+id, nil)
	call(404, "GET", "/api/nothing", nil)
}

func TestLongPoll(t *testing.T) {
	w, ana, ana2, _ := three(t)
	ana.newNote("a")
	ana2.send()
	poll := func(d *device, wait int) (*syncer.Changes, int, time.Duration) {
		start := time.Now()
		var c syncer.Changes
		code := w.call(d.token, "GET", fmt.Sprintf("/api/sync?epoch=%s&after=%d&wait=%d", d.epoch, d.rev, wait), nil, &c)
		return &c, code, time.Since(start)
	}
	if c, _, took := poll(ana2, 1); !c.Empty() || took < 900*time.Millisecond {
		t.Fatalf("%+v after %v", c, took)
	}
	var wg sync.WaitGroup
	wg.Go(func() {
		time.Sleep(200 * time.Millisecond)
		ana.newNote("b")
	})
	c, _, took := poll(ana2, 10)
	wg.Wait()
	if len(c.Notes) != 1 || took > 5*time.Second {
		t.Fatalf("%+v after %v", c, took)
	}
	ana2.take(c)

	// Signed out while waiting: it's told nothing more.
	wg.Go(func() {
		time.Sleep(200 * time.Millisecond)
		w.store.Write.Exec("DELETE FROM device WHERE hash = (SELECT hash FROM device WHERE user = (SELECT id FROM user WHERE name = 'ana') ORDER BY id DESC LIMIT 1)")
		ana.newNote("c")
	})
	_, code, _ := poll(ana2, 10)
	wg.Wait()
	if code != 401 {
		t.Fatal(code)
	}
}

func TestAccess(t *testing.T) {
	w, ana, _, _ := three(t)
	for _, token := range []string{"", "x"} {
		for _, path := range []string{"/api/me", "/api/sync", "/api/notes", "/api/devices"} {
			if code := w.call(token, "GET", path, nil, nil); code != 401 {
				t.Errorf("%s: %d", path, code)
			}
		}
	}
	var out struct{ Token, Code, Secret string }
	w.call(ana.token, "POST", "/api/devices", map[string]string{"name": "script"}, &out)
	script := out.Token
	if code := w.call(script, "GET", "/api/notes", nil, nil); code != 200 {
		t.Fatal(code)
	}
	for _, path := range []string{"/api/devices", "/api/link/ABCDEF"} {
		if code := w.call(script, "POST", path, map[string]string{}, nil); code != 403 {
			t.Errorf("a script's token, %s: %d", path, code)
		}
	}

	w.call("", "POST", "/api/code", map[string]string{"device": "tablet"}, &out)
	ask := func() int { return w.call("", "POST", "/api/token", map[string]string{"secret": out.Secret}, &out) }
	out.Token = ""
	if ask() != 200 || out.Token != "" {
		t.Fatal("a token before it was approved")
	}
	if code := w.call(ana.token, "POST", "/api/link/"+strings.ToLower(out.Code), nil, nil); code != 200 {
		t.Fatal(code)
	}
	if ask() != 200 || w.call(out.Token, "GET", "/api/me", nil, nil) != 200 {
		t.Fatal("no token after it was approved")
	}

	last := 0
	for range 12 {
		last = w.call("", "POST", "/api/token", map[string]string{"user": "ana", "password": "wrong"}, nil)
	}
	if last != 429 {
		t.Fatalf("still guessing: %d", last)
	}
	if w.call(ana.token, "GET", "/api/me", nil, nil) != 200 {
		t.Fatal("guessing locked out a device that was signed in")
	}
}
