// Copyright 2026 defsub
// SPDX-License-Identifier: AGPL-3.0-or-later

package importer

import (
	"cmp"
	"encoding/json"
	"fmt"
	"path"
	"slices"
	"strings"

	"memillo.app/server/internal/syncer"
)

// Keep's part of Google Takeout has a JSON file for each note. The folder's
// name depends on the language, so they are recognized by what's in them.

type keepFile struct {
	Title       string
	TextContent string
	ListContent []struct {
		Text      string
		IsChecked bool
	}
	Color       string
	IsPinned    bool
	IsArchived  bool
	IsTrashed   bool
	Edited      *int64 `json:"userEditedTimestampUsec"`
	Created     int64  `json:"createdTimestampUsec"`
	Labels      []struct{ Name string }
	Attachments []json.RawMessage
	Annotations []struct{ URL, Title string }
}

type keepNote struct {
	file string
	keepFile
}

type keep struct {
	all      []keepNote
	pictures []string
	failed   []syncer.Refused
}

var keepColors = map[string]string{
	"RED": "red", "ORANGE": "orange", "YELLOW": "yellow", "GREEN": "green", "TEAL": "teal",
	"BLUE": "blue", "CERULEAN": "blue", "PURPLE": "purple", "PINK": "pink", "BROWN": "brown", "GRAY": "gray",
}

func (k *keep) add(name string, b []byte) {
	if !strings.Contains(string(b), `"userEditedTimestampUsec"`) {
		return // Takeout has other JSON too
	}
	var n keepFile
	if err := json.Unmarshal(b, &n); err != nil {
		k.failed = append(k.failed, syncer.Refused{Name: path.Base(name), Error: "the file can't be read: " + err.Error()})
		return
	}
	if n.Edited != nil {
		k.all = append(k.all, keepNote{name, n})
	}
}

func (k *keep) notes() []syncer.Imported {
	slices.SortStableFunc(k.all, func(a, b keepNote) int { return cmp.Compare(a.file, b.file) })
	var list []syncer.Imported
	same := map[string]int{}
	for _, n := range k.all {
		// Notes have no id, but the time one was made, to the microsecond, stays
		// the same when it's edited. Old exports don't have it.
		key := fmt.Sprint(n.Created)
		if n.Created == 0 {
			key = path.Base(n.file)
		}
		if same[key]++; same[key] > 1 {
			key += fmt.Sprint(" ", same[key])
		}
		x := syncer.Imported{
			Key: key, Kind: "text", Title: n.Title, Body: n.TextContent, Color: keepColors[n.Color],
			Pinned: n.IsPinned, Archived: n.IsArchived, Trashed: n.IsTrashed,
			Created: n.Created / 1000, Changed: *n.Edited / 1000,
		}
		if x.Created == 0 {
			x.Created = x.Changed
		}
		if n.ListContent != nil {
			x.Kind = "list"
			for _, i := range n.ListContent {
				x.Items = append(x.Items, syncer.ImportedItem{Text: i.Text, Checked: i.IsChecked})
			}
		}
		for _, l := range n.Labels {
			x.Labels = append(x.Labels, l.Name)
		}
		// Links shown under a note are usually from its text; keep any that aren't.
		for _, a := range n.Annotations {
			if a.URL != "" && !strings.Contains(x.Body, a.URL) && !listHas(x.Items, a.URL) {
				x.Body = strings.TrimSpace(x.Body + "\n\n" + a.URL)
			}
		}
		if len(n.Attachments) > 0 {
			k.pictures = append(k.pictures, nameOf(x))
		}
		list = append(list, x)
	}
	return list
}

func listHas(items []syncer.ImportedItem, s string) bool {
	return slices.ContainsFunc(items, func(i syncer.ImportedItem) bool { return strings.Contains(i.Text, s) })
}

// nameOf is what to call a note in the report.
func nameOf(n syncer.Imported) string {
	for _, s := range []string{n.Title, n.Body} {
		if s = strings.TrimSpace(s); s != "" {
			line, _, _ := strings.Cut(s, "\n")
			if r := []rune(line); len(r) > 60 {
				return string(r[:60]) + "…"
			}
			return line
		}
	}
	return "Untitled"
}
