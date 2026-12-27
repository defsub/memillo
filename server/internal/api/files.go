// Copyright 2026 defsub
// SPDX-License-Identifier: AGPL-3.0-or-later

package api

import (
	"errors"
	"fmt"
	"io"
	"log/slog"
	"net/http"
	"os"
	"time"

	"memillo.app/server/internal/importer"
)

// A Takeout zip has the pictures too, so it can be large.
const maxImport = 4 << 30

// importFile takes the file itself as the request.
func (s *Server) importFile(w http.ResponseWriter, r *http.Request) {
	in := r.Body
	answer(func(w http.ResponseWriter, r *http.Request) (any, error) {
		u, err := s.session(r)
		if err != nil {
			return nil, err
		}
		c := http.NewResponseController(w)
		c.SetReadDeadline(time.Now().Add(time.Hour))
		c.SetWriteDeadline(time.Now().Add(time.Hour + 10*time.Minute))
		f, err := os.CreateTemp("", "memillo-import-")
		if err != nil {
			return nil, err
		}
		defer os.Remove(f.Name())
		defer f.Close()
		if _, err := io.Copy(f, http.MaxBytesReader(w, in, maxImport)); err != nil {
			var large *http.MaxBytesError
			if errors.As(err, &large) {
				return nil, fail(http.StatusRequestEntityTooLarge, "the file is larger than 4 GB; use the import command on the server")
			}
			return nil, err
		}
		report, err := importer.Import(r.Context(), s.sync, u.User.ID, f)
		var format importer.ErrFormat
		if errors.As(err, &format) {
			return nil, fail(http.StatusBadRequest, format.Error())
		}
		return report, err
	})(w, r)
}

func (s *Server) export(w http.ResponseWriter, r *http.Request) (any, error) {
	u, err := s.session(r)
	if err != nil {
		return nil, err
	}
	c, err := s.sync.Since(r.Context(), u.User.ID, "", 0)
	if err != nil {
		return nil, err
	}
	// Written to a file first: an error halfway mustn't look like a whole export.
	f, err := os.CreateTemp("", "memillo-export-")
	if err != nil {
		return nil, err
	}
	defer os.Remove(f.Name())
	defer f.Close()
	if err := importer.Export(f, c); err != nil {
		return nil, err
	}
	size, err := f.Seek(0, io.SeekCurrent)
	if err != nil {
		return nil, err
	}
	if _, err := f.Seek(0, io.SeekStart); err != nil {
		return nil, err
	}
	w.Header().Set("Content-Type", "application/zip")
	w.Header().Set("Content-Length", fmt.Sprint(size))
	w.Header().Set("Content-Disposition", `attachment; filename="memillo-`+time.Now().Format(time.DateOnly)+`.zip"`)
	w.Header().Set("Cache-Control", "no-store")
	if _, err := io.Copy(w, f); err != nil {
		slog.Warn("export stopped", "error", err)
	}
	return written, nil
}

// written is the answer of a handler that has already sent one.
var written = new(struct{ int })
