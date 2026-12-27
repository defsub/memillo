// Copyright 2026 defsub
// SPDX-License-Identifier: AGPL-3.0-or-later

package syncer

import (
	"context"
	"fmt"
	"regexp"
	"strings"
	"time"

	"memillo.app/server/internal/merge"
	"memillo.app/server/internal/position"
	"memillo.app/server/internal/store"
)

// Change is one edit, with only the fields that changed.
type Change struct {
	ID   string  `json:"id"`   // made by the app; the same one is never applied twice
	Type string  `json:"type"` // note, item, section, member, share, label or reminder
	Row  string  `json:"row"`  // for member and share, the note's id
	Time int64   `json:"time"` // when it was made
	Base *string `json:"base"` // for a note's body: the text this edit began from
	Set  Set     `json:"set"`
}

type Set struct {
	// note
	Kind    *string `json:"kind,omitempty"`
	Title   *string `json:"title,omitempty"`
	Body    *string `json:"body,omitempty"`
	Trashed *bool   `json:"trashed,omitempty"`

	// item, section, label, reminder
	Note     *string `json:"note,omitempty"`
	Text     *string `json:"text,omitempty"`
	Checked  *bool   `json:"checked,omitempty"`
	Parent   *string `json:"parent,omitempty"`
	Section  *string `json:"section,omitempty"`
	Position *string `json:"position,omitempty"`
	Due      *string `json:"due,omitempty"`
	Name     *string `json:"name,omitempty"`
	Item     *string `json:"item,omitempty"`
	Time     *int64  `json:"time,omitempty"`
	Done     *bool   `json:"done,omitempty"`

	// member
	Pinned   *bool           `json:"pinned,omitempty"`
	Color    *string         `json:"color,omitempty"`
	Archived *bool           `json:"archived,omitempty"`
	Labels   map[string]bool `json:"labels,omitempty"` // true adds, false takes off

	// share
	User   *string `json:"user,omitempty"`
	Member *bool   `json:"member,omitempty"`

	Deleted *bool `json:"deleted,omitempty"`
}

const (
	OK      = "ok"
	Gone    = "gone"    // deleted, or no longer shared with this user
	Denied  = "denied"  // only the owner may
	Invalid = "invalid" // see Error
)

// Result says what became of a change. None of them should be sent again.
type Result struct {
	ID     string `json:"id"`
	Status string `json:"status"`
	Error  string `json:"error,omitempty"`
	Copy   string `json:"copy,omitempty"` // the note that keeps text which couldn't be merged
}

const (
	maxBody  = 2 << 20
	maxText  = 20_000
	maxName  = 1000
	versions = 100 // kept per note

	// Typing saves often. Within this time, one person's edits are one version.
	versionEvery = int64(10 * time.Minute / time.Millisecond)
)

var (
	colorRE = regexp.MustCompile(`^[a-z]{0,20}$`)
	dueRE   = regexp.MustCompile(`^(\d{4}-\d\d-\d\d)?$`)
)

// Apply makes the changes in order, in one transaction. One that can't be made
// doesn't stop the rest. An error means that nothing was applied. The epoch is
// the one the app last saw, or empty.
func (s *Syncer) Apply(ctx context.Context, user, epoch string, changes []Change) ([]Result, error) {
	return s.apply(ctx, user, epoch, changes, false)
}

// ApplyAll makes all of the changes or none.
func (s *Syncer) ApplyAll(ctx context.Context, user string, changes ...Change) ([]Result, error) {
	return s.apply(ctx, user, "", changes, true)
}

func (s *Syncer) apply(ctx context.Context, user, epoch string, changes []Change, all bool) ([]Result, error) {
	results := make([]Result, 0, len(changes))
	err := s.write(ctx, user, func(t *tx) bool {
		var now string
		t.get([]any{&now}, "SELECT epoch FROM meta")
		t.restored = epoch != "" && epoch != now
		for _, c := range changes {
			r := t.change(c)
			results = append(results, r)
			if t.err != nil || all && r.Status != OK {
				return false
			}
		}
		return true
	})
	if err != nil {
		return nil, err
	}
	return results, nil
}

func (t *tx) change(c Change) Result {
	if !store.ValidID(c.ID) {
		return Result{ID: c.ID, Status: Invalid, Error: "id must be a UUID in lower case"}
	}
	r := Result{ID: c.ID}
	if t.get([]any{&r.Status, &r.Error, &r.Copy},
		"SELECT status, error, copy FROM change_seen WHERE user = ? AND id = ?", t.user, c.ID) {
		return r
	}
	if c.Time <= 0 || c.Time > t.now {
		c.Time = t.now
	}
	if msg := c.check(); msg != "" {
		r.Status, r.Error = Invalid, msg
	} else {
		switch c.Type {
		case "note":
			r = t.note(c)
		case "item":
			r = t.item(c)
		case "section":
			r = t.section(c)
		case "member":
			r = t.member(c)
		case "share":
			r = t.share(c)
		case "label":
			r = t.label(c)
		case "reminder":
			r = t.reminder(c)
		default:
			r = invalid("unknown type")
		}
	}
	r.ID = c.ID
	t.exec("INSERT INTO change_seen VALUES (?, ?, ?, ?, ?, ?)", t.user, c.ID, r.Status, r.Error, r.Copy, t.now)
	return r
}

func invalid(format string, args ...any) Result {
	return Result{Status: Invalid, Error: fmt.Sprintf(format, args...)}
}

// check refuses values that no row may have. It also tidies line ends.
func (c *Change) check() string {
	if !store.ValidID(c.Row) {
		return "row must be a UUID in lower case"
	}
	for _, p := range []*string{c.Base, c.Set.Body} {
		if p != nil {
			*p = strings.ReplaceAll(*p, "\r\n", "\n")
		}
	}
	s := c.Set
	for _, f := range []struct {
		name  string
		value *string
		max   int
	}{
		{"title", s.Title, maxName}, {"body", s.Body, maxBody}, {"text", s.Text, maxText}, {"name", s.Name, maxName},
	} {
		if f.value != nil && len(*f.value) > f.max {
			return fmt.Sprintf("%s is longer than %d bytes", f.name, f.max)
		}
	}
	for name, id := range map[string]*string{"parent": s.Parent, "section": s.Section, "item": s.Item} {
		if id != nil && *id != "" && !store.ValidID(*id) {
			return name + " must be a UUID in lower case, or empty"
		}
	}
	switch {
	case s.Kind != nil && *s.Kind != "text" && *s.Kind != "list":
		return "kind must be text or list"
	case s.Color != nil && !colorRE.MatchString(*s.Color):
		return "color must be a name in lower case, or empty"
	case s.Due != nil && !dueRE.MatchString(*s.Due):
		return "due must be YYYY-MM-DD, or empty"
	case s.Position != nil && !position.Valid(*s.Position):
		return "position isn't valid"
	case s.Name != nil && strings.TrimSpace(*s.Name) == "":
		return "name is empty"
	}
	return ""
}

func yes(b *bool) bool { return b != nil && *b }

func or[T any](p *T, other T) T {
	if p != nil {
		return *p
	}
	return other
}

// has reports whether the user has the note, and is its owner.
func (t *tx) has(note string) (has, owner bool) {
	var o string
	has = t.get([]any{&o}, `SELECT n.owner FROM note n JOIN member m ON m.note = n.id
		WHERE n.id = ? AND n.deleted = 0 AND m.user = ? AND m.removed = 0`, note, t.user)
	return has, has && o == t.user
}

// touch marks a note as changed, because it or something in it was.
func (t *tx) touch(note string, at int64) {
	t.exec("UPDATE note SET changed = max(changed, ?), rev = ? WHERE id = ?", at, t.next(), note)
	t.touched[note] = true
}

func (t *tx) note(c Change) Result {
	s := c.Set
	has, owner := t.has(c.Row)
	if !has {
		var there int
		if !t.get([]any{&there}, "SELECT 1 FROM note WHERE id = ?", c.Row) && s.Kind != nil && !yes(s.Deleted) {
			t.newNote(c.Row, c.Time, *s.Kind, or(s.Title, ""), or(s.Body, ""), "")
			if yes(s.Trashed) {
				t.exec("UPDATE note SET trashed = ? WHERE id = ?", t.now, c.Row)
			}
			return Result{Status: OK}
		}
		// It was deleted, or taken from this user, while they were editing it.
		r := Result{Status: Gone}
		if s.Body != nil && *s.Body != or(c.Base, "") {
			r.Copy = t.copyOf(c, or(s.Title, ""), "kept copy")
		}
		return r
	}
	if (s.Trashed != nil || s.Deleted != nil) && !owner {
		return Result{Status: Denied}
	}
	if yes(s.Deleted) {
		t.deleteNote(c.Row)
		return Result{Status: OK}
	}

	var kind, title, body string
	var trashed int64
	t.get([]any{&kind, &title, &body, &trashed}, "SELECT kind, title, body, trashed FROM note WHERE id = ?", c.Row)

	r := Result{Status: OK}
	newKind, newTitle, newBody := or(s.Kind, kind), or(s.Title, title), body
	if s.Body != nil {
		merged, ok := merge.Lines(or(c.Base, body), body, *s.Body)
		if t.restored && or(c.Base, body) != body && *s.Body != body {
			// What's missing here wasn't taken out: this server never had it.
			ok = false
		}
		if !ok {
			r.Copy = t.copyOf(c, newTitle, "conflict copy")
		} else if len(merged) > maxBody {
			r.Copy = t.copyOf(c, newTitle, "conflict copy")
		} else {
			newBody = merged
		}
	}
	if newTitle != title || newBody != body {
		// Only plain typing on from what's there may share a version.
		typing := s.Body == nil || c.Base != nil && *c.Base == body
		t.keepVersion(c.Row, title, body, typing)
	}
	if newTitle != title || newBody != body || newKind != kind {
		t.exec("UPDATE note SET kind = ?, title = ?, body = ? WHERE id = ?", newKind, newTitle, newBody, c.Row)
		t.touch(c.Row, c.Time)
	}
	if s.Trashed != nil && *s.Trashed != (trashed != 0) {
		at := int64(0)
		if *s.Trashed {
			at = t.now
		}
		t.exec("UPDATE note SET trashed = ?, rev = ? WHERE id = ?", at, t.next(), c.Row)
	}
	return r
}

func (t *tx) newNote(id string, at int64, kind, title, body, copyOf string) {
	t.exec(`INSERT INTO note (id, owner, kind, title, body, created, changed, copy_of, rev)
		VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)`, id, t.user, kind, title, body, at, at, copyOf, t.next())
	t.exec("INSERT INTO member (note, user, since, rev) VALUES (?, ?, ?, ?)", id, t.user, t.next(), t.next())
	t.touched[id] = true
}

// copyOf keeps the text of a change that couldn't be applied, in a new note
// that only its author has.
func (t *tx) copyOf(c Change, title, what string) string {
	id := store.NewID()
	if title == "" {
		t.get([]any{&title}, "SELECT title FROM note WHERE id = ?", c.Row)
	}
	t.newNote(id, c.Time, "text", strings.TrimSpace(title+" ("+what+")"), *c.Set.Body, c.Row)
	t.exec(`UPDATE member SET color = old.color FROM (SELECT color FROM member WHERE note = ? AND user = ?) old
		WHERE note = ? AND user = ?`, c.Row, t.user, id, t.user)
	t.exec(`INSERT INTO note_label SELECT ?, l.id FROM note_label nl JOIN label l ON l.id = nl.label
		WHERE nl.note = ? AND l.user = ? AND l.deleted = 0`, id, c.Row, t.user)
	return id
}

func (t *tx) keepVersion(note, title, body string, typing bool) {
	if typing {
		var user string
		var at int64
		if t.get([]any{&user, &at}, "SELECT user, time FROM note_version WHERE note = ? ORDER BY n DESC LIMIT 1", note) &&
			user == t.user && t.now-at < versionEvery {
			return
		}
	}
	if title == "" && body == "" {
		return
	}
	t.exec("INSERT INTO note_version (note, title, body, user, time) VALUES (?, ?, ?, ?, ?)", note, title, body, t.user, t.now)
	t.exec(`DELETE FROM note_version WHERE note = ? AND n <= (
		SELECT n FROM note_version WHERE note = ? ORDER BY n DESC LIMIT 1 OFFSET ?)`, note, note, versions)
}

// deleteNote is for good. The row stays for a while, empty, so that nothing
// brings it back; everyone who had the note is told that it's gone.
func (t *tx) deleteNote(id string) {
	t.exec("UPDATE note SET title = '', body = '', deleted = ?, rev = ? WHERE id = ?", t.now, t.next(), id)
	t.exec("UPDATE member SET removed = ?, rev = ? WHERE note = ? AND removed = 0", t.now, t.next(), id)
	for _, table := range []string{"item", "section", "reminder", "note_label", "note_version"} {
		t.exec("DELETE FROM "+table+" WHERE note = ?", id)
	}
	t.touched[id] = true
}

func (t *tx) item(c Change) Result {
	s := c.Set
	var note string
	exists := t.get([]any{&note}, "SELECT note FROM item WHERE id = ?", c.Row)
	if !exists {
		if s.Note == nil || yes(s.Deleted) {
			return Result{Status: Gone}
		}
		note = *s.Note
	} else if s.Note != nil && *s.Note != note {
		return invalid("an item can't move to another note")
	}
	if has, _ := t.has(note); !has {
		return Result{Status: Gone}
	}
	if s.Section != nil && *s.Section != "" {
		var one int
		if !t.get([]any{&one}, "SELECT 1 FROM section WHERE id = ? AND note = ? AND deleted = 0", *s.Section, note) {
			*s.Section = ""
		}
	}
	if s.Parent != nil && *s.Parent != "" && !t.mayHaveParent(c.Row, *s.Parent, note) {
		*s.Parent = ""
	}
	if !exists {
		pos := or(s.Position, "")
		if pos == "" {
			pos = t.atEnd("item", note)
		}
		t.exec(`INSERT INTO item (id, note, parent, section, text, checked, position, due, created, rev)
			VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)`, c.Row, note, or(s.Parent, ""), or(s.Section, ""), or(s.Text, ""),
			yes(s.Checked), pos, or(s.Due, ""), c.Time, t.next())
	} else {
		// A deleted item stays deleted, whatever else is changed, unless asked.
		t.exec(`UPDATE item SET text = coalesce(?, text), checked = coalesce(?, checked), parent = coalesce(?, parent),
			section = coalesce(?, section), position = coalesce(?, position), due = coalesce(?, due),
			deleted = CASE WHEN ? IS NULL THEN deleted WHEN ? THEN max(deleted, ?) ELSE 0 END, rev = ? WHERE id = ?`,
			s.Text, s.Checked, s.Parent, s.Section, s.Position, s.Due, s.Deleted, s.Deleted, t.now, t.next(), c.Row)
		if yes(s.Deleted) {
			t.exec("UPDATE item SET parent = '', rev = ? WHERE parent = ?", t.next(), c.Row)
			t.exec("UPDATE reminder SET deleted = ?, rev = ? WHERE item = ? AND deleted = 0", t.now, t.next(), c.Row)
		}
	}
	t.touch(note, c.Time)
	return Result{Status: OK}
}

// mayHaveParent keeps items to one level below another.
func (t *tx) mayHaveParent(id, parent, note string) bool {
	var one int
	return id != parent &&
		t.get([]any{&one}, "SELECT 1 FROM item WHERE id = ? AND note = ? AND parent = '' AND deleted = 0", parent, note) &&
		!t.get([]any{&one}, "SELECT 1 FROM item WHERE parent = ?", id)
}

func (t *tx) atEnd(table, note string) string {
	var last string
	t.get([]any{&last}, "SELECT coalesce(max(position), '') FROM "+table+" WHERE note = ?", note)
	return position.Between(last, "")
}

func (t *tx) section(c Change) Result {
	s := c.Set
	var note string
	exists := t.get([]any{&note}, "SELECT note FROM section WHERE id = ?", c.Row)
	if !exists {
		if s.Note == nil || s.Name == nil || yes(s.Deleted) {
			return Result{Status: Gone}
		}
		note = *s.Note
	} else if s.Note != nil && *s.Note != note {
		return invalid("a section can't move to another note")
	}
	if has, _ := t.has(note); !has {
		return Result{Status: Gone}
	}
	if !exists {
		pos := or(s.Position, "")
		if pos == "" {
			pos = t.atEnd("section", note)
		}
		t.exec("INSERT INTO section (id, note, name, position, rev) VALUES (?, ?, ?, ?, ?)", c.Row, note, *s.Name, pos, t.next())
	} else {
		t.exec(`UPDATE section SET name = coalesce(?, name), position = coalesce(?, position),
			deleted = CASE WHEN ? THEN max(deleted, ?) ELSE deleted END, rev = ? WHERE id = ?`,
			s.Name, s.Position, yes(s.Deleted), t.now, t.next(), c.Row)
		if yes(s.Deleted) {
			t.exec("UPDATE item SET section = '', rev = ? WHERE section = ?", t.next(), c.Row)
		}
	}
	t.touch(note, c.Time)
	return Result{Status: OK}
}

func (t *tx) member(c Change) Result {
	s := c.Set
	if has, _ := t.has(c.Row); !has {
		return Result{Status: Gone}
	}
	t.exec(`UPDATE member SET pinned = coalesce(?, pinned), color = coalesce(?, color), archived = coalesce(?, archived),
		rev = ? WHERE note = ? AND user = ?`, s.Pinned, s.Color, s.Archived, t.next(), c.Row, t.user)
	for label, on := range s.Labels {
		if !on {
			t.exec("DELETE FROM note_label WHERE note = ? AND label = ?", c.Row, t.liveLabel(label))
		} else if id := t.liveLabel(label); id != "" {
			t.exec("INSERT OR IGNORE INTO note_label VALUES (?, ?)", c.Row, id)
		}
	}
	return Result{Status: OK}
}

func (t *tx) share(c Change) Result {
	s := c.Set
	if s.User == nil || s.Member == nil {
		return invalid("share needs user and member")
	}
	has, owner := t.has(c.Row)
	if !has {
		return Result{Status: Gone}
	}
	var id string
	found := t.get([]any{&id}, "SELECT id FROM user WHERE name = ?", *s.User)
	if !owner && (!found || id != t.user || *s.Member) {
		return Result{Status: Denied} // others may only leave
	}
	if !found {
		return invalid("no user named %q", *s.User)
	}
	if id == t.user && owner {
		return invalid("the owner always has the note")
	}
	var n int64
	if *s.Member {
		n = t.exec(`INSERT INTO member (note, user, since, rev) VALUES (?1, ?2, ?3, ?3)
			ON CONFLICT DO UPDATE SET removed = 0, since = ?3, rev = ?3 WHERE removed != 0`, c.Row, id, t.next())
	} else {
		n = t.exec("UPDATE member SET removed = ?, rev = ? WHERE note = ? AND user = ? AND removed = 0", t.now, t.next(), c.Row, id)
		// Marked, not removed: they may be given the note again before their app asks.
		t.exec("UPDATE reminder SET deleted = ?, rev = ? WHERE note = ? AND user = ? AND deleted = 0", t.now, t.next(), c.Row, id)
	}
	if n > 0 {
		// The others see who has it, but it wasn't edited.
		t.exec("UPDATE note SET rev = ? WHERE id = ?", t.next(), c.Row)
	}
	return Result{Status: OK}
}

// liveLabel finds this user's label, following one that was merged into another.
func (t *tx) liveLabel(id string) string {
	for range 100 {
		var into string
		var deleted int64
		if !t.get([]any{&into, &deleted}, "SELECT into_id, deleted FROM label WHERE id = ? AND user = ?", id, t.user) {
			return ""
		}
		if deleted == 0 {
			return id
		}
		id = into
	}
	return ""
}

func (t *tx) label(c Change) Result {
	s := c.Set
	var owner string
	exists := t.get([]any{&owner}, "SELECT user FROM label WHERE id = ?", c.Row)
	if exists && owner != t.user || !exists && (s.Name == nil || yes(s.Deleted)) {
		return Result{Status: Gone}
	}
	id := c.Row
	if !exists {
		t.exec("INSERT INTO label (id, user, name, rev) VALUES (?, ?, ?, ?)", id, t.user, strings.TrimSpace(*s.Name), t.next())
	} else if id = t.liveLabel(id); id == "" {
		return Result{Status: Gone}
	}
	if yes(s.Deleted) {
		t.dropLabel(id, "")
		return Result{Status: OK}
	}
	if s.Name == nil {
		return Result{Status: OK}
	}
	name := strings.TrimSpace(*s.Name)
	t.exec("UPDATE label SET name = ?, rev = ? WHERE id = ?", name, t.next(), id)

	// Two devices can each make the same label while offline: the one that was
	// here first stays, and takes over the other's notes.
	for _, other := range t.strings("SELECT id FROM label WHERE user = ? AND deleted = 0 AND id != ?", t.user, id) {
		var n string
		if t.get([]any{&n}, "SELECT name FROM label WHERE id = ?", other); strings.EqualFold(n, name) {
			t.dropLabel(id, other)
			break
		}
	}
	return Result{Status: OK}
}

// dropLabel deletes a label, moving its notes to another if there is one.
func (t *tx) dropLabel(id, into string) {
	t.exec("UPDATE member SET rev = ? WHERE user = ? AND note IN (SELECT note FROM note_label WHERE label = ?)", t.next(), t.user, id)
	if into != "" {
		t.exec("INSERT OR IGNORE INTO note_label SELECT note, ? FROM note_label WHERE label = ?", into, id)
	}
	t.exec("DELETE FROM note_label WHERE label = ?", id)
	t.exec("UPDATE label SET deleted = ?, into_id = ?, rev = ? WHERE id = ?", t.now, into, t.next(), id)
}

func (t *tx) reminder(c Change) Result {
	s := c.Set
	var note, user string
	exists := t.get([]any{&note, &user}, "SELECT note, user FROM reminder WHERE id = ?", c.Row)
	if !exists {
		if s.Note == nil || s.Time == nil || yes(s.Deleted) {
			return Result{Status: Gone}
		}
		note, user = *s.Note, t.user
	}
	if has, _ := t.has(note); !has || user != t.user {
		return Result{Status: Gone}
	}
	if !exists {
		if item := or(s.Item, ""); item != "" {
			var one int
			if !t.get([]any{&one}, "SELECT 1 FROM item WHERE id = ? AND note = ? AND deleted = 0", item, note) {
				return Result{Status: Gone}
			}
		}
		t.exec("INSERT INTO reminder (id, user, note, item, time, done, rev) VALUES (?, ?, ?, ?, ?, ?, ?)",
			c.Row, t.user, note, or(s.Item, ""), *s.Time, yes(s.Done), t.next())
		return Result{Status: OK}
	}
	t.exec(`UPDATE reminder SET time = coalesce(?, time), done = coalesce(?, done),
		deleted = CASE WHEN ? THEN max(deleted, ?) ELSE deleted END, rev = ? WHERE id = ?`,
		s.Time, s.Done, yes(s.Deleted), t.now, t.next(), c.Row)
	return Result{Status: OK}
}

const day = int64(24 * time.Hour / time.Millisecond)

// Clean empties the trash after 30 days, and forgets deletions after 90. An app
// that was away since before the horizon loads everything again.
func (s *Syncer) Clean(ctx context.Context) error {
	return s.write(ctx, "", func(t *tx) bool {
		for _, id := range t.strings("SELECT id FROM note WHERE deleted = 0 AND trashed != 0 AND trashed < ?", t.now-30*day) {
			t.deleteNote(id)
		}
		old := t.now - 90*day
		forget := func(table, where string) {
			t.exec("UPDATE meta SET horizon = max(horizon, coalesce((SELECT max(rev) FROM "+table+" WHERE "+where+"), 0))", old)
			t.exec("DELETE FROM "+table+" WHERE "+where, old)
		}
		for _, table := range []string{"reminder", "item", "section", "label"} {
			forget(table, "deleted != 0 AND deleted < ?")
		}
		t.exec(`DELETE FROM note_label WHERE (note, label) IN (SELECT nl.note, nl.label FROM note_label nl
			JOIN label l ON l.id = nl.label JOIN member m ON m.note = nl.note AND m.user = l.user
			WHERE m.removed != 0 AND m.removed < ?)`, old)
		forget("member", "removed != 0 AND removed < ?")
		forget("note", "deleted != 0 AND deleted < ? AND NOT EXISTS (SELECT 1 FROM member WHERE member.note = note.id)")
		t.exec("DELETE FROM change_seen WHERE time < ?", t.now-365*day)
		return true
	})
}
