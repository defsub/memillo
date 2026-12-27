// Copyright 2026 defsub
// SPDX-License-Identifier: AGPL-3.0-or-later

package api

import (
	"encoding/json"
	"net/http"
	"strings"

	"memillo.app/server/internal/auth"
	"memillo.app/server/internal/store"
	"memillo.app/server/internal/syncer"
)

func (s *Server) notes(r *http.Request, u *auth.Session) (any, error) {
	q := r.URL.Query()
	return s.sync.Notes(r.Context(), u.User.ID, syncer.Filter{
		Archived: q.Get("archived") == "true", Trashed: q.Get("trashed") == "true", Label: q.Get("label"),
	})
}

func (s *Server) note(r *http.Request, u *auth.Session) (any, error) {
	return s.sync.Note(r.Context(), u.User.ID, r.PathValue("id"))
}

// newItem is an item in a request: an object, or only its text.
type newItem struct{ syncer.Set }

func (i *newItem) UnmarshalJSON(b []byte) error {
	var text string
	if json.Unmarshal(b, &text) == nil {
		i.Text = &text
		return nil
	}
	return json.Unmarshal(b, &i.Set)
}

func itemChanges(note string, items []newItem) []syncer.Change {
	var list []syncer.Change
	for _, i := range items {
		i.Note = &note
		list = append(list, syncer.Change{Type: "item", Row: store.NewID(), Set: i.Set})
	}
	return list
}

// split sorts a note's fields into the note's own and the user's own.
func split(id string, base *string, in syncer.Set) []syncer.Change {
	var list []syncer.Change
	if in.Kind != nil || in.Title != nil || in.Body != nil || in.Trashed != nil {
		list = append(list, syncer.Change{Type: "note", Row: id, Base: base,
			Set: syncer.Set{Kind: in.Kind, Title: in.Title, Body: in.Body, Trashed: in.Trashed}})
	}
	if in.Pinned != nil || in.Color != nil || in.Archived != nil || in.Labels != nil {
		list = append(list, syncer.Change{Type: "member", Row: id,
			Set: syncer.Set{Pinned: in.Pinned, Color: in.Color, Archived: in.Archived, Labels: in.Labels}})
	}
	return list
}

func (s *Server) addNote(r *http.Request, u *auth.Session) (any, error) {
	var in struct {
		syncer.Set
		Items []newItem
	}
	if err := body(r, &in); err != nil {
		return nil, err
	}
	if in.Kind == nil {
		kind := "text"
		if in.Items != nil {
			kind = "list"
		}
		in.Kind = &kind
	}
	id := store.NewID()
	if _, err := s.apply(r, u, append(split(id, nil, in.Set), itemChanges(id, in.Items)...)...); err != nil {
		return nil, err
	}
	return s.sync.Note(r.Context(), u.User.ID, id)
}

func (s *Server) editNote(r *http.Request, u *auth.Session) (any, error) {
	var in struct {
		syncer.Set
		Base *string
	}
	if err := body(r, &in); err != nil {
		return nil, err
	}
	id := r.PathValue("id")
	results, err := s.apply(r, u, split(id, in.Base, in.Set)...)
	if err != nil {
		return nil, err
	}
	note, err := s.sync.Note(r.Context(), u.User.ID, id)
	if err != nil {
		return nil, err
	}
	copied := ""
	for _, x := range results {
		copied += x.Copy
	}
	return struct {
		*syncer.FullNote
		Copy string `json:"copy,omitempty"`
	}{note, copied}, nil
}

// deleteNote moves it to the trash, or with ?forever=true deletes it for good.
func (s *Server) deleteNote(r *http.Request, u *auth.Session) (any, error) {
	yes := true
	set := syncer.Set{Trashed: &yes}
	if r.URL.Query().Get("forever") == "true" {
		set = syncer.Set{Deleted: &yes}
	}
	_, err := s.apply(r, u, syncer.Change{Type: "note", Row: r.PathValue("id"), Set: set})
	return nil, err
}

// addItems takes one item, or several as {"items": [...]}.
func (s *Server) addItems(r *http.Request, u *auth.Session) (any, error) {
	var in struct {
		syncer.Set
		Items []newItem
	}
	if err := body(r, &in); err != nil {
		return nil, err
	}
	if in.Items == nil {
		if in.Text == nil || strings.TrimSpace(*in.Text) == "" {
			return nil, fail(http.StatusBadRequest, "text is needed")
		}
		in.Items = []newItem{{in.Set}}
	}
	id := r.PathValue("id")
	if _, err := s.apply(r, u, itemChanges(id, in.Items)...); err != nil {
		return nil, err
	}
	return s.sync.Note(r.Context(), u.User.ID, id)
}

func (s *Server) editItem(r *http.Request, u *auth.Session) (any, error) {
	var in syncer.Set
	if err := body(r, &in); err != nil {
		return nil, err
	}
	in.Note = nil // items are made with a POST
	_, err := s.apply(r, u, syncer.Change{Type: "item", Row: r.PathValue("id"), Set: in})
	return nil, err
}

func (s *Server) deleteItem(r *http.Request, u *auth.Session) (any, error) {
	yes := true
	_, err := s.apply(r, u, syncer.Change{Type: "item", Row: r.PathValue("id"), Set: syncer.Set{Deleted: &yes}})
	return nil, err
}

func (s *Server) versions(r *http.Request, u *auth.Session) (any, error) {
	return s.sync.Versions(r.Context(), u.User.ID, r.PathValue("id"))
}

func (s *Server) share(on bool) userHandler {
	return func(r *http.Request, u *auth.Session) (any, error) {
		name := r.PathValue("user")
		_, err := s.apply(r, u, syncer.Change{Type: "share", Row: r.PathValue("id"), Set: syncer.Set{User: &name, Member: &on}})
		return nil, err
	}
}

func (s *Server) labels(r *http.Request, u *auth.Session) (any, error) {
	return s.sync.Labels(r.Context(), u.User.ID)
}

func (s *Server) search(r *http.Request, u *auth.Session) (any, error) {
	return s.sync.Search(r.Context(), u.User.ID, r.URL.Query().Get("q"))
}
