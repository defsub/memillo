#!/bin/sh
# Runs a throwaway server with made-up notes, until Ctrl-C. Nothing is kept.
# Users ana and ben, both with the password "password". PORT is 3071 unless set.
set -e
PATH=$PATH:/opt/homebrew/bin
cd "$(dirname "$0")/../server"
port=${PORT:-3071}
url=http://127.0.0.1:$port/api
dir=$(mktemp -d)
pid=
trap 'test -z "$pid" || { kill $pid; wait $pid; } 2>/dev/null; rm -rf "$dir"' EXIT
trap 'exit 0' INT TERM

go build -o "$dir/memillo-server" ./cmd/memillo-server
printf '{"listen": "127.0.0.1:%s", "database": "%s/memillo.db"}' "$port" "$dir" > "$dir/memillo.json"
run() { "$dir/memillo-server" -config "$dir/memillo.json" "$@"; }
echo password | run user add ana
echo password | run user add ben
"$dir/memillo-server" -config "$dir/memillo.json" serve &
pid=$!
until curl -sf "$url/health" >/dev/null; do kill -0 $pid; sleep 0.1; done

token=$(curl -sf "$url/token" -d '{"user": "ana", "password": "password", "device": "demo"}' | sed 's/.*"token":"\([^"]*\)".*/\1/')
post() { curl -sf -H "Authorization: Bearer $token" "$url/$1" -d "$2"; }
id=$(post notes '{"title": "Groceries", "pinned": true, "items": ["Milk", "Bread", {"text": "Eggs", "checked": true}]}' |
    sed 's/^{"id":"\([^"]*\)".*/\1/')
curl -sf -X PUT -H "Authorization: Bearer $token" "$url/notes/$id/members/ben" >/dev/null
post notes '{"title": "Paint", "body": "# Kitchen\n\n- walls: *Sea salt*\n- trim: white", "color": "teal"}' >/dev/null

echo "Running at $url; ana's token: $token"
wait $pid
