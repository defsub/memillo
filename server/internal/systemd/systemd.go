// Copyright 2026 defsub
// SPDX-License-Identifier: AGPL-3.0-or-later

// Package systemd tells systemd how the server is doing. Run any other way, it does nothing.
package systemd

import (
	"context"
	"log/slog"
	"net"
	"os"
	"strconv"
	"time"
)

const (
	Ready    = "READY=1"
	Stopping = "STOPPING=1"
	alive    = "WATCHDOG=1"
)

// Running is whether systemd started this and waits to hear from it.
func Running() bool { return os.Getenv("NOTIFY_SOCKET") != "" }

func Notify(state string) {
	if !Running() {
		return
	}
	c, err := net.DialUnix("unixgram", nil, &net.UnixAddr{Name: os.Getenv("NOTIFY_SOCKET"), Net: "unixgram"})
	if err == nil {
		_, err = c.Write([]byte(state))
		c.Close()
	}
	if err != nil {
		slog.Error("telling systemd failed", "state", state, "error", err)
	}
}

// Watchdog says that the server is alive, twice as often as the unit's
// WatchdogSec asks, until ctx ends.
func Watchdog(ctx context.Context) {
	usec, err := strconv.ParseInt(os.Getenv("WATCHDOG_USEC"), 10, 64)
	if err != nil || usec < 2 || os.Getenv("WATCHDOG_PID") != strconv.Itoa(os.Getpid()) {
		return
	}
	tick := time.NewTicker(time.Duration(usec) * time.Microsecond / 2)
	defer tick.Stop()
	for {
		select {
		case <-tick.C:
			Notify(alive)
		case <-ctx.Done():
			return
		}
	}
}
