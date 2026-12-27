// Copyright 2026 defsub
// SPDX-License-Identifier: AGPL-3.0-or-later

package web

import (
	"bufio"
	"bytes"
	"context"
	"encoding/json"
	"fmt"
	"io"
	"net/http"
	"net/http/httptest"
	"os"
	"os/exec"
	"path/filepath"
	"strings"
	"testing"
	"time"
	"unicode/utf16"

	"memillo.app/server/internal/api"
	"memillo.app/server/internal/auth"
	"memillo.app/server/internal/store"
	"memillo.app/server/internal/syncer"
)

const jsc = "/System/Library/Frameworks/JavaScriptCore.framework/Versions/Current/Helpers/jsc"

// TestJavaScript runs test/test.js, and answers its requests from a real server.
func TestJavaScript(t *testing.T) {
	if _, err := os.Stat(jsc); err != nil {
		t.Skip("there's no JavaScript engine here; run this on a Mac")
	}
	s, err := store.Open(filepath.Join(t.TempDir(), "memillo.db"))
	if err != nil {
		t.Fatal(err)
	}
	defer s.Close()
	a := auth.New(s)
	h := api.New(a, syncer.New(s)).Handler()
	call := func(token, path string, body json.RawMessage) (int, []byte) {
		method := "GET"
		if len(body) > 0 {
			method = "POST"
		}
		r := httptest.NewRequest(method, "/api/"+path, bytes.NewReader(body))
		r.Header.Set("Authorization", "Bearer "+token)
		w := httptest.NewRecorder()
		h.ServeHTTP(w, r)
		return w.Code, bytes.TrimSpace(w.Body.Bytes())
	}

	ctx, cancel := context.WithTimeout(t.Context(), 2*time.Minute)
	defer cancel()
	cmd := exec.CommandContext(ctx, jsc, "-m", "test/test.js")
	in, _ := cmd.StdinPipe()
	out, _ := cmd.StdoutPipe()
	var errs bytes.Buffer
	cmd.Stderr = &errs
	if err := cmd.Start(); err != nil {
		t.Fatal(err)
	}
	lines := bufio.NewReader(out)
	last := ""
	for {
		line, err := lines.ReadString('\n')
		if err != nil {
			break
		}
		request, ok := strings.CutPrefix(line, "> ")
		if !ok {
			last = strings.TrimSpace(line)
			t.Log(last)
			continue
		}
		var q struct {
			File, Login, Token, Path string
			Body                     json.RawMessage
		}
		if err := json.Unmarshal([]byte(request), &q); err != nil {
			t.Fatal(err)
		}
		var answer any
		switch {
		case q.File != "":
			b, err := os.ReadFile("../../../testdata/" + q.File)
			if err != nil {
				t.Fatal(err)
			}
			answer = json.RawMessage(b)
		case q.Login != "":
			if err := a.AddUser(ctx, q.Login, "password"); err != nil {
				t.Fatal(err)
			}
			token, err := a.Login(ctx, q.Login, "password", "", "")
			if err != nil {
				t.Fatal(err)
			}
			answer = map[string]string{"token": token}
		default:
			code, b := call(q.Token, q.Path, q.Body)
			answer = map[string]any{"status": code, "body": json.RawMessage(b)}
		}
		b, _ := json.Marshal(answer)
		// The engine reads bytes, not UTF-8.
		var ascii strings.Builder
		for _, u := range utf16.Encode([]rune(string(b))) {
			if u < 0x80 {
				ascii.WriteByte(byte(u))
			} else {
				fmt.Fprintf(&ascii, "\\u%04x", u)
			}
		}
		if _, err := io.WriteString(in, ascii.String()+"\n"); err != nil {
			break
		}
	}
	if err := cmd.Wait(); err != nil || last != "PASSED" {
		t.Fatalf("%v %s", err, errs.String())
	}
}

func TestFiles(t *testing.T) {
	h := Handler(http.NotFoundHandler())
	get := func(path, tag string) *http.Response {
		r := httptest.NewRequest("GET", path, nil)
		r.Header.Set("If-None-Match", tag)
		w := httptest.NewRecorder()
		h.ServeHTTP(w, r)
		return w.Result()
	}
	for path, kind := range map[string]string{"/": "text/html", "/link": "text/html", "/app.js": "text/javascript", "/style.css": "text/css", "/icon.svg": "image/svg+xml"} {
		r := get(path, "")
		if r.StatusCode != 200 || !strings.HasPrefix(r.Header.Get("Content-Type"), kind) || !strings.Contains(r.Header.Get("Content-Security-Policy"), "default-src 'none'") {
			t.Errorf("%s: %d %v", path, r.StatusCode, r.Header)
		}
		if r := get(path, r.Header.Get("ETag")); r.StatusCode != 304 {
			t.Errorf("%s again: %d", path, r.StatusCode)
		}
	}
	for _, path := range []string{"/x", "/../web.go", "/static/app.js", "/api/x"} {
		if r := get(path, ""); r.StatusCode != 404 {
			b, _ := io.ReadAll(r.Body)
			t.Errorf("%s: %d %s", path, r.StatusCode, b)
		}
	}
}
