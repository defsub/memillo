// Copyright 2026 defsub
// SPDX-License-Identifier: AGPL-3.0-or-later

// Package importer reads the exports of Google Keep and Joplin.
package importer

import (
	"archive/tar"
	"archive/zip"
	"bufio"
	"compress/gzip"
	"context"
	"errors"
	"fmt"
	"io"
	"os"
	"path"
	"strings"

	"memillo.app/server/internal/syncer"
)

const (
	maxFile  = 20 << 20 // of one note
	maxFiles = 500_000
	maxTotal = 1 << 30 // of all notes together, to keep in memory
)

// Report says what became of a file.
type Report struct {
	Source   string           `json:"source"` // keep or joplin
	Added    int              `json:"added"`
	Skipped  int              `json:"skipped"`  // imported before
	Pictures []string         `json:"pictures"` // notes that had pictures or files, which aren't imported yet
	Failed   []syncer.Refused `json:"failed"`
}

// ErrFormat means the file is none that can be read. Its text is for the user.
type ErrFormat struct{ text string }

func (e ErrFormat) Error() string { return e.text }

// Import adds the notes in a file for a user.
func Import(ctx context.Context, s *syncer.Syncer, user string, f *os.File) (*Report, error) {
	k, j := &keep{}, &joplin{}
	var files int
	var total int64
	err := walk(f, func(name string, r io.Reader) error {
		if err := ctx.Err(); err != nil {
			return err
		}
		if files++; files > maxFiles {
			return ErrFormat{"There are too many files in it."}
		}
		var add func(string, []byte)
		switch path.Ext(name) {
		case ".json":
			add = k.add
		case ".md":
			add = j.add
		default:
			return nil
		}
		b, err := io.ReadAll(io.LimitReader(r, maxFile+1))
		if err != nil {
			return err
		}
		if len(b) > maxFile {
			k.failed = append(k.failed, syncer.Refused{Name: path.Base(name), Error: "the file is too large"})
			return nil
		}
		if total += int64(len(b)); total > maxTotal {
			return ErrFormat{"There is too much text in it."}
		}
		add(name, b)
		return nil
	})
	if err != nil {
		var known ErrFormat
		if errors.As(err, &known) || ctx.Err() != nil {
			return nil, err
		}
		return nil, ErrFormat{"The file can't be read; it may be incomplete. (" + err.Error() + ")"}
	}

	source, notes, r := "keep", k.notes(), &Report{Pictures: k.pictures, Failed: k.failed}
	if len(notes) == 0 {
		if other := j.notes(); len(other) > 0 || len(j.failed) > 0 {
			source, notes, r = "joplin", other, &Report{Pictures: j.pictures, Failed: j.failed}
		}
	}
	if len(notes) == 0 && len(r.Failed) == 0 {
		return nil, ErrFormat{"There are no notes from Google Keep or Joplin in it."}
	}
	added, skipped, refused, err := s.Import(ctx, user, source, notes)
	if err != nil {
		return nil, err
	}
	r.Source, r.Added, r.Skipped = source, added, skipped
	r.Failed = append(refused, r.Failed...)
	if r.Pictures == nil {
		r.Pictures = []string{}
	}
	return r, nil
}

// walk goes through a zip, tar or tar.gz, whichever it is.
func walk(f *os.File, each func(name string, r io.Reader) error) error {
	info, err := f.Stat()
	if err != nil {
		return err
	}
	if _, err := f.Seek(0, io.SeekStart); err != nil {
		return err
	}
	b := bufio.NewReader(f)
	magic, _ := b.Peek(4)
	if strings.HasPrefix(string(magic), "PK") {
		z, err := zip.NewReader(f, info.Size())
		if err != nil {
			return err
		}
		for _, e := range z.File {
			if ext := path.Ext(e.Name); e.FileInfo().IsDir() || ext != ".json" && ext != ".md" {
				continue
			}
			r, err := e.Open()
			if err != nil {
				return err
			}
			err = each(e.Name, r)
			r.Close()
			if err != nil {
				return err
			}
		}
		return nil
	}
	var in io.Reader = b
	if strings.HasPrefix(string(magic), "\x1f\x8b") {
		if in, err = gzip.NewReader(b); err != nil {
			return err
		}
	}
	t := tar.NewReader(in)
	for n := 0; ; n++ {
		h, err := t.Next()
		if err == io.EOF {
			return nil
		}
		if err != nil {
			if n == 0 {
				return ErrFormat{"This isn't a zip from Google Takeout or a JEX file from Joplin."}
			}
			return err
		}
		if h.Typeflag == tar.TypeReg {
			if err := each(h.Name, t); err != nil {
				return fmt.Errorf("%s: %w", h.Name, err)
			}
		}
	}
}
