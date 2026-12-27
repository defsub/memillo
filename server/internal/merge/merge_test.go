// Copyright 2026 defsub
// SPDX-License-Identifier: AGPL-3.0-or-later

package merge

import (
	"encoding/json"
	"math/rand/v2"
	"os"
	"slices"
	"strings"
	"testing"
)

func TestCases(t *testing.T) {
	data, err := os.ReadFile("../../../testdata/sync/merge.json")
	if err != nil {
		t.Fatal(err)
	}
	var cases []struct {
		Name, Base, Ours, Theirs string
		Merged                   *string
	}
	if err := json.Unmarshal(data, &cases); err != nil {
		t.Fatal(err)
	}
	for _, c := range cases {
		got, ok := Lines(c.Base, c.Ours, c.Theirs)
		if ok != (c.Merged != nil) || ok && got != *c.Merged {
			t.Errorf("%s: got %q, %v", c.Name, got, ok)
		}
	}
}

// Applying a diff must give exactly the other text.
func TestDiff(t *testing.T) {
	r := rand.New(rand.NewPCG(1, 2))
	text := func(n int) []string {
		s := make([]string, r.IntN(n))
		for i := range s {
			s[i] = string(rune('a' + r.IntN(5)))
		}
		return s
	}
	for range 20000 {
		a, b := text(14), text(14)
		var out []string
		at := 0
		for _, h := range diff(a, b) {
			if h.start < at || h.end < h.start {
				t.Fatalf("hunks out of order: %q %q", a, b)
			}
			out = append(append(out, a[at:h.start]...), h.lines...)
			at = h.end
		}
		out = append(out, a[at:]...)
		if !slices.Equal(out, b) {
			t.Fatalf("diff %q %q gave %q", a, b, out)
		}
	}
}

// A clean merge has every line that either side added.
func TestKeepsAdded(t *testing.T) {
	r := rand.New(rand.NewPCG(3, 4))
	clean := 0
	for range 20000 {
		base := strings.Split("a b c d e f g h", " ")
		edit := func(mark string) []string {
			s := slices.Clone(base)
			for i := range 1 + r.IntN(3) {
				p := r.IntN(len(s))
				line := mark + string(rune('0'+i))
				if r.IntN(2) == 0 {
					s[p] = line
				} else {
					s = slices.Insert(s, p, line)
				}
			}
			return s
		}
		x, y := edit("x"), edit("y")
		got, ok := Lines(strings.Join(base, "\n"), strings.Join(x, "\n"), strings.Join(y, "\n"))
		if !ok {
			continue
		}
		clean++
		lines := strings.Split(got, "\n")
		for _, l := range append(x, y...) {
			if len(l) == 2 && !slices.Contains(lines, l) {
				t.Fatalf("%q and %q lost %q: %q", x, y, l, lines)
			}
		}
	}
	if clean < 1000 {
		t.Fatalf("only %d clean merges", clean)
	}
}

func TestLarge(t *testing.T) {
	var a, b []string
	for i := range 50000 {
		a = append(a, "a"+string(rune(i)))
		b = append(b, "b"+string(rune(i)))
	}
	if h := diff(a, b); len(h) != 1 {
		t.Fatalf("got %d hunks", len(h))
	}
}
