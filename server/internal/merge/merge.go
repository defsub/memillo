// Copyright 2026 defsub
// SPDX-License-Identifier: AGPL-3.0-or-later

// Package merge joins two edits of the same text, line by line.
package merge

import (
	"slices"
	"strings"
)

// Lines merges ours and theirs, two edits of base. It reports false if they
// changed the same lines in different ways.
//
// Edits to neighboring lines are not a conflict, and when both added lines at
// the same place, all are kept, ours first: in notes that's nearly always
// right, and no words are lost.
func Lines(base, ours, theirs string) (string, bool) {
	switch {
	case ours == theirs || theirs == base:
		return ours, true
	case ours == base:
		return theirs, true
	}
	b := strings.Split(base, "\n")
	x := diff(b, strings.Split(ours, "\n"))
	y := diff(b, strings.Split(theirs, "\n"))

	var out []string
	at := 0 // lines of b already dealt with
	take := func(h hunk) {
		out = append(out, b[at:h.start]...)
		out = append(out, h.lines...)
		at = h.end
	}
	for len(x) > 0 || len(y) > 0 {
		switch {
		case len(y) == 0:
			take(x[0])
			x = x[1:]
		case len(x) == 0:
			take(y[0])
			y = y[1:]
		case x[0].same(y[0]):
			take(x[0])
			x, y = x[1:], y[1:]
		case x[0].adds() && y[0].adds() && x[0].start == y[0].start:
			// What both began with is there once.
			p, q := x[0].lines, y[0].lines
			n := 0
			for n < len(p) && n < len(q) && p[n] == q[n] {
				n++
			}
			take(hunk{x[0].start, x[0].end, slices.Concat(p, q[n:])})
			x, y = x[1:], y[1:]
		case x[0].before(y[0]):
			take(x[0])
			x = x[1:]
		case y[0].before(x[0]):
			take(y[0])
			y = y[1:]
		default:
			return "", false
		}
	}
	out = append(out, b[at:]...)
	return strings.Join(out, "\n"), true
}

// hunk replaces lines start to end of the base; with start == end it only adds.
type hunk struct {
	start, end int
	lines      []string
}

func (h hunk) same(o hunk) bool {
	return h.start == o.start && h.end == o.end && slices.Equal(h.lines, o.lines)
}

func (h hunk) adds() bool { return h.start == h.end }

func (h hunk) before(o hunk) bool { return h.end <= o.start }

// maxEdits bounds the work, which grows with its square. A text changed more
// than this is treated as rewritten.
const maxEdits = 2000

// diff finds what turns a into b, by Myers' algorithm.
func diff(a, b []string) []hunk {
	pre := 0
	for pre < len(a) && pre < len(b) && a[pre] == b[pre] {
		pre++
	}
	suf := 0
	for suf < len(a)-pre && suf < len(b)-pre && a[len(a)-1-suf] == b[len(b)-1-suf] {
		suf++
	}
	a, b = a[pre:len(a)-suf], b[pre:len(b)-suf]
	n, m := len(a), len(b)
	if n == 0 && m == 0 {
		return nil
	}
	whole := []hunk{{pre, pre + n, b}}
	if n == 0 || m == 0 {
		return whole
	}

	limit := min(n+m, maxEdits)
	v := make([]int, 2*limit+3)
	off := limit + 1
	var trace [][]int
	found := -1
search:
	for d := 0; d <= limit; d++ {
		trace = append(trace, slices.Clone(v[off-d-1:off+d+2]))
		for k := -d; k <= d; k += 2 {
			var x int
			if k == -d || k != d && v[off+k-1] < v[off+k+1] {
				x = v[off+k+1]
			} else {
				x = v[off+k-1] + 1
			}
			y := x - k
			for x < n && y < m && a[x] == b[y] {
				x, y = x+1, y+1
			}
			v[off+k] = x
			if x >= n && y >= m {
				found = d
				break search
			}
		}
	}
	if found < 0 {
		return whole
	}

	// Walk back, noting which lines are the same in both.
	type pair struct{ x, y int }
	var same []pair
	x, y := n, m
	for d := found; d > 0; d-- {
		t := trace[d]
		o := d + 1
		k := x - y
		pk := k - 1
		if k == -d || k != d && t[o+k-1] < t[o+k+1] {
			pk = k + 1
		}
		px := t[o+pk]
		py := px - pk
		for x > px && y > py {
			x, y = x-1, y-1
			same = append(same, pair{x, y})
		}
		x, y = px, py
	}
	for x > 0 && y > 0 {
		x, y = x-1, y-1
		same = append(same, pair{x, y})
	}
	slices.Reverse(same)

	var hs []hunk
	i, j := 0, 0
	for _, p := range append(same, pair{n, m}) {
		if p.x > i || p.y > j {
			hs = append(hs, hunk{pre + i, pre + p.x, b[j:p.y]})
		}
		i, j = p.x+1, p.y+1
	}
	return hs
}
