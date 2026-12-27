// Copyright 2026 defsub
// SPDX-License-Identifier: AGPL-3.0-or-later

// Package position makes the strings that items and sections are ordered by.
// There is always room for another between two of them, so moving one item
// changes only that item.
package position

import "strings"

const digits = "0123456789abcdefghijklmnopqrstuvwxyz"

// Valid positions are in digits and don't end in 0: nothing fits between "a" and "a0".
func Valid(s string) bool {
	if s == "" || len(s) > 500 || s[len(s)-1] == '0' {
		return false
	}
	return strings.Trim(s, digits) == ""
}

// Between returns a position after a and before b. An empty a means the start,
// an empty b the end. If a isn't before b, b is ignored.
func Between(a, b string) string {
	if b != "" && a >= b {
		b = ""
	}
	if b == "" {
		if a == "" {
			return "i000i"
		}
		// Count upward, so that adding at the end doesn't make them longer.
		p := []byte((a + "0000")[:4])
		for i := 3; i >= 0; i-- {
			if d := strings.IndexByte(digits, p[i]); d < 35 {
				p[i] = digits[d+1]
				return string(p) + "i"
			}
			p[i] = '0'
		}
	}
	return middle(a, b)
}

func middle(a, b string) string {
	var out []byte
	for i := 0; ; i++ {
		lo, hi := 0, 36
		if i < len(a) {
			lo = strings.IndexByte(digits, a[i])
		}
		if b != "" && i < len(b) {
			hi = strings.IndexByte(digits, b[i])
		}
		if lo == hi {
			out = append(out, digits[lo])
			continue
		}
		if mid := (lo + hi) / 2; mid > lo {
			return string(append(out, digits[mid]))
		}
		// No digit fits here: keep a's, and from now on only a matters.
		out = append(out, digits[lo])
		b = ""
	}
}
