// Copyright 2026 defsub
// SPDX-License-Identifier: AGPL-3.0-or-later

package api_test

import (
	"archive/tar"
	"archive/zip"
	"bytes"
	"context"
	"encoding/json"
	"fmt"
	"io"
	"net/http"
	"net/http/httptest"
	"os"
	"path/filepath"
	"strings"
	"testing"
	"time"

	"memillo.app/server/internal/backup"
	"memillo.app/server/internal/importer"
	"memillo.app/server/internal/store"
	"memillo.app/server/internal/syncer"
)

func (w *world) upload(token string, data []byte) (*importer.Report, int) {
	w.t.Helper()
	req := httptest.NewRequest("POST", "/api/import", bytes.NewReader(data))
	req.Header.Set("Authorization", "Bearer "+token)
	rec := httptest.NewRecorder()
	w.handler.ServeHTTP(rec, req)
	var r importer.Report
	json.Unmarshal(rec.Body.Bytes(), &r)
	return &r, rec.Code
}

func zipOf(files ...string) []byte {
	var b bytes.Buffer
	z := zip.NewWriter(&b)
	for i := 0; i < len(files); i += 2 {
		f, _ := z.Create(files[i])
		io.WriteString(f, files[i+1])
	}
	z.Close()
	return b.Bytes()
}

func (d *device) byTitle(title string) syncer.FullNote {
	d.w.t.Helper()
	for _, where := range []string{"", "?archived=true", "?trashed=true"} {
		var list []syncer.FullNote
		d.w.call(d.token, "GET", "/api/notes"+where, nil, &list)
		for _, n := range list {
			if n.Title == title {
				return n
			}
		}
	}
	d.w.t.Fatalf("no note %q", title)
	return syncer.FullNote{}
}

func TestImportKeep(t *testing.T) {
	w, ana, _, ben := three(t)
	file := zipOf(
		"Takeout/Keep/Groceries.json", `{"color":"CERULEAN","isTrashed":false,"isPinned":true,"isArchived":false,
			"listContent":[{"textHtml":"<p>Milk</p>","text":"Milk","isChecked":false},{"text":"Eggs","isChecked":true}],
			"title":"Groceries","userEditedTimestampUsec":1700000001000000,"createdTimestampUsec":1600000000000001,
			"labels":[{"name":"Home"},{"name":"Shop"}]}`,
		"Takeout/Keep/Groceries.html", "<html>",
		"Takeout/Keep/Labels.txt", "Home",
		"Takeout/Notizen/idea.json", `{"color":"DEFAULT","isTrashed":false,"isPinned":false,"isArchived":true,
			"textContent":"see *this*\nlist","title":"Idea","userEditedTimestampUsec":1700000002000000,"createdTimestampUsec":1600000000000002,
			"annotations":[{"source":"WEBLINK","title":"x","url":"https://example.org/a"}],
			"attachments":[{"filePath":"a.jpg","mimetype":"image/jpeg"}],"labels":[{"name":"home"}]}`,
		"Takeout/Keep/broken.json", `{"userEditedTimestampUsec": "x`,
		"Takeout/My Activity/other.json", `{"title":"not a note"}`,
	)
	r, code := w.upload(ana.token, file)
	if code != 200 || r.Source != "keep" || r.Added != 2 || r.Skipped != 0 || len(r.Failed) != 1 || fmt.Sprint(r.Pictures) != "[Idea]" {
		t.Fatalf("%d %+v", code, r)
	}
	n := ana.byTitle("Groceries")
	if n.Kind != "list" || len(n.Items) != 2 || n.Items[0].Text != "Milk" || !n.Items[1].Checked || !n.Pinned || n.Color != "blue" ||
		len(n.Labels) != 2 || n.Created != 1600000000000 || n.Changed != 1700000001000 {
		t.Fatalf("%+v", n)
	}
	x := ana.byTitle("Idea")
	if x.Body != "see *this*\nlist\n\nhttps://example.org/a" || !x.Archived || len(x.Labels) != 1 {
		t.Fatalf("%+v", x)
	}

	// Again: nothing twice, also after one was edited and one deleted.
	w.call(ana.token, "PATCH", "/api/notes/"+n.ID, map[string]string{"title": "Food"}, nil)
	w.call(ana.token, "DELETE", "/api/notes/"+x.ID+"?forever=true", nil, nil)
	if r, _ := w.upload(ana.token, file); r.Added != 0 || r.Skipped != 2 {
		t.Fatalf("%+v", r)
	}
	if ana.send(); len(ana.notes) != 1 || len(ana.labels) != 2 {
		t.Fatalf("%+v %+v", ana.notes, ana.labels)
	}
	// Someone else's import is their own.
	if r, _ := w.upload(ben.token, file); r.Added != 2 {
		t.Fatalf("%+v", r)
	}
	for _, bad := range [][]byte{nil, []byte("hello"), zipOf("a.txt", "x"), file[:len(file)/2]} {
		if _, code := w.upload(ana.token, bad); code != 400 {
			t.Errorf("%d bytes: %d", len(bad), code)
		}
	}
	if _, code := w.upload("", file); code != 401 {
		t.Fatal(code)
	}
}

func TestImportJoplin(t *testing.T) {
	w, ana, _, _ := three(t)
	id := func(n int) string { return fmt.Sprintf("%032x", n) }
	due := time.Now().Add(48 * time.Hour).UnixMilli()
	w.pass(time.Now().UnixMilli() - w.now())
	var b bytes.Buffer
	z := tar.NewWriter(&b)
	add := func(n int, text string) {
		z.WriteHeader(&tar.Header{Name: id(n) + ".md", Size: int64(len(text)), Mode: 0o600, Typeflag: tar.TypeReg})
		io.WriteString(z, text)
	}
	note := func(n, parent int, title, body, extra string) {
		add(n, title+"\n\n"+body+"\n\nid: "+id(n)+"\nparent_id: "+id(parent)+
			"\ncreated_time: 2020-01-02T03:04:05.678Z\nupdated_time: 2021-01-01T00:00:00.000Z\nuser_created_time: 2020-01-02T03:04:05.678Z\n"+
			"user_updated_time: 2021-02-03T00:00:00.000Z\nsource_url: https://x.org/a:b\n"+extra+"type_: 1")
	}
	add(1, "House\n\nid: "+id(1)+"\nparent_id: \ntype_: 2")
	add(2, "Garden\n\nid: "+id(2)+"\nparent_id: "+id(1)+"\ntype_: 2")
	add(3, "plants\n\nid: "+id(3)+"\nparent_id: \ntype_: 5")
	add(4, "id: "+id(4)+"\nnote_id: "+id(10)+"\ntag_id: "+id(3)+"\ntype_: 6")
	note(10, 2, "Roses", "# Water\n\neach day: yes\n\n![](:/"+id(9)+")", "is_todo: 0\n")
	note(11, 1, "Buy a hose", "the long one", fmt.Sprintf("is_todo: 1\ntodo_due: %d\ntodo_completed: 0\n", due))
	note(12, 1, "Packing", "- [ ] tent\n    - [x] pegs\n\n- [X] stove", "is_todo: 0\n")
	note(13, 1, "Empty", "", "is_todo: 0\n")
	note(14, 1, "Old", "x", "is_todo: 0\ndeleted_time: 1700000000000\n")
	add(15, "id: "+id(15)+"\nencryption_applied: 1\ntype_: 1")
	z.Close()

	r, code := w.upload(ana.token, b.Bytes())
	if code != 200 || r.Source != "joplin" || r.Added != 5 || len(r.Failed) != 1 || fmt.Sprint(r.Pictures) != "[Roses]" {
		t.Fatalf("%d %+v", code, r)
	}
	ana.send()
	names := func(n syncer.FullNote) (s []string) {
		for _, l := range n.Labels {
			s = append(s, ana.labels[l].Name)
		}
		return s
	}
	n := ana.byTitle("Roses")
	if n.Body != "# Water\n\neach day: yes\n\n![](:/"+id(9)+")" || n.Created != 1577934245678 || len(n.Labels) != 2 ||
		!strings.Contains(fmt.Sprint(names(n)), "House/Garden") || !strings.Contains(fmt.Sprint(names(n)), "plants") {
		t.Fatalf("%+v %v", n, names(n))
	}
	n = ana.byTitle("Buy a hose")
	if n.Kind != "list" || n.Body != "the long one" || len(n.Items) != 1 || n.Items[0].Due != time.UnixMilli(due).Format(time.DateOnly) || len(ana.reminders) != 1 {
		t.Fatalf("%+v %+v", n, ana.reminders)
	}
	n = ana.byTitle("Packing")
	if n.Kind != "list" || n.Body != "" || len(n.Items) != 3 || n.Items[1].Parent != n.Items[0].ID || !n.Items[1].Checked || n.Items[2].Parent != "" {
		t.Fatalf("%+v", n)
	}
	if ana.byTitle("Empty").Body != "" || ana.byTitle("Old").Trashed == 0 {
		t.Fatal("empty or trashed")
	}
	if r, _ := w.upload(ana.token, b.Bytes()); r.Added != 0 || r.Skipped != 5 {
		t.Fatalf("%+v", r)
	}
}

func TestExport(t *testing.T) {
	w, ana, _, _ := three(t)
	for _, n := range []string{
		`{"title": "a/b: \"c\"", "body": "text", "color": "red"}`, `{"title": "A/B: \"c\"", "body": "other"}`,
		`{"title": "..", "body": ""}`, `{"title": "Shop", "items": ["Milk", {"text": "Eggs", "checked": true, "due": "2027-01-02"}], "archived": true}`,
	} {
		if code := w.call(ana.token, "POST", "/api/notes", json.RawMessage(n), nil); code != 200 {
			t.Fatal(code)
		}
	}
	req := httptest.NewRequest("GET", "/api/export", nil)
	req.Header.Set("Authorization", "Bearer "+ana.token)
	rec := httptest.NewRecorder()
	w.handler.ServeHTTP(rec, req)
	z, err := zip.NewReader(bytes.NewReader(rec.Body.Bytes()), int64(rec.Body.Len()))
	if err != nil {
		t.Fatal(err)
	}
	got := map[string]string{}
	for _, f := range z.File {
		r, _ := f.Open()
		b, _ := io.ReadAll(r)
		got[f.Name] = string(b)
	}
	if !strings.Contains(got["notes/a-b- -c.md"], "title: \"a/b: \\\"c\\\"\"\n") || !strings.HasSuffix(got["notes/a-b- -c.md"], "color: red\n---\n\ntext\n") ||
		!strings.HasSuffix(got["notes/A-B- -c (2).md"], "other\n") || got["notes/Untitled.md"] == "" ||
		!strings.HasSuffix(got["archive/Shop.md"], "- [ ] Milk\n- [x] Eggs (due 2027-01-02)\n") {
		t.Fatalf("%q", got)
	}
	var all syncer.Changes
	if err := json.Unmarshal([]byte(got["memillo.json"]), &all); err != nil || len(all.Notes) != 4 {
		t.Fatal(err, len(all.Notes))
	}
}

func TestBackup(t *testing.T) {
	w, ana, _, _ := three(t)
	ctx := context.Background()
	n := ana.newNote("kept")
	dir := filepath.Join(t.TempDir(), "backups")
	day := time.Date(2027, 1, 1, 3, 0, 0, 0, time.Local)
	for i := range 10 {
		if err := backup.Daily(ctx, w.store, dir, 7, day.AddDate(0, 0, i)); err != nil {
			t.Fatal(err)
		}
	}
	files, _ := filepath.Glob(filepath.Join(dir, "*"))
	if len(files) != 7 || filepath.Base(files[0]) != "memillo-2027-01-04.db" {
		t.Fatal(files)
	}
	if info, _ := os.Stat(files[6]); info.Mode().Perm() != 0o600 {
		t.Fatal(info.Mode())
	}
	if err := backup.To(ctx, w.store, files[0]); err == nil {
		t.Fatal("wrote over a file")
	}

	// Bring it back: the phone, which has seen more, loads everything again,
	// and what it hadn't sent yet arrives.
	ana.want("ok", text(n, "kept", "kept\nafter the backup"))
	ana.newNote("lost with the server")
	w.store.Close()
	b, err := os.ReadFile(files[6])
	if err != nil {
		t.Fatal(err)
	}
	os.Remove(w.path + "-wal")
	os.Remove(w.path + "-shm")
	if err := os.WriteFile(w.path, b, 0o600); err != nil {
		t.Fatal(err)
	}
	w.open()
	w.resets = 0
	ana.want("ok", text(n, "kept\nafter the backup", "kept\nafter the backup\nunsent"))
	if w.resets != 1 || len(ana.notes) < 1 || ana.epoch == "" {
		t.Fatal(w.resets, ana.notes)
	}
	if ana.notes[n].Body != "kept" || !strings.Contains(fmt.Sprint(ana.notes), "kept\nafter the backup\nunsent") {
		t.Fatalf("%+v", ana.notes)
	}
	first := ana.epoch
	w.store.Close()
	os.WriteFile(w.path, b, 0o600)
	os.Remove(w.path + "-wal")
	s, _ := store.Open(w.path)
	w.store = s
	var second string
	s.Read.QueryRow("SELECT epoch FROM meta").Scan(&second)
	if second == first || second == "" {
		t.Fatal("the same backup twice gave the same epoch")
	}
}

func TestCookie(t *testing.T) {
	w, _, _, _ := three(t)
	call := func(method, path, body, cookie, header string, proxy bool) *http.Response {
		req := httptest.NewRequest(method, path, strings.NewReader(body))
		if cookie != "" {
			req.Header.Set("Cookie", cookie)
		}
		if header != "" {
			req.Header.Set("X-Memillo", header)
		}
		rec := httptest.NewRecorder()
		w.handler.ServeHTTP(rec, req)
		return rec.Result()
	}
	r := call("POST", "/api/token", `{"user": "ana", "password": "password of ana", "cookie": true}`, "", "", false)
	b, _ := io.ReadAll(r.Body)
	c := r.Cookies()
	if len(c) != 1 || !c[0].HttpOnly || c[0].SameSite != http.SameSiteStrictMode || strings.Contains(string(b), c[0].Value) {
		t.Fatalf("%+v %s", c, b)
	}
	cookie := "memillo=" + c[0].Value
	if r := call("GET", "/api/me", "", cookie, "", false); r.StatusCode != 401 {
		t.Fatal("the cookie alone was enough")
	}
	if r := call("GET", "/api/me", "", cookie, "1", false); r.StatusCode != 200 || len(r.Cookies()) != 1 {
		t.Fatal(r.StatusCode)
	}
	if r := call("DELETE", "/api/token", "", cookie, "1", false); r.StatusCode != 200 || r.Cookies()[0].MaxAge >= 0 {
		t.Fatal(r.StatusCode)
	}
	if r := call("GET", "/api/me", "", cookie, "1", false); r.StatusCode != 401 {
		t.Fatal(r.StatusCode)
	}
}

func TestStopping(t *testing.T) {
	w, ana, _, _ := three(t)
	ctx, cancel := context.WithCancel(t.Context())
	cancel()
	for _, r := range []*http.Request{
		httptest.NewRequest("GET", "/api/sync?wait=50", nil),
		httptest.NewRequest("POST", "/api/sync", strings.NewReader(`{"changes": []}`)),
	} {
		r.Header.Set("Authorization", "Bearer "+ana.token)
		rec := httptest.NewRecorder()
		w.handler.ServeHTTP(rec, r.WithContext(ctx))
		if rec.Code != http.StatusServiceUnavailable {
			t.Errorf("%s: %d %s", r.Method, rec.Code, rec.Body)
		}
	}
}
