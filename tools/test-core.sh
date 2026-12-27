#!/bin/sh
# Tests the core, also against a real server: a throwaway one, on PORT, 3072 unless set.
# Takes Gradle's test tasks; by default the JVM's.
set -e
cd "$(dirname "$0")/.."
test $# -gt 0 || set -- :shared:jvmTest
port=${PORT:-3072}
out=$(mktemp)
PORT=$port tools/demo.sh > "$out" 2>&1 &
pid=$!
trap 'kill $pid 2>/dev/null; wait $pid 2>/dev/null; rm -f "$out"' EXIT
trap 'exit 1' INT TERM
until grep -q "^Running" "$out"; do
    kill -0 $pid 2>/dev/null || { cat "$out"; exit 1; }
    sleep 0.2
done
# One at a time: every task's tests sign in as the same users, and would change each other's notes.
MEMILLO_URL=http://127.0.0.1:$port ./gradlew --max-workers=1 "$@"
