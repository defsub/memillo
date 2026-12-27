#!/bin/bash
# Copyright 2026 defsub
# SPDX-License-Identifier: AGPL-3.0-or-later

# Does the core's library show its C functions, and nothing else? Has it no TLS or curl of its own?
set -euo pipefail
shown=$(nm -D --defined-only "$1" | awk '{print $3}' | sort | tr '\n' ' ')
[[ $shown == "memillo_ask memillo_cancel memillo_close memillo_do memillo_fetched memillo_follow memillo_free memillo_open " ]] || {
    echo "It shows: ${shown:0:500}" >&2
    exit 1
}
if grep -q -a -E 'OpenSSL [0-9]|libcurl' "$1" || ldd "$1" | grep -E 'ssl|curl'; then
    echo "It has a network library of its own, which the system can't update" >&2
    exit 1
fi
