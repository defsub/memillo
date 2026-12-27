// Copyright 2026 defsub
// SPDX-License-Identifier: AGPL-3.0-or-later

// Memillo-server is a server for notes and lists.
package main

import (
	"bufio"
	"context"
	"encoding/json"
	"errors"
	"flag"
	"fmt"
	"io/fs"
	"log"
	"log/slog"
	"net"
	"net/http"
	"os"
	"os/signal"
	"path/filepath"
	"strings"
	"syscall"
	"time"

	"golang.org/x/term"

	"memillo.app/server/internal/api"
	"memillo.app/server/internal/auth"
	"memillo.app/server/internal/backup"
	"memillo.app/server/internal/importer"
	"memillo.app/server/internal/store"
	"memillo.app/server/internal/syncer"
	"memillo.app/server/internal/systemd"
	"memillo.app/server/internal/web"
)

const usage = `Usage: memillo-server [-config FILE] COMMAND

  serve               run the server
  import NAME FILE    add the notes in a Google Takeout or Joplin (JEX) file, for a user
  backup FILE         copy the database, also while the server runs
  user list           show the users
  user add NAME       add a user; asks for a password
  user password NAME  set a new password, and sign out all devices
  user totp NAME on   require two-factor codes at sign-in
  user totp NAME off
`

type config struct {
	Listen     string `json:"listen"`
	Database   string `json:"database"`
	TrustProxy bool   `json:"trust_proxy"`
	BackupDir  string `json:"backup_dir"` // if empty, "backups" beside the database
	Backups    int    `json:"backups"`    // how many to keep; 0 makes none
}

func main() {
	if err := run(); err != nil {
		fmt.Fprintln(os.Stderr, "memillo-server:", err)
		os.Exit(1)
	}
}

func loadConfig(path string) (config, error) {
	c := config{Listen: "127.0.0.1:3070", Database: "memillo.db", Backups: 7}
	b, err := os.ReadFile(path)
	if path == "memillo.json" && errors.Is(err, fs.ErrNotExist) {
		return c, nil
	}
	if err != nil || strings.TrimSpace(string(b)) == "" {
		return c, err
	}
	d := json.NewDecoder(strings.NewReader(string(b)))
	d.DisallowUnknownFields() // a misspelled setting shouldn't go unnoticed
	if err := d.Decode(&c); err != nil {
		return c, fmt.Errorf("%s: %w", path, err)
	}
	return c, nil
}

func run() error {
	path := flag.String("config", "memillo.json", "")
	flag.Usage = func() { fmt.Fprint(os.Stderr, usage) }
	flag.Parse()
	c, err := loadConfig(*path)
	if err != nil {
		return err
	}
	args := flag.Args()
	switch {
	case len(args) == 1 && args[0] == "serve":
		return serve(c)
	case len(args) == 3 && args[0] == "import":
		return importFile(c, args[1], args[2])
	case len(args) == 2 && args[0] == "backup":
		s, err := store.Open(c.Database)
		if err != nil {
			return err
		}
		defer s.Close()
		return backup.To(context.Background(), s, args[1])
	case len(args) >= 2 && args[0] == "user":
		return user(c, args[1:])
	}
	flag.Usage()
	os.Exit(2)
	return nil
}

func serve(c config) error {
	ctx, stop := signal.NotifyContext(context.Background(), os.Interrupt, syscall.SIGTERM)
	defer stop()
	if systemd.Running() {
		log.SetFlags(0) // the journal has the time
	}
	s, err := store.Open(c.Database)
	if err != nil {
		return err
	}
	defer s.Close()
	sync := syncer.New(s)
	a := api.New(auth.New(s), sync)
	a.TrustProxy = c.TrustProxy

	l, err := net.Listen("tcp", c.Listen)
	if err != nil {
		return err
	}
	server := &http.Server{
		Handler:           web.Handler(a.Handler()),
		ReadHeaderTimeout: 10 * time.Second,
		ReadTimeout:       2 * time.Minute,
		WriteTimeout:      3 * time.Minute, // the long poll takes up to 50 seconds
		IdleTimeout:       2 * time.Minute,
		// Ends the long polls when the server is told to stop.
		BaseContext: func(net.Listener) context.Context { return ctx },
	}
	go clean(ctx, sync)
	if c.Backups > 0 {
		dir := c.BackupDir
		if dir == "" {
			dir = filepath.Join(filepath.Dir(c.Database), "backups")
		}
		// Finish or undo a backup before the database is closed.
		done := make(chan struct{})
		go func() { defer close(done); backup.Run(ctx, s, dir, c.Backups) }()
		defer func() { stop(); <-done }()
	}
	slog.Info("listening", "address", l.Addr().String(), "database", c.Database)
	failed := make(chan error, 1)
	go func() { failed <- server.Serve(l) }()
	systemd.Notify(systemd.Ready)
	go systemd.Watchdog(ctx)
	select {
	case err := <-failed:
		return err
	case <-ctx.Done():
	}
	systemd.Notify(systemd.Stopping)
	slog.Info("stopping")
	last, cancel := context.WithTimeout(context.Background(), 10*time.Second)
	defer cancel()
	return server.Shutdown(last)
}

func clean(ctx context.Context, s *syncer.Syncer) {
	tick := time.NewTicker(24 * time.Hour)
	defer tick.Stop()
	for {
		if err := s.Clean(ctx); err != nil && ctx.Err() == nil {
			slog.Error("cleaning failed", "error", err)
		}
		select {
		case <-tick.C:
		case <-ctx.Done():
			return
		}
	}
}

func importFile(c config, name, path string) error {
	f, err := os.Open(path)
	if err != nil {
		return err
	}
	defer f.Close()
	s, err := store.Open(c.Database)
	if err != nil {
		return err
	}
	defer s.Close()
	ctx := context.Background()
	users, err := auth.New(s).Users(ctx)
	if err != nil {
		return err
	}
	for _, u := range users {
		if !strings.EqualFold(u.Name, name) {
			continue
		}
		r, err := importer.Import(ctx, syncer.New(s), u.ID, f)
		if err != nil {
			return err
		}
		fmt.Printf("%d notes added, %d were there already.\n", r.Added, r.Skipped)
		for _, n := range r.Pictures {
			fmt.Printf("Has pictures or files, not imported: %s\n", n)
		}
		for _, x := range r.Failed {
			fmt.Printf("Not imported: %s: %s\n", x.Name, x.Error)
		}
		return nil
	}
	return fmt.Errorf("no user named %q", name)
}

func user(c config, args []string) error {
	s, err := store.Open(c.Database)
	if err != nil {
		return err
	}
	defer s.Close()
	a, ctx := auth.New(s), context.Background()
	switch {
	case len(args) == 1 && args[0] == "list":
		list, err := a.Users(ctx)
		for _, u := range list {
			extra := ""
			if u.TOTP {
				extra = " (two-factor)"
			}
			fmt.Println(u.Name + extra)
		}
		return err
	case len(args) == 2 && args[0] == "add":
		p, err := newPassword()
		if err != nil {
			return err
		}
		return a.AddUser(ctx, args[1], p)
	case len(args) == 2 && args[0] == "password":
		p, err := newPassword()
		if err != nil {
			return err
		}
		return a.SetPassword(ctx, args[1], p)
	case len(args) == 3 && args[0] == "totp" && args[2] == "on":
		url, err := a.EnableTOTP(ctx, args[1])
		if err == nil {
			fmt.Println("Add this to an authenticator app:\n" + url)
		}
		return err
	case len(args) == 3 && args[0] == "totp" && args[2] == "off":
		return a.DisableTOTP(ctx, args[1])
	}
	flag.Usage()
	os.Exit(2)
	return nil
}

// newPassword asks twice at a terminal; otherwise it reads one line.
func newPassword() (string, error) {
	in := int(os.Stdin.Fd())
	if !term.IsTerminal(in) {
		line, err := bufio.NewReader(os.Stdin).ReadString('\n')
		if err != nil && line == "" {
			return "", err
		}
		return strings.TrimRight(line, "\r\n"), nil
	}
	ask := func(prompt string) (string, error) {
		fmt.Fprint(os.Stderr, prompt)
		b, err := term.ReadPassword(in)
		fmt.Fprintln(os.Stderr)
		return string(b), err
	}
	p, err := ask("Password: ")
	if err != nil {
		return "", err
	}
	again, err := ask("Again: ")
	if err != nil {
		return "", err
	}
	if p != again {
		return "", errors.New("the passwords differ")
	}
	return p, nil
}
