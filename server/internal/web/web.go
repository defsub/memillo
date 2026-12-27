// Copyright 2026 defsub
// SPDX-License-Identifier: AGPL-3.0-or-later

// Package web serves the web page. It's plain HTML, CSS and JavaScript modules
// that use the JSON API, with nothing to build.
package web

import (
	"crypto/sha256"
	"embed"
	"encoding/hex"
	"io/fs"
	"mime"
	"net/http"
	"path"
	"strings"
)

//go:embed static
var files embed.FS

// policy lets the page load only what this server has, so that nothing in a
// note can make the browser run or fetch something.
const policy = "default-src 'none'; script-src 'self'; style-src 'self'; img-src 'self'; connect-src 'self'; " +
	"manifest-src 'self'; form-action 'none'; base-uri 'none'; frame-ancestors 'none'"

type file struct {
	data []byte
	kind string
	tag  string
}

// Handler serves the page, and leaves /api/ to the API.
func Handler(api http.Handler) http.Handler {
	all := map[string]file{}
	err := fs.WalkDir(files, "static", func(p string, d fs.DirEntry, err error) error {
		if err != nil || d.IsDir() {
			return err
		}
		b, err := files.ReadFile(p)
		if err != nil {
			return err
		}
		sum := sha256.Sum256(b)
		kind := mime.TypeByExtension(path.Ext(p))
		switch path.Ext(p) { // some systems' tables are wrong about these
		case ".js":
			kind = "text/javascript; charset=utf-8"
		case ".webmanifest":
			kind = "application/manifest+json"
		}
		all[strings.TrimPrefix(p, "static")] = file{b, kind, `"` + hex.EncodeToString(sum[:8]) + `"`}
		return nil
	})
	if err != nil {
		panic(err) // they are in the program
	}
	all["/"] = all["/index.html"]
	all["/link"] = all["/index.html"]

	return http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		if strings.HasPrefix(r.URL.Path, "/api/") {
			api.ServeHTTP(w, r)
			return
		}
		h := w.Header()
		h.Set("Content-Security-Policy", policy)
		h.Set("X-Content-Type-Options", "nosniff")
		h.Set("Referrer-Policy", "no-referrer")
		f, ok := all[r.URL.Path]
		if !ok {
			http.NotFound(w, r)
			return
		}
		if r.Method != http.MethodGet && r.Method != http.MethodHead {
			http.Error(w, "method not allowed", http.StatusMethodNotAllowed)
			return
		}
		// Always asked for again, so that a new server never meets an old page.
		h.Set("Cache-Control", "no-cache")
		h.Set("ETag", f.tag)
		if r.Header.Get("If-None-Match") == f.tag {
			w.WriteHeader(http.StatusNotModified)
			return
		}
		h.Set("Content-Type", f.kind)
		w.Write(f.data)
	})
}
