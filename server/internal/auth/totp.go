// Copyright 2026 defsub
// SPDX-License-Identifier: AGPL-3.0-or-later

package auth

import (
	"crypto/hmac"
	"crypto/rand"
	"crypto/sha1"
	"crypto/subtle"
	"encoding/base32"
	"encoding/binary"
	"fmt"
	"net/url"
	"strings"
	"time"
)

// Two-factor codes, as in RFC 6238 with what every authenticator assumes:
// SHA-1, six digits, 30 seconds.

var b32 = base32.StdEncoding.WithPadding(base32.NoPadding)

func newTOTPSecret() string {
	b := make([]byte, 20)
	rand.Read(b)
	return b32.EncodeToString(b)
}

func totpURL(user, secret string) string {
	return "otpauth://totp/" + url.PathEscape("Memillo:"+user) + "?issuer=Memillo&secret=" + secret
}

func totp(secret string, step int64) string {
	key, _ := b32.DecodeString(secret)
	mac := hmac.New(sha1.New, key)
	binary.Write(mac, binary.BigEndian, step)
	sum := mac.Sum(nil)
	at := sum[len(sum)-1] & 15
	return fmt.Sprintf("%06d", (binary.BigEndian.Uint32(sum[at:])&0x7fffffff)%1_000_000)
}

// checkTOTP returns the time step a code belongs to, or 0. Clocks may differ
// by one step.
func checkTOTP(secret, code string, now time.Time) int64 {
	code = strings.ReplaceAll(code, " ", "")
	step := now.Unix() / 30
	for _, s := range []int64{step, step - 1, step + 1} {
		if subtle.ConstantTimeCompare([]byte(totp(secret, s)), []byte(code)) == 1 {
			return s
		}
	}
	return 0
}
