// Copyright 2026 defsub
// SPDX-License-Identifier: AGPL-3.0-or-later

// Package auth has accounts, the tokens of signed-in devices, and sign-in.
package auth

import (
	"context"
	"crypto/rand"
	"crypto/sha256"
	"crypto/subtle"
	"database/sql"
	"encoding/base64"
	"errors"
	"strings"
	"time"

	"golang.org/x/crypto/argon2"

	"memillo.app/server/internal/store"
)

var (
	ErrDenied   = errors.New("wrong name, password or code")
	ErrPasscode = errors.New("a two-factor code is needed")
	ErrNotFound = errors.New("not found")
	ErrPending  = errors.New("not approved yet")
	ErrBusy     = errors.New("too many sign-ins waiting; try again later")
)

type Auth struct {
	store *store.Store
	now   func() time.Time
	work  chan struct{} // hashing takes a lot of memory, so only a few at once
}

func New(s *store.Store) *Auth {
	return &Auth{store: s, now: time.Now, work: make(chan struct{}, 2)}
}

type User struct {
	ID   string `json:"id"`
	Name string `json:"name"`
	TOTP bool   `json:"totp"`
}

// Session is what a token stands for.
type Session struct {
	User   User
	Device string
	Script bool // a personal API token: it may not manage the account
}

type Device struct {
	ID      string `json:"id"`
	Name    string `json:"name"`
	Kind    string `json:"kind"` // device or token
	Created int64  `json:"created"`
	Seen    int64  `json:"seen"`
	Current bool   `json:"current"`
}

const saltLen = 16

func (a *Auth) key(password string, salt []byte) []byte {
	a.work <- struct{}{}
	defer func() { <-a.work }()
	return argon2.IDKey([]byte(password), salt, 3, 64*1024, 2, 32)
}

func (a *Auth) hash(password string) string {
	salt := make([]byte, saltLen)
	rand.Read(salt)
	return "argon2id-3-64-2$" + base64.RawStdEncoding.EncodeToString(append(salt, a.key(password, salt)...))
}

func (a *Auth) matches(password, stored string) bool {
	_, enc, _ := strings.Cut(stored, "$")
	b, err := base64.RawStdEncoding.DecodeString(enc)
	if err != nil || len(b) <= saltLen {
		a.key(password, make([]byte, saltLen)) // take as long as for a real user
		return false
	}
	return subtle.ConstantTimeCompare(a.key(password, b[:saltLen]), b[saltLen:]) == 1
}

const minPassword = 8

func checkPassword(p string) error {
	if len(p) < minPassword {
		return errors.New("the password needs at least 8 characters")
	}
	return nil
}

func (a *Auth) AddUser(ctx context.Context, name, password string) error {
	if name == "" || len(name) > 100 || strings.TrimSpace(name) != name || strings.ContainsAny(name, "/\n\t") {
		return errors.New("that name can't be used")
	}
	if err := checkPassword(password); err != nil {
		return err
	}
	res, err := a.store.Write.ExecContext(ctx, "INSERT OR IGNORE INTO user (id, name, password, created) VALUES (?, ?, ?, ?)",
		store.NewID(), name, a.hash(password), a.now().UnixMilli())
	if err != nil {
		return err
	}
	if n, _ := res.RowsAffected(); n == 0 {
		return errors.New("there already is a user with that name")
	}
	return nil
}

func (a *Auth) setUser(ctx context.Context, name, column string, value any) error {
	res, err := a.store.Write.ExecContext(ctx, "UPDATE user SET "+column+" = ? WHERE name = ?", value, name)
	if err != nil {
		return err
	}
	if n, _ := res.RowsAffected(); n == 0 {
		return ErrNotFound
	}
	return nil
}

// SetPassword also signs out every device, and ends API tokens.
func (a *Auth) SetPassword(ctx context.Context, name, password string) error {
	if err := checkPassword(password); err != nil {
		return err
	}
	if err := a.setUser(ctx, name, "password", a.hash(password)); err != nil {
		return err
	}
	_, err := a.store.Write.ExecContext(ctx, "DELETE FROM device WHERE user = (SELECT id FROM user WHERE name = ?)", name)
	return err
}

// EnableTOTP returns the address to show as a QR code in an authenticator.
func (a *Auth) EnableTOTP(ctx context.Context, name string) (string, error) {
	secret := newTOTPSecret()
	if err := a.setUser(ctx, name, "totp", secret); err != nil {
		return "", err
	}
	return totpURL(name, secret), nil
}

func (a *Auth) DisableTOTP(ctx context.Context, name string) error {
	return a.setUser(ctx, name, "totp", "")
}

func (a *Auth) Users(ctx context.Context) ([]User, error) {
	rows, err := a.store.Read.QueryContext(ctx, "SELECT id, name, totp != '' FROM user ORDER BY name")
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	var list []User
	for rows.Next() {
		var u User
		if err := rows.Scan(&u.ID, &u.Name, &u.TOTP); err != nil {
			return nil, err
		}
		list = append(list, u)
	}
	return list, rows.Err()
}

// Login checks a password, and a two-factor code if the user has that on, and
// returns a token for a new device.
func (a *Auth) Login(ctx context.Context, name, password, passcode, device string) (string, error) {
	var id, hash, secret string
	err := a.store.Read.QueryRowContext(ctx, "SELECT id, password, totp FROM user WHERE name = ?", name).Scan(&id, &hash, &secret)
	if err != nil && !errors.Is(err, sql.ErrNoRows) {
		return "", err
	}
	if !a.matches(password, hash) {
		return "", ErrDenied
	}
	if secret != "" {
		if passcode == "" {
			return "", ErrPasscode
		}
		step := checkTOTP(secret, passcode, a.now())
		if step == 0 {
			return "", ErrDenied
		}
		res, err := a.store.Write.ExecContext(ctx, "UPDATE user SET totp_step = ? WHERE id = ? AND totp_step < ?", step, id, step)
		if err != nil {
			return "", err
		}
		if n, _ := res.RowsAffected(); n == 0 {
			return "", ErrDenied // used before
		}
	}
	return a.addDevice(ctx, a.store.Write, id, device, "device")
}

type execer interface {
	ExecContext(context.Context, string, ...any) (sql.Result, error)
}

func newToken() (string, []byte) {
	b := make([]byte, 32)
	rand.Read(b)
	token := base64.RawURLEncoding.EncodeToString(b)
	return token, tokenHash(token)
}

// Tokens are long and random, so a fast hash is enough.
func tokenHash(token string) []byte {
	h := sha256.Sum256([]byte(token))
	return h[:]
}

func deviceName(s string) string {
	s = strings.TrimSpace(s)
	if s == "" {
		return "Unnamed"
	}
	if r := []rune(s); len(r) > 100 {
		return string(r[:100])
	}
	return s
}

func (a *Auth) addDevice(ctx context.Context, db execer, user, name, kind string) (string, error) {
	token, hash := newToken()
	now := a.now().UnixMilli()
	_, err := db.ExecContext(ctx, "INSERT INTO device (id, user, name, kind, hash, created, seen) VALUES (?, ?, ?, ?, ?, ?, ?)",
		store.NewID(), user, deviceName(name), kind, hash, now, now)
	return token, err
}

// AddToken makes a personal API token, for scripts.
func (a *Auth) AddToken(ctx context.Context, user, name string) (string, error) {
	return a.addDevice(ctx, a.store.Write, user, name, "token")
}

// Check returns the session of a token, or ErrDenied.
func (a *Auth) Check(ctx context.Context, token string) (*Session, error) {
	var s Session
	var kind string
	var seen int64
	err := a.store.Read.QueryRowContext(ctx, `SELECT d.id, d.kind, d.seen, u.id, u.name, u.totp != ''
		FROM device d JOIN user u ON u.id = d.user WHERE d.hash = ?`, tokenHash(token)).
		Scan(&s.Device, &kind, &seen, &s.User.ID, &s.User.Name, &s.User.TOTP)
	if errors.Is(err, sql.ErrNoRows) {
		return nil, ErrDenied
	} else if err != nil {
		return nil, err
	}
	s.Script = kind == "token"
	if now := a.now().UnixMilli(); now-seen > time.Hour.Milliseconds() {
		if _, err := a.store.Write.ExecContext(ctx, "UPDATE device SET seen = ? WHERE id = ?", now, s.Device); err != nil {
			return nil, err
		}
	}
	return &s, nil
}

func (a *Auth) Devices(ctx context.Context, s *Session) ([]Device, error) {
	rows, err := a.store.Read.QueryContext(ctx, `SELECT id, name, kind, created, seen, id = ? FROM device
		WHERE user = ? ORDER BY seen DESC, id`, s.Device, s.User.ID)
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	list := []Device{}
	for rows.Next() {
		var d Device
		if err := rows.Scan(&d.ID, &d.Name, &d.Kind, &d.Created, &d.Seen, &d.Current); err != nil {
			return nil, err
		}
		list = append(list, d)
	}
	return list, rows.Err()
}

func (a *Auth) SignOut(ctx context.Context, user, device string) error {
	res, err := a.store.Write.ExecContext(ctx, "DELETE FROM device WHERE id = ? AND user = ?", device, user)
	if err != nil {
		return err
	}
	if n, _ := res.RowsAffected(); n == 0 {
		return ErrNotFound
	}
	return nil
}
