// Copyright 2026 defsub
// SPDX-License-Identifier: AGPL-3.0-or-later

package importer

import (
	"cmp"
	"path"
	"regexp"
	"slices"
	"strconv"
	"strings"
	"time"

	"memillo.app/server/internal/syncer"
)

// A JEX file is a tar of Markdown files. Each has a title, a body, and after
// the last empty line its properties, one of which says what it is.

const (
	joplinNote    = "1"
	joplinFolder  = "2"
	joplinTag     = "5"
	joplinNoteTag = "6"
)

type joplinRow struct {
	title, body string
	props       map[string]string
}

type joplin struct {
	rows     []joplinRow
	pictures []string
	failed   []syncer.Refused
}

func (j *joplin) add(name string, b []byte) {
	lines := strings.Split(strings.ReplaceAll(string(b), "\r\n", "\n"), "\n")
	r := joplinRow{props: map[string]string{}}
	i := len(lines) - 1
	for ; i >= 0 && strings.TrimSpace(lines[i]) != ""; i-- {
		k, v, ok := strings.Cut(lines[i], ":")
		if !ok {
			return // some other Markdown file
		}
		r.props[strings.TrimSpace(k)] = strings.TrimSpace(v)
	}
	if r.props["type_"] == "" {
		return
	}
	if i > 0 {
		r.title = lines[0]
		if i > 2 {
			r.body = strings.Join(lines[2:i], "\n")
		}
	}
	if r.props["encryption_applied"] == "1" {
		if r.props["type_"] == joplinNote {
			j.failed = append(j.failed, syncer.Refused{Name: path.Base(name), Error: "it's encrypted; let Joplin finish decrypting, then export again"})
		}
		return
	}
	j.rows = append(j.rows, r)
}

func (r joplinRow) time(names ...string) int64 {
	for _, n := range names {
		if t, err := time.Parse(time.RFC3339Nano, r.props[n]); err == nil && t.UnixMilli() > 0 {
			return t.UnixMilli()
		}
	}
	return 0
}

func (r joplinRow) millis(name string) int64 {
	n, _ := strconv.ParseInt(r.props[name], 10, 64)
	return n
}

var (
	resourceRE = regexp.MustCompile(`\]\(:/[0-9a-f]{32}|src=["']?:/[0-9a-f]{32}`)
	taskRE     = regexp.MustCompile(`^([ \t]*)[-*+] \[([ xX])\] ?(.*)$`)
)

func (j *joplin) notes() []syncer.Imported {
	folders, tags := map[string]joplinRow{}, map[string]string{}
	labels := map[string][]string{} // by note
	for _, r := range j.rows {
		switch r.props["type_"] {
		case joplinFolder:
			folders[r.props["id"]] = r
		case joplinTag:
			tags[r.props["id"]] = r.title
		}
	}
	for _, r := range j.rows {
		if r.props["type_"] == joplinNoteTag {
			labels[r.props["note_id"]] = append(labels[r.props["note_id"]], tags[r.props["tag_id"]])
		}
	}
	notebook := func(id string) string {
		var names []string
		for range 50 { // a broken export could go around in circles
			f, ok := folders[id]
			if !ok {
				break
			}
			names = append([]string{f.title}, names...)
			id = f.props["parent_id"]
		}
		return strings.Join(names, "/")
	}

	slices.SortStableFunc(j.rows, func(a, b joplinRow) int { return cmp.Compare(a.props["id"], b.props["id"]) })
	var list []syncer.Imported
	for _, r := range j.rows {
		if r.props["type_"] != joplinNote {
			continue
		}
		n := syncer.Imported{
			Key: r.props["id"], Kind: "text", Title: r.title, Body: r.body,
			Labels:  append([]string{notebook(r.props["parent_id"])}, labels[r.props["id"]]...),
			Created: r.time("user_created_time", "created_time"),
			Changed: r.time("user_updated_time", "updated_time"),
			Trashed: r.millis("deleted_time") > 0,
		}
		if r.props["is_todo"] == "1" {
			// The to-do is the title; its text stays with it.
			item := syncer.ImportedItem{Text: r.title, Checked: r.millis("todo_completed") > 0}
			if due := r.millis("todo_due"); due > 0 {
				item.Due = time.UnixMilli(due).Format(time.DateOnly)
				if !item.Checked {
					n.Remind = due
				}
			}
			n.Kind, n.Items = "list", []syncer.ImportedItem{item}
		} else if items := tasks(r.body); items != nil {
			n.Kind, n.Body, n.Items = "list", "", items
		}
		if resourceRE.MatchString(r.body) {
			j.pictures = append(j.pictures, nameOf(n))
		}
		list = append(list, n)
	}
	return list
}

// tasks turns a text of nothing but checkboxes into items, or returns nil.
func tasks(body string) []syncer.ImportedItem {
	var list []syncer.ImportedItem
	for _, line := range strings.Split(body, "\n") {
		if strings.TrimSpace(line) == "" {
			continue
		}
		m := taskRE.FindStringSubmatch(line)
		if m == nil {
			return nil
		}
		list = append(list, syncer.ImportedItem{Text: m[3], Checked: m[2] != " ", Under: m[1] != "" && len(list) > 0})
	}
	return list
}
