// Copyright 2026 defsub
// SPDX-License-Identifier: AGPL-3.0-or-later

package syncer

import (
	"context"
	"database/sql"
	"encoding/json"
	"errors"
	"strings"
)

type Note struct {
	ID      string   `json:"id"`
	Owner   string   `json:"owner"`
	Members []string `json:"members"` // everyone else who has it
	Kind    string   `json:"kind"`
	Title   string   `json:"title"`
	Body    string   `json:"body"`
	Created int64    `json:"created"`
	Changed int64    `json:"changed"`
	Trashed int64    `json:"trashed"`
	CopyOf  string   `json:"copy_of,omitempty"`
}

type Item struct {
	ID       string `json:"id"`
	Note     string `json:"note"`
	Parent   string `json:"parent"`
	Section  string `json:"section"`
	Text     string `json:"text"`
	Checked  bool   `json:"checked"`
	Position string `json:"position"`
	Due      string `json:"due"`
	Created  int64  `json:"created"`
	Deleted  bool   `json:"deleted"`
}

type Section struct {
	ID       string `json:"id"`
	Note     string `json:"note"`
	Name     string `json:"name"`
	Position string `json:"position"`
	Deleted  bool   `json:"deleted"`
}

// Member is what is the user's own about a note.
type Member struct {
	Note     string   `json:"note"`
	Pinned   bool     `json:"pinned"`
	Color    string   `json:"color"`
	Archived bool     `json:"archived"`
	Labels   []string `json:"labels"`
}

type Label struct {
	ID      string `json:"id"`
	Name    string `json:"name"`
	Into    string `json:"into,omitempty"` // when deleted as the double of another
	Deleted bool   `json:"deleted"`
}

type Reminder struct {
	ID      string `json:"id"`
	Note    string `json:"note"`
	Item    string `json:"item"`
	Time    int64  `json:"time"`
	Done    bool   `json:"done"`
	Deleted bool   `json:"deleted"`
}

// Changes is every row that changed after a rev, as it is now.
type Changes struct {
	Epoch string `json:"epoch"`
	Rev   int64  `json:"rev"`
	Reset bool   `json:"reset"` // this is everything: replace all rows, keep unsent changes

	Notes     []Note     `json:"notes"`
	Items     []Item     `json:"items"`
	Sections  []Section  `json:"sections"`
	Members   []Member   `json:"members"`
	Labels    []Label    `json:"labels"`
	Reminders []Reminder `json:"reminders"`
	Gone      []string   `json:"gone"` // notes to drop, with all that's in them
}

func (c *Changes) Empty() bool {
	return !c.Reset && len(c.Notes)+len(c.Items)+len(c.Sections)+len(c.Members)+len(c.Labels)+len(c.Reminders)+len(c.Gone) == 0
}

// all runs a query and scans every row. It never returns nil without an error,
// so the JSON is always a list.
func all[T any](q *sql.Tx, scan func(*sql.Rows, *T) error, query string, args ...any) ([]T, error) {
	rows, err := q.Query(query, args...)
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	list := []T{}
	for rows.Next() {
		var v T
		if err := scan(rows, &v); err != nil {
			return nil, err
		}
		list = append(list, v)
	}
	return list, rows.Err()
}

func names(s string) []string {
	list := []string{}
	json.Unmarshal([]byte(s), &list)
	return list
}

const noteColumns = `n.id, (SELECT name FROM user WHERE id = n.owner),
	(SELECT json_group_array(name) FROM (SELECT u.name FROM member o JOIN user u ON u.id = o.user
		WHERE o.note = n.id AND o.removed = 0 AND o.user != n.owner ORDER BY u.name)),
	n.kind, n.title, n.body, n.created, n.changed, n.trashed, n.copy_of`

func scanNote(r *sql.Rows, n *Note) error {
	var members string
	err := r.Scan(&n.ID, &n.Owner, &members, &n.Kind, &n.Title, &n.Body, &n.Created, &n.Changed, &n.Trashed, &n.CopyOf)
	n.Members = names(members)
	return err
}

const itemColumns = "i.id, i.note, i.parent, i.section, i.text, i.checked, i.position, i.due, i.created, i.deleted != 0"

func scanItem(r *sql.Rows, i *Item) error {
	return r.Scan(&i.ID, &i.Note, &i.Parent, &i.Section, &i.Text, &i.Checked, &i.Position, &i.Due, &i.Created, &i.Deleted)
}

const memberColumns = `m.note, m.pinned, m.color, m.archived,
	(SELECT json_group_array(id) FROM (SELECT l.id FROM note_label nl JOIN label l ON l.id = nl.label
		WHERE nl.note = m.note AND l.user = m.user AND l.deleted = 0 ORDER BY l.id))`

func scanMember(r *sql.Rows, m *Member) error {
	var labels string
	err := r.Scan(&m.Note, &m.Pinned, &m.Color, &m.Archived, &labels)
	m.Labels = names(labels)
	return err
}

func scanSection(r *sql.Rows, s *Section) error {
	return r.Scan(&s.ID, &s.Note, &s.Name, &s.Position, &s.Deleted)
}

func (s *Syncer) read(ctx context.Context, f func(q *sql.Tx) error) error {
	q, err := s.store.Read.BeginTx(ctx, &sql.TxOptions{ReadOnly: true})
	if err != nil {
		return err
	}
	defer q.Rollback()
	return f(q)
}

// Since returns what changed after a rev, for this user. With no epoch, or one
// that isn't this database's (it was restored from a backup), it's everything.
func (s *Syncer) Since(ctx context.Context, user, epoch string, after int64) (*Changes, error) {
	c := &Changes{}
	err := s.read(ctx, func(q *sql.Tx) (err error) {
		var horizon int64
		if err := q.QueryRow("SELECT epoch, rev, horizon FROM meta").Scan(&c.Epoch, &c.Rev, &horizon); err != nil {
			return err
		}
		if epoch != c.Epoch || after <= 0 || after < horizon || after > c.Rev {
			c.Reset, after = true, -1
		}

		// A note newly shared with the user is sent whole.
		const where = ` JOIN member m ON m.note = %.note AND m.user = ?1 AND m.removed = 0 WHERE (%.rev > ?2 OR m.since > ?2)`
		in := func(t string) string { return strings.ReplaceAll(where, "%", t) }

		if c.Notes, err = all(q, scanNote, "SELECT "+noteColumns+` FROM member m JOIN note n ON n.id = m.note
			WHERE m.user = ?1 AND m.removed = 0 AND (n.rev > ?2 OR m.since > ?2) ORDER BY n.id`, user, after); err != nil {
			return err
		}
		// Deleted items too, with their text: the apps suggest from them.
		if c.Items, err = all(q, scanItem, "SELECT "+itemColumns+" FROM item i"+in("i")+" ORDER BY i.id", user, after); err != nil {
			return err
		}
		if c.Sections, err = all(q, scanSection, "SELECT s.id, s.note, s.name, s.position, s.deleted != 0 FROM section s"+in("s")+
			" ORDER BY s.id", user, after); err != nil {
			return err
		}
		if c.Members, err = all(q, scanMember, "SELECT "+memberColumns+` FROM member m
			WHERE m.user = ?1 AND m.removed = 0 AND m.rev > ?2 ORDER BY m.note`, user, after); err != nil {
			return err
		}
		if c.Labels, err = all(q, func(r *sql.Rows, l *Label) error { return r.Scan(&l.ID, &l.Name, &l.Into, &l.Deleted) },
			"SELECT id, name, into_id, deleted != 0 FROM label WHERE user = ? AND rev > ? ORDER BY id", user, after); err != nil {
			return err
		}
		if c.Reminders, err = all(q, func(r *sql.Rows, m *Reminder) error {
			return r.Scan(&m.ID, &m.Note, &m.Item, &m.Time, &m.Done, &m.Deleted)
		}, "SELECT id, note, item, time, done, deleted != 0 FROM reminder WHERE user = ? AND rev > ? ORDER BY id", user, after); err != nil {
			return err
		}
		c.Gone = []string{}
		if !c.Reset {
			c.Gone, err = all(q, func(r *sql.Rows, id *string) error { return r.Scan(id) },
				"SELECT note FROM member WHERE user = ? AND removed != 0 AND rev > ? ORDER BY note", user, after)
		}
		return err
	})
	return c, err
}

// FullNote is a note with everything in it, for the REST endpoints.
type FullNote struct {
	Note
	Pinned   bool      `json:"pinned"`
	Color    string    `json:"color"`
	Archived bool      `json:"archived"`
	Labels   []string  `json:"labels"`
	Items    []Item    `json:"items"`
	Sections []Section `json:"sections"`
}

var ErrNotFound = errors.New("not found")

func (s *Syncer) Note(ctx context.Context, user, id string) (*FullNote, error) {
	list, err := s.notes(ctx, user, "n.id = ?2", "n.id", id)
	if err != nil {
		return nil, err
	}
	if len(list) == 0 {
		return nil, ErrNotFound
	}
	return &list[0], nil
}

// Filter chooses notes; by default those neither archived nor in the trash.
type Filter struct {
	Archived, Trashed bool
	Label             string
}

func (s *Syncer) Notes(ctx context.Context, user string, f Filter) ([]FullNote, error) {
	where := "(n.trashed != 0) = ?2 AND (?2 OR m.archived = ?3)"
	args := []any{f.Trashed, f.Archived}
	if f.Label != "" {
		where += ` AND EXISTS (SELECT 1 FROM note_label nl JOIN label l ON l.id = nl.label
			WHERE nl.note = n.id AND l.user = ?1 AND l.id = ?4)`
		args = append(args, f.Label)
	}
	return s.notes(ctx, user, where, "m.pinned DESC, n.changed DESC, n.id", args...)
}

// Search finds notes with all of the words, or words that start with them.
func (s *Syncer) Search(ctx context.Context, user, text string) ([]FullNote, error) {
	var words []string
	for _, w := range strings.Fields(text) {
		words = append(words, `"`+strings.ReplaceAll(w, `"`, `""`)+`"*`)
	}
	if len(words) == 0 {
		return []FullNote{}, nil
	}
	return s.notes(ctx, user, "n.trashed = 0 AND n.n IN (SELECT rowid FROM search WHERE search MATCH ?2)",
		"n.changed DESC, n.id", strings.Join(words, " "))
}

func (s *Syncer) notes(ctx context.Context, user, where, order string, args ...any) ([]FullNote, error) {
	list := []FullNote{}
	err := s.read(ctx, func(q *sql.Tx) error {
		args := append([]any{user}, args...)
		from := " FROM member m JOIN note n ON n.id = m.note WHERE m.user = ?1 AND m.removed = 0 AND " + where
		notes, err := all(q, scanNote, "SELECT "+noteColumns+from+" ORDER BY "+order, args...)
		if err != nil {
			return err
		}
		members, err := all(q, scanMember, "SELECT "+memberColumns+from, args...)
		if err != nil {
			return err
		}
		ids := " IN (SELECT n.id" + from + ")"
		items, err := all(q, scanItem, "SELECT "+itemColumns+" FROM item i WHERE i.deleted = 0 AND i.note"+ids+
			" ORDER BY i.position, i.id", args...)
		if err != nil {
			return err
		}
		sections, err := all(q, scanSection, "SELECT s.id, s.note, s.name, s.position, false FROM section s WHERE s.deleted = 0 AND s.note"+ids+
			" ORDER BY s.position, s.id", args...)
		if err != nil {
			return err
		}
		at := map[string]int{}
		for i, n := range notes {
			at[n.ID] = i
			list = append(list, FullNote{Note: n, Items: []Item{}, Sections: []Section{}})
		}
		for _, m := range members {
			n := &list[at[m.Note]]
			n.Pinned, n.Color, n.Archived, n.Labels = m.Pinned, m.Color, m.Archived, m.Labels
		}
		for _, i := range items {
			n := &list[at[i.Note]]
			n.Items = append(n.Items, i)
		}
		for _, x := range sections {
			n := &list[at[x.Note]]
			n.Sections = append(n.Sections, x)
		}
		return nil
	})
	return list, err
}

func (s *Syncer) Labels(ctx context.Context, user string) (list []Label, err error) {
	err = s.read(ctx, func(q *sql.Tx) error {
		list, err = all(q, func(r *sql.Rows, l *Label) error { return r.Scan(&l.ID, &l.Name) },
			"SELECT id, name FROM label WHERE user = ? AND deleted = 0 ORDER BY name COLLATE NOCASE", user)
		return err
	})
	return list, err
}

type Version struct {
	Title string `json:"title"`
	Body  string `json:"body"`
	Time  int64  `json:"time"` // when it was replaced
	User  string `json:"user"` // by whom
}

// Versions are the note's earlier texts, the newest first.
func (s *Syncer) Versions(ctx context.Context, user, note string) (list []Version, err error) {
	err = s.read(ctx, func(q *sql.Tx) error {
		var one int
		err := q.QueryRow("SELECT 1 FROM member WHERE note = ? AND user = ? AND removed = 0", note, user).Scan(&one)
		if errors.Is(err, sql.ErrNoRows) {
			return ErrNotFound
		} else if err != nil {
			return err
		}
		list, err = all(q, func(r *sql.Rows, v *Version) error { return r.Scan(&v.Title, &v.Body, &v.Time, &v.User) },
			`SELECT v.title, v.body, v.time, coalesce((SELECT name FROM user WHERE id = v.user), '')
			FROM note_version v WHERE v.note = ? ORDER BY v.n DESC`, note)
		return err
	})
	return list, err
}
