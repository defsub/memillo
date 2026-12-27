// Copyright 2026 defsub
// SPDX-License-Identifier: AGPL-3.0-or-later

package auth

import (
	"context"
	"crypto/rand"
	"database/sql"
	"errors"
	"strings"
	"time"
)

// Signing in with a code: a new device asks for one and shows it, the user
// approves it where they're already signed in, and the device, which has been
// asking with its secret, gets a token.

const (
	CodeAge  = 10 * time.Minute
	CodeWait = 3 * time.Second // between two questions by the device
	codeLen  = 6
	maxCodes = 200
)

// No letters or digits that look alike. There are 32, so each is as likely.
const codeLetters = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"

type Code struct {
	Code   string // for the user to enter
	Secret string // for the device to exchange
}

func (a *Auth) NewCode(ctx context.Context, device string) (*Code, error) {
	now := a.now()
	if _, err := a.store.Write.ExecContext(ctx, "DELETE FROM code WHERE expires < ?", now.UnixMilli()); err != nil {
		return nil, err
	}
	for range 10 {
		b := make([]byte, codeLen)
		rand.Read(b)
		for i := range b {
			b[i] = codeLetters[b[i]&31]
		}
		secret, hash := newToken()
		res, err := a.store.Write.ExecContext(ctx, `INSERT OR IGNORE INTO code (code, hash, device, expires)
			SELECT ?, ?, ?, ? WHERE (SELECT count(*) FROM code) < ?`,
			string(b), hash, deviceName(device), now.Add(CodeAge).UnixMilli(), maxCodes)
		if err != nil {
			return nil, err
		}
		if n, _ := res.RowsAffected(); n == 1 {
			return &Code{string(b), secret}, nil
		}
	}
	return nil, ErrBusy
}

func tidyCode(s string) string {
	return strings.ToUpper(strings.NewReplacer(" ", "", "-", "").Replace(s))
}

// CodeDevice is the name of the device that a waiting code was made for, to
// show before approving it.
func (a *Auth) CodeDevice(ctx context.Context, code string) (device string, err error) {
	err = a.store.Read.QueryRowContext(ctx, "SELECT device FROM code WHERE code = ? AND user IS NULL AND expires >= ?",
		tidyCode(code), a.now().UnixMilli()).Scan(&device)
	if errors.Is(err, sql.ErrNoRows) {
		err = ErrNotFound
	}
	return device, err
}

func (a *Auth) Approve(ctx context.Context, user, code string) error {
	res, err := a.store.Write.ExecContext(ctx, "UPDATE code SET user = ? WHERE code = ? AND user IS NULL AND expires >= ?",
		user, tidyCode(code), a.now().UnixMilli())
	if err != nil {
		return err
	}
	if n, _ := res.RowsAffected(); n == 0 {
		return ErrNotFound
	}
	return nil
}

// Exchange gives the device its token once the code is approved. It returns
// ErrPending until then, and ErrNotFound when the code is used or too old.
func (a *Auth) Exchange(ctx context.Context, secret string) (string, error) {
	tx, err := a.store.Write.BeginTx(ctx, nil)
	if err != nil {
		return "", err
	}
	defer tx.Rollback()
	var user sql.NullString
	var device string
	err = tx.QueryRowContext(ctx, "SELECT user, device FROM code WHERE hash = ? AND expires >= ?", tokenHash(secret), a.now().UnixMilli()).
		Scan(&user, &device)
	if errors.Is(err, sql.ErrNoRows) {
		return "", ErrNotFound
	} else if err != nil {
		return "", err
	}
	if !user.Valid {
		return "", ErrPending
	}
	if _, err := tx.ExecContext(ctx, "DELETE FROM code WHERE hash = ?", tokenHash(secret)); err != nil {
		return "", err
	}
	token, err := a.addDevice(ctx, tx, user.String, device, "device")
	if err != nil {
		return "", err
	}
	return token, tx.Commit()
}
