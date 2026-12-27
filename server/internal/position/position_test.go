// Copyright 2026 defsub
// SPDX-License-Identifier: AGPL-3.0-or-later

package position

import (
	"encoding/json"
	"math/rand/v2"
	"os"
	"slices"
	"testing"
)

func TestCases(t *testing.T) {
	data, err := os.ReadFile("../../../testdata/sync/position.json")
	if err != nil {
		t.Fatal(err)
	}
	var cases []struct{ After, Before, Position string }
	if err := json.Unmarshal(data, &cases); err != nil {
		t.Fatal(err)
	}
	for _, c := range cases {
		if got := Between(c.After, c.Before); got != c.Position {
			t.Errorf("between %q and %q: got %q, want %q", c.After, c.Before, got, c.Position)
		}
	}
}

func TestAlwaysRoom(t *testing.T) {
	r := rand.New(rand.NewPCG(1, 2))
	var all []string
	for range 3000 {
		i := r.IntN(len(all) + 1)
		if r.IntN(3) == 0 {
			i = min(1, len(all)) // keep squeezing into one place
		}
		a, b := "", ""
		if i > 0 {
			a = all[i-1]
		}
		if i < len(all) {
			b = all[i]
		}
		p := Between(a, b)
		if !Valid(p) && len(p) <= 500 || p <= a || b != "" && p >= b {
			t.Fatalf("between %q and %q: %q", a, b, p)
		}
		all = slices.Insert(all, i, p)
	}
}

func TestAddingAtTheEndStaysShort(t *testing.T) {
	p := ""
	for range 10000 {
		p = Between(p, "")
	}
	if len(p) > 5 {
		t.Fatalf("got %q", p)
	}
}
