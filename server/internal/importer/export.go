// Copyright 2026 defsub
// SPDX-License-Identifier: AGPL-3.0-or-later

package importer

import (
	"archive/zip"
	"cmp"
	"encoding/json"
	"fmt"
	"io"
	"slices"
	"strings"
	"time"

	"memillo.app/server/internal/syncer"
)

// Export writes a zip with a Markdown file for each note, and memillo.json with
// every row, for programs.
func Export(w io.Writer, c *syncer.Changes) error {
	z := zip.NewWriter(w)
	j, err := z.Create("memillo.json")
	if err != nil {
		return err
	}
	e := json.NewEncoder(j)
	e.SetIndent("", "  ")
	e.SetEscapeHTML(false)
	if err := e.Encode(c); err != nil {
		return err
	}

	labels := map[string]string{}
	for _, l := range c.Labels {
		labels[l.ID] = l.Name
	}
	members := map[string]syncer.Member{}
	for _, m := range c.Members {
		members[m.Note] = m
	}
	items, sections := map[string][]syncer.Item{}, map[string][]syncer.Section{}
	for _, i := range c.Items {
		if !i.Deleted {
			items[i.Note] = append(items[i.Note], i)
		}
	}
	for _, s := range c.Sections {
		if !s.Deleted {
			sections[s.Note] = append(sections[s.Note], s)
		}
	}
	used := map[string]bool{}
	for _, n := range c.Notes {
		m := members[n.ID]
		dir := "notes/"
		if n.Trashed != 0 {
			dir = "trash/"
		} else if m.Archived {
			dir = "archive/"
		}
		f, err := z.CreateHeader(&zip.FileHeader{Name: fileName(dir, n, used), Method: zip.Deflate, Modified: time.UnixMilli(n.Changed)})
		if err != nil {
			return err
		}
		var names []string
		for _, id := range m.Labels {
			names = append(names, labels[id])
		}
		if _, err := io.WriteString(f, markdown(n, m, names, items[n.ID], sections[n.ID])); err != nil {
			return err
		}
	}
	return z.Close()
}

func fileName(dir string, n syncer.Note, used map[string]bool) string {
	name := strings.Map(func(r rune) rune {
		if r < ' ' || strings.ContainsRune(`/\:*?"<>|`, r) {
			return '-'
		}
		return r
	}, nameOf(syncer.Imported{Title: n.Title, Body: n.Body}))
	name = strings.Trim(name, " .-")
	if name == "" {
		name = "Untitled"
	}
	full := dir + name + ".md"
	for i := 2; used[strings.ToLower(full)]; i++ {
		full = fmt.Sprintf("%s%s (%d).md", dir, name, i)
	}
	used[strings.ToLower(full)] = true
	return full
}

func markdown(n syncer.Note, m syncer.Member, labels []string, items []syncer.Item, sections []syncer.Section) string {
	var b strings.Builder
	quote := func(s string) string { q, _ := json.Marshal(s); return string(q) } // also valid YAML
	stamp := func(ms int64) string { return time.UnixMilli(ms).UTC().Format(time.RFC3339) }
	fmt.Fprintf(&b, "---\ntitle: %s\ncreated: %s\nchanged: %s\n", quote(n.Title), stamp(n.Created), stamp(n.Changed))
	if len(labels) > 0 {
		q := make([]string, len(labels))
		for i, l := range labels {
			q[i] = quote(l)
		}
		fmt.Fprintf(&b, "labels: [%s]\n", strings.Join(q, ", "))
	}
	if m.Color != "" {
		fmt.Fprintf(&b, "color: %s\n", m.Color)
	}
	if m.Pinned {
		b.WriteString("pinned: true\n")
	}
	b.WriteString("---\n\n")
	if n.Body != "" {
		b.WriteString(n.Body + "\n")
	}

	slices.SortStableFunc(items, func(a, b syncer.Item) int {
		return cmp.Or(cmp.Compare(a.Position, b.Position), cmp.Compare(a.ID, b.ID))
	})
	slices.SortStableFunc(sections, func(a, b syncer.Section) int {
		return cmp.Or(cmp.Compare(a.Position, b.Position), cmp.Compare(a.ID, b.ID))
	})
	line := func(i syncer.Item, indent string) {
		box, due := " ", ""
		if i.Checked {
			box = "x"
		}
		if i.Due != "" {
			due = " (due " + i.Due + ")"
		}
		fmt.Fprintf(&b, "%s- [%s] %s%s\n", indent, box, strings.ReplaceAll(i.Text, "\n", "\n"+indent+"  "), due)
	}
	list := func(section string) {
		for _, i := range items {
			if i.Parent == "" && i.Section == section {
				line(i, "")
				for _, c := range items {
					if c.Parent == i.ID {
						line(c, "    ")
					}
				}
			}
		}
	}
	list("")
	for _, s := range sections {
		fmt.Fprintf(&b, "\n## %s\n\n", s.Name)
		list(s.ID)
	}
	return b.String()
}
