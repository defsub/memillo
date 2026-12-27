// Copyright 2026 defsub
// SPDX-License-Identifier: AGPL-3.0-or-later

package syncer

import (
	"context"
	"crypto/sha256"
	"encoding/hex"
	"fmt"
	"strings"

	"memillo.app/server/internal/position"
	"memillo.app/server/internal/store"
)

// Imported is a note from another app.
type Imported struct {
	Key      string // names it in its source, so that it's never imported twice
	Kind     string
	Title    string
	Body     string
	Items    []ImportedItem
	Labels   []string
	Color    string
	Pinned   bool
	Archived bool
	Trashed  bool
	Created  int64
	Changed  int64
	Remind   int64 // 0 for no reminder
}

type ImportedItem struct {
	Text    string
	Checked bool
	Due     string
	Under   bool // belongs to the last item before it that doesn't
}

// Refused is a note that couldn't be imported.
type Refused struct {
	Name  string `json:"name"`
	Error string `json:"error"`
}

// madeID is always the same for the same words.
func madeID(words ...string) string {
	h := sha256.Sum256([]byte(strings.Join(words, "\x00")))
	h[6] = h[6]&0x0f | 0x80 // version 8: made in a way of our own
	h[8] = h[8]&0x3f | 0x80
	s := hex.EncodeToString(h[:16])
	return s[:8] + "-" + s[8:12] + "-" + s[12:16] + "-" + s[16:20] + "-" + s[20:]
}

func (n *Imported) problem() string {
	switch {
	case len(n.Body) > maxBody:
		return fmt.Sprintf("the text is longer than %d bytes", maxBody)
	case !colorRE.MatchString(n.Color):
		return "unknown color"
	}
	for _, i := range n.Items {
		if len(i.Text) > maxText {
			return fmt.Sprintf("an item is longer than %d bytes", maxText)
		}
	}
	return ""
}

// Import adds notes that aren't there yet, all in one transaction. One that was
// imported before is skipped, also if it was edited or deleted since.
func (s *Syncer) Import(ctx context.Context, user, source string, notes []Imported) (added, skipped int, refused []Refused, err error) {
	refused = []Refused{}
	err = s.write(ctx, user, func(t *tx) bool {
		labels := map[string]string{}
		label := func(name string) string {
			name = strings.TrimSpace(name)
			if len(name) > maxName {
				name = strings.ToValidUTF8(name[:maxName], "")
			}
			key := strings.ToLower(name)
			if labels[key] == "" {
				id := ""
				for _, other := range t.strings("SELECT id FROM label WHERE user = ? AND deleted = 0", user) {
					var n string
					if t.get([]any{&n}, "SELECT name FROM label WHERE id = ?", other); strings.EqualFold(n, name) {
						id = other
					}
				}
				if id == "" {
					id = store.NewID()
					t.exec("INSERT INTO label (id, user, name, rev) VALUES (?, ?, ?, ?)", id, user, name, t.next())
				}
				labels[key] = id
			}
			return labels[key]
		}
		for _, n := range notes {
			id := madeID("import", user, source, n.Key)
			var there int
			if t.get([]any{&there}, "SELECT 1 FROM note WHERE id = ?", id) {
				skipped++
				continue
			}
			if msg := n.problem(); msg != "" {
				refused = append(refused, Refused{n.Title, msg})
				continue
			}
			title := strings.Join(strings.Fields(n.Title), " ")
			body := strings.ReplaceAll(n.Body, "\r\n", "\n")
			if len(title) > maxName {
				// Too long for a title, so it goes in the text, where none of it is lost.
				body = strings.TrimSpace(title + "\n\n" + body)
				title = strings.ToValidUTF8(title[:200], "") + "…"
			}
			if n.Created <= 0 || n.Created > t.now {
				n.Created = t.now
			}
			n.Changed = min(max(n.Changed, n.Created), t.now)
			t.newNote(id, n.Created, n.Kind, title, body, "")
			trashed := int64(0)
			if n.Trashed {
				trashed = t.now // its 30 days begin now
			}
			t.exec("UPDATE note SET changed = ?, trashed = ? WHERE id = ?", n.Changed, trashed, id)
			t.exec("UPDATE member SET pinned = ?, color = ?, archived = ? WHERE note = ? AND user = ?",
				n.Pinned, n.Color, n.Archived, id, user)
			pos, parent, item := "", "", ""
			for i, x := range n.Items {
				item = madeID("import item", id, fmt.Sprint(i))
				pos = position.Between(pos, "")
				under := ""
				if x.Under {
					under = parent
				} else {
					parent = item
				}
				t.exec(`INSERT INTO item (id, note, parent, section, text, checked, position, due, created, rev)
					VALUES (?, ?, ?, '', ?, ?, ?, ?, ?, ?)`, item, id, under, x.Text, x.Checked, pos, x.Due, n.Created, t.next())
			}
			for _, name := range n.Labels {
				if strings.TrimSpace(name) != "" {
					t.exec("INSERT OR IGNORE INTO note_label VALUES (?, ?)", id, label(name))
				}
			}
			if n.Remind > t.now && !n.Trashed {
				t.exec("INSERT INTO reminder (id, user, note, item, time, done, rev) VALUES (?, ?, ?, '', ?, 0, ?)",
					store.NewID(), user, id, n.Remind, t.next())
			}
			added++
			if t.err != nil {
				return false
			}
		}
		return true
	})
	return added, skipped, refused, err
}
