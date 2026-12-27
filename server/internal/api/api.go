// Copyright 2026 defsub
// SPDX-License-Identifier: AGPL-3.0-or-later

// Package api is the JSON API, described in docs/design/api.md.
package api

import (
	"context"
	"encoding/json"
	"errors"
	"io"
	"log/slog"
	"net"
	"net/http"
	"strconv"
	"strings"
	"time"

	"memillo.app/server/internal/auth"
	"memillo.app/server/internal/store"
	"memillo.app/server/internal/syncer"
)

const (
	maxRequest = 32 << 20
	maxChanges = 1000
	maxWait    = 50 * time.Second
)

type Server struct {
	auth  *auth.Auth
	sync  *syncer.Syncer
	fails *limiter
	codes *limiter

	// TrustProxy takes the client's address from X-Forwarded-For.
	TrustProxy bool
}

func New(a *auth.Auth, s *syncer.Syncer) *Server {
	return &Server{auth: a, sync: s, fails: newLimiter(10, 15*time.Minute), codes: newLimiter(20, 10*time.Minute)}
}

// failure is an answer other than success.
type failure struct {
	status  int
	message string
}

func (f failure) Error() string { return f.message }

func fail(status int, message string) error { return failure{status, message} }

type handler func(w http.ResponseWriter, r *http.Request) (any, error)
type userHandler func(r *http.Request, s *auth.Session) (any, error)

func (s *Server) Handler() http.Handler {
	mux := http.NewServeMux()
	open := func(pattern string, h handler) { mux.HandleFunc(pattern, answer(h)) }
	user := func(pattern string, h userHandler) {
		open(pattern, func(w http.ResponseWriter, r *http.Request) (any, error) {
			session, err := s.session(r)
			if err != nil {
				return nil, err
			}
			return h(r, session)
		})
	}
	// Not for personal API tokens, which could otherwise make more of themselves.
	account := func(pattern string, h userHandler) {
		user(pattern, func(r *http.Request, u *auth.Session) (any, error) {
			if u.Script {
				return nil, fail(http.StatusForbidden, "an API token can't do this")
			}
			return h(r, u)
		})
	}

	open("GET /api/health", func(http.ResponseWriter, *http.Request) (any, error) { return map[string]bool{"ok": true}, nil })
	open("POST /api/code", s.newCode)
	open("POST /api/token", s.token)
	open("DELETE /api/token", s.signOut)
	account("GET /api/link/{code}", s.linkDevice)
	account("POST /api/link/{code}", s.link)
	open("GET /api/me", s.me)
	account("GET /api/devices", s.devices)
	account("POST /api/devices", s.addToken)
	account("DELETE /api/devices/{id}", s.deleteDevice)

	user("GET /api/sync", s.pull)
	user("POST /api/sync", s.push)

	user("GET /api/notes", s.notes)
	user("POST /api/notes", s.addNote)
	user("GET /api/notes/{id}", s.note)
	user("PATCH /api/notes/{id}", s.editNote)
	user("DELETE /api/notes/{id}", s.deleteNote)
	user("POST /api/notes/{id}/items", s.addItems)
	user("GET /api/notes/{id}/versions", s.versions)
	user("PUT /api/notes/{id}/members/{user}", s.share(true))
	user("DELETE /api/notes/{id}/members/{user}", s.share(false))
	user("PATCH /api/items/{id}", s.editItem)
	user("DELETE /api/items/{id}", s.deleteItem)
	user("GET /api/labels", s.labels)
	user("GET /api/search", s.search)
	mux.HandleFunc("POST /api/import", s.importFile)
	open("GET /api/export", s.export)
	open("/api/", func(http.ResponseWriter, *http.Request) (any, error) {
		return nil, fail(http.StatusNotFound, "no such endpoint")
	})
	return mux
}

func answer(h handler) http.HandlerFunc {
	return func(w http.ResponseWriter, r *http.Request) {
		r.Body = http.MaxBytesReader(w, r.Body, maxRequest)
		v, err := h(w, r)
		if v == written {
			return
		}
		status := http.StatusOK
		if err != nil {
			var f failure
			switch {
			case errors.As(err, &f):
				status = f.status
			case errors.Is(err, syncer.ErrNotFound), errors.Is(err, auth.ErrNotFound):
				status = http.StatusNotFound
			case errors.Is(err, context.Canceled):
				// The app went away, or the server is stopping. An app that still
				// listens mustn't take this for success.
				status, err = http.StatusServiceUnavailable, errors.New("the server is stopping")
			default:
				slog.Error("request failed", "method", r.Method, "route", r.Pattern, "error", err)
				status, err = http.StatusInternalServerError, errors.New("something went wrong on the server")
			}
			v = map[string]string{"error": err.Error()}
		} else if v == nil {
			v = struct{}{}
		}
		w.Header().Set("Content-Type", "application/json")
		w.Header().Set("Cache-Control", "no-store")
		w.Header().Set("X-Content-Type-Options", "nosniff")
		if status == http.StatusUnauthorized {
			w.Header().Set("WWW-Authenticate", "Bearer")
		}
		w.WriteHeader(status)
		enc := json.NewEncoder(w)
		enc.SetEscapeHTML(false)
		enc.Encode(v)
	}
}

// body reads JSON. Unknown names are ignored, so that a newer app can talk to
// an older server.
func body(r *http.Request, v any) error {
	err := json.NewDecoder(r.Body).Decode(v)
	var large *http.MaxBytesError
	switch {
	case errors.As(err, &large):
		return fail(http.StatusRequestEntityTooLarge, "the request is too large")
	case errors.Is(err, io.EOF):
		return fail(http.StatusBadRequest, "the request has no JSON")
	case err != nil:
		return fail(http.StatusBadRequest, "the JSON can't be read: "+err.Error())
	}
	return nil
}

func (s *Server) session(r *http.Request) (*auth.Session, error) {
	token, ok := strings.CutPrefix(r.Header.Get("Authorization"), "Bearer ")
	if c, err := r.Cookie(cookieName); !ok && err == nil && r.Header.Get("X-Memillo") != "" {
		// Another site can make a browser send the cookie, but not the header.
		token, ok = c.Value, true
	}
	if !ok {
		return nil, fail(http.StatusUnauthorized, "sign in first")
	}
	session, err := s.auth.Check(r.Context(), token)
	if errors.Is(err, auth.ErrDenied) {
		return nil, fail(http.StatusUnauthorized, "this device was signed out")
	}
	return session, err
}

// The web page is signed in with a cookie that its scripts can't read.
const cookieName = "memillo"

func (s *Server) cookie(r *http.Request, token string) *http.Cookie {
	c := &http.Cookie{
		Name: cookieName, Value: token, Path: "/api", HttpOnly: true, SameSite: http.SameSiteStrictMode,
		Secure: r.TLS != nil || s.TrustProxy && r.Header.Get("X-Forwarded-Proto") == "https",
		MaxAge: 365 * 24 * 3600,
	}
	if token == "" {
		c.MaxAge = -1
	}
	return c
}

// give answers with a new token, or sets it as a cookie if that was asked for.
func (s *Server) give(w http.ResponseWriter, r *http.Request, token string, cookie bool) any {
	if cookie {
		http.SetCookie(w, s.cookie(r, token))
		return map[string]bool{"signed_in": true}
	}
	return map[string]string{"token": token}
}

func (s *Server) me(w http.ResponseWriter, r *http.Request) (any, error) {
	u, err := s.session(r)
	if err != nil {
		return nil, err
	}
	if c, err := r.Cookie(cookieName); err == nil && r.Header.Get("Authorization") == "" {
		http.SetCookie(w, s.cookie(r, c.Value)) // good for another year
	}
	return u.User, nil
}

func (s *Server) address(r *http.Request) string {
	if s.TrustProxy {
		// The last one was added by the proxy; those before it are the client's word.
		all := strings.Split(strings.Join(r.Header.Values("X-Forwarded-For"), ","), ",")
		if a := strings.TrimSpace(all[len(all)-1]); a != "" {
			return a
		}
	}
	host, _, err := net.SplitHostPort(r.RemoteAddr)
	if err != nil {
		return r.RemoteAddr
	}
	return host
}

func (s *Server) newCode(w http.ResponseWriter, r *http.Request) (any, error) {
	var in struct{ Device string }
	if err := body(r, &in); err != nil {
		return nil, err
	}
	if !s.codes.allow(s.address(r)) {
		return nil, fail(http.StatusTooManyRequests, "too many codes; try again later")
	}
	s.codes.count(s.address(r))
	c, err := s.auth.NewCode(r.Context(), in.Device)
	if errors.Is(err, auth.ErrBusy) {
		return nil, fail(http.StatusTooManyRequests, err.Error())
	} else if err != nil {
		return nil, err
	}
	return map[string]any{
		"code": c.Code, "secret": c.Secret,
		"expires_in": int(auth.CodeAge.Seconds()), "interval": int(auth.CodeWait.Seconds()),
	}, nil
}

func (s *Server) token(w http.ResponseWriter, r *http.Request) (any, error) {
	var in struct {
		Secret, User, Password, Passcode, Device string
		Cookie                                   bool
	}
	if err := body(r, &in); err != nil {
		return nil, err
	}
	if in.Secret != "" {
		token, err := s.auth.Exchange(r.Context(), in.Secret)
		if errors.Is(err, auth.ErrPending) {
			return map[string]bool{"pending": true}, nil
		} else if errors.Is(err, auth.ErrNotFound) {
			return nil, fail(http.StatusNotFound, "the code was used or is too old")
		} else if err != nil {
			return nil, err
		}
		return s.give(w, r, token, in.Cookie), nil
	}

	// Counted before the check, so that guessing many at once doesn't help.
	from, name := "from "+s.address(r), "for "+strings.ToLower(in.User)
	if !s.fails.allow(from) || !s.fails.allow(name) {
		return nil, fail(http.StatusTooManyRequests, "too many tries; wait 15 minutes")
	}
	s.fails.count(from)
	s.fails.count(name)
	token, err := s.auth.Login(r.Context(), in.User, in.Password, in.Passcode, in.Device)
	switch {
	case errors.Is(err, auth.ErrPasscode):
		// The password was right.
		return map[string]bool{"passcode": true}, nil
	case errors.Is(err, auth.ErrDenied):
		return nil, fail(http.StatusUnauthorized, err.Error())
	case err != nil:
		return nil, err
	}
	s.fails.clear(from)
	s.fails.clear(name)
	return s.give(w, r, token, in.Cookie), nil
}

func (s *Server) signOut(w http.ResponseWriter, r *http.Request) (any, error) {
	u, err := s.session(r)
	if err != nil {
		return nil, err
	}
	http.SetCookie(w, s.cookie(r, ""))
	return nil, s.auth.SignOut(r.Context(), u.User.ID, u.Device)
}

func (s *Server) linkDevice(r *http.Request, u *auth.Session) (any, error) {
	if err := s.guess(u); err != nil {
		return nil, err
	}
	name, err := s.auth.CodeDevice(r.Context(), r.PathValue("code"))
	if err != nil {
		return nil, err
	}
	return map[string]string{"device": name}, nil
}

func (s *Server) link(r *http.Request, u *auth.Session) (any, error) {
	if err := s.guess(u); err != nil {
		return nil, err
	}
	return nil, s.auth.Approve(r.Context(), u.User.ID, r.PathValue("code"))
}

func (s *Server) guess(u *auth.Session) error {
	key := "code " + u.User.ID
	if !s.codes.allow(key) {
		return fail(http.StatusTooManyRequests, "too many codes; try again later")
	}
	s.codes.count(key)
	return nil
}

func (s *Server) devices(r *http.Request, u *auth.Session) (any, error) {
	return s.auth.Devices(r.Context(), u)
}

func (s *Server) addToken(r *http.Request, u *auth.Session) (any, error) {
	var in struct{ Name string }
	if err := body(r, &in); err != nil {
		return nil, err
	}
	token, err := s.auth.AddToken(r.Context(), u.User.ID, in.Name)
	return map[string]string{"token": token}, err
}

func (s *Server) deleteDevice(r *http.Request, u *auth.Session) (any, error) {
	return nil, s.auth.SignOut(r.Context(), u.User.ID, r.PathValue("id"))
}

// pull answers at once if something changed, or else when it does, or after
// "wait" seconds with nothing.
func (s *Server) pull(r *http.Request, u *auth.Session) (any, error) {
	q := r.URL.Query()
	number := func(name string) (int64, error) {
		if q.Get(name) == "" {
			return 0, nil
		}
		n, err := strconv.ParseInt(q.Get(name), 10, 64)
		if err != nil || n < 0 {
			return 0, fail(http.StatusBadRequest, name+" must be a number")
		}
		return n, nil
	}
	after, err := number("after")
	if err != nil {
		return nil, err
	}
	seconds, err := number("wait")
	if err != nil {
		return nil, err
	}
	timer := time.NewTimer(min(time.Duration(min(seconds, 3600))*time.Second, maxWait))
	defer timer.Stop()
	done := seconds == 0
	for {
		changed := s.sync.Changed()
		c, err := s.sync.Since(r.Context(), u.User.ID, q.Get("epoch"), after)
		if err != nil || done || !c.Empty() {
			return c, err
		}
		select {
		case <-changed:
		case <-timer.C:
			done = true
		case <-r.Context().Done():
			return nil, r.Context().Err()
		}
		// It may have been signed out while it waited.
		if _, err := s.session(r); err != nil {
			return nil, err
		}
	}
}

func (s *Server) push(r *http.Request, u *auth.Session) (any, error) {
	var in struct {
		Epoch   string
		After   int64
		Changes []syncer.Change
	}
	if err := body(r, &in); err != nil {
		return nil, err
	}
	if len(in.Changes) > maxChanges {
		return nil, fail(http.StatusRequestEntityTooLarge, "send at most 1000 changes at a time")
	}
	results, err := s.sync.Apply(r.Context(), u.User.ID, in.Epoch, in.Changes)
	if err != nil {
		return nil, err
	}
	c, err := s.sync.Since(r.Context(), u.User.ID, in.Epoch, in.After)
	if err != nil {
		return nil, err
	}
	return struct {
		Results []syncer.Result `json:"results"`
		*syncer.Changes
	}{results, c}, nil
}

// apply makes all of the changes or none, for the endpoints other than sync.
func (s *Server) apply(r *http.Request, u *auth.Session, changes ...syncer.Change) ([]syncer.Result, error) {
	for i := range changes {
		changes[i].ID = store.NewID()
	}
	results, err := s.sync.ApplyAll(r.Context(), u.User.ID, changes...)
	if err != nil {
		return nil, err
	}
	for _, x := range results {
		switch x.Status {
		case syncer.Gone:
			return nil, fail(http.StatusNotFound, "not found")
		case syncer.Denied:
			return nil, fail(http.StatusForbidden, "only the owner may do this")
		case syncer.Invalid:
			return nil, fail(http.StatusBadRequest, x.Error)
		}
	}
	return results, nil
}
