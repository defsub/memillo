// Copyright 2026 defsub
// SPDX-License-Identifier: AGPL-3.0-or-later

package auth

import (
	"context"
	"errors"
	"path/filepath"
	"testing"
	"time"

	"memillo.app/server/internal/store"
)

func setup(t *testing.T) (*Auth, *time.Time) {
	t.Helper()
	s, err := store.Open(filepath.Join(t.TempDir(), "a b?%.db"))
	if err != nil {
		t.Fatal(err)
	}
	t.Cleanup(func() { s.Close() })
	a := New(s)
	now := time.Now()
	a.now = func() time.Time { return now }
	if err := a.AddUser(t.Context(), "Ana", "password1"); err != nil {
		t.Fatal(err)
	}
	return a, &now
}

func login(t *testing.T, a *Auth, pass, code string, want error) string {
	t.Helper()
	token, err := a.Login(t.Context(), "ana", pass, code, "phone")
	if !errors.Is(err, want) {
		t.Fatalf("got %v, want %v", err, want)
	}
	return token
}

func TestPassword(t *testing.T) {
	a, _ := setup(t)
	ctx := context.Background()
	login(t, a, "password2", "", ErrDenied)
	login(t, a, "", "", ErrDenied)
	if _, err := a.Login(ctx, "nobody", "password1", "", ""); err != ErrDenied {
		t.Fatal(err)
	}
	token := login(t, a, "password1", "", nil)
	s, err := a.Check(ctx, token)
	if err != nil || s.User.Name != "Ana" || s.Script {
		t.Fatalf("%+v %v", s, err)
	}
	if _, err := a.Check(ctx, ""); err != ErrDenied {
		t.Fatal(err)
	}
	if err := a.AddUser(ctx, "ANA", "password1"); err == nil {
		t.Fatal("added the same name twice")
	}
	if err := a.SetPassword(ctx, "ana", "password3"); err != nil {
		t.Fatal(err)
	}
	if _, err := a.Check(ctx, token); err != ErrDenied {
		t.Fatal("still signed in after the password changed")
	}
	login(t, a, "password1", "", ErrDenied)
	login(t, a, "password3", "", nil)
}

func TestTOTP(t *testing.T) {
	// From RFC 6238, appendix B, cut to six digits.
	secret := b32.EncodeToString([]byte("12345678901234567890"))
	for at, want := range map[int64]string{59: "287082", 1111111109: "081804", 20000000000: "353130"} {
		if got := totp(secret, at/30); got != want {
			t.Errorf("at %d: got %s, want %s", at, got, want)
		}
	}

	a, now := setup(t)
	if _, err := a.EnableTOTP(t.Context(), "ana"); err != nil {
		t.Fatal(err)
	}
	a.store.Read.QueryRow("SELECT totp FROM user").Scan(&secret)
	code := totp(secret, now.Unix()/30)
	login(t, a, "password1", "", ErrPasscode)
	login(t, a, "password2", code, ErrDenied)
	login(t, a, "password1", code, nil)
	login(t, a, "password1", code, ErrDenied) // only once
	*now = now.Add(5 * time.Minute)
	login(t, a, "password1", code, ErrDenied)
}

func TestCode(t *testing.T) {
	a, now := setup(t)
	ctx := t.Context()
	s, _ := a.Check(ctx, login(t, a, "password1", "", nil))
	c, err := a.NewCode(ctx, "tablet")
	if err != nil {
		t.Fatal(err)
	}
	if _, err := a.Exchange(ctx, c.Secret); err != ErrPending {
		t.Fatal(err)
	}
	if d, err := a.CodeDevice(ctx, c.Code); d != "tablet" || err != nil {
		t.Fatal(d, err)
	}
	if err := a.Approve(ctx, s.User.ID, c.Code[:3]+"-"+c.Code[3:]); err != nil {
		t.Fatal(err)
	}
	if err := a.Approve(ctx, s.User.ID, c.Code); err != ErrNotFound {
		t.Fatal("approved twice")
	}
	if _, err := a.Exchange(ctx, c.Code); err != ErrNotFound {
		t.Fatal("the code itself worked as the secret")
	}
	token, err := a.Exchange(ctx, c.Secret)
	if err != nil {
		t.Fatal(err)
	}
	if _, err := a.Check(ctx, token); err != nil {
		t.Fatal(err)
	}
	if _, err := a.Exchange(ctx, c.Secret); err != ErrNotFound {
		t.Fatal("exchanged twice")
	}

	c, _ = a.NewCode(ctx, "")
	*now = now.Add(CodeAge + time.Second)
	if err := a.Approve(ctx, s.User.ID, c.Code); err != ErrNotFound {
		t.Fatal("approved an old code")
	}
}

func TestDevices(t *testing.T) {
	a, _ := setup(t)
	ctx := t.Context()
	a.AddUser(ctx, "Ben", "password1")
	s, _ := a.Check(ctx, login(t, a, "password1", "", nil))
	ben, _ := a.Login(ctx, "Ben", "password1", "", "")
	b, _ := a.Check(ctx, ben)
	script, _ := a.AddToken(ctx, s.User.ID, "script")
	if x, err := a.Check(ctx, script); err != nil || !x.Script {
		t.Fatal(x, err)
	}
	list, err := a.Devices(ctx, s)
	if err != nil || len(list) != 2 {
		t.Fatal(list, err)
	}
	if err := a.SignOut(ctx, b.User.ID, s.Device); err != ErrNotFound {
		t.Fatal("signed out someone else's device")
	}
	if err := a.SignOut(ctx, s.User.ID, s.Device); err != nil {
		t.Fatal(err)
	}
}
