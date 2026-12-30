#!/usr/bin/env bash
# Two separate "worlds" (two Java processes running the mod's real live room link, no game around
# them) meet through the relay prototype and trade a message. Passes when one is matched as host,
# the other as joiner, and each prints the other's line.
#
#   scripts/liveroom/two-world-check.sh [udpPort]      default 47311 (the relay's TCP twin takes port+1)
#
# Needs node and a JDK 21. Compiles into a temp folder; touches nothing in the repo.
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
PORT="${1:-47311}"
MAIN="$ROOT/src/main/java/games/brennan/dungeontrain/liveroom"
PROBE="$ROOT/src/test/java/games/brennan/dungeontrain/liveroom/LiveRoomProbe.java"

SLF4J="$(find "${GRADLE_USER_HOME:-$HOME/.gradle}/caches/modules-2/files-2.1/org.slf4j/slf4j-api" -name 'slf4j-api-2*.jar' 2>/dev/null | sort | tail -1)"
if [ -z "$SLF4J" ]; then
  echo "No slf4j-api 2.x jar in the Gradle cache. Run ./gradlew build -x test once, then try again." >&2
  exit 2
fi

WORK="$(mktemp -d)"
RELAY_PID=""
cleanup() {
  if [ -n "$RELAY_PID" ]; then kill "$RELAY_PID" 2>/dev/null || true; fi
  rm -r "$WORK"
}
trap cleanup EXIT

# Everything in the package except LiveRooms.java, the one file that needs the game.
SOURCES=()
while IFS= read -r file; do SOURCES+=("$file"); done \
  < <(find "$MAIN" -name '*.java' ! -name 'LiveRooms.java')
javac -nowarn -d "$WORK/classes" -cp "$SLF4J" "${SOURCES[@]}" "$PROBE"

node "$ROOT/scripts/liveroom/stub-relay/relay.js" "$PORT" "$((PORT + 1))" &
RELAY_PID=$!
sleep 1
if ! kill -0 "$RELAY_PID" 2>/dev/null; then
  echo "The relay did not start. Is port $PORT or $((PORT + 1)) in use?" >&2
  exit 2
fi

CP="$WORK/classes:$SLF4J"
ROOM="check-$$"
java -cp "$CP" games.brennan.dungeontrain.liveroom.LiveRoomProbe "127.0.0.1:$PORT" "$ROOM" worldA > "$WORK/a.log" 2>&1 &
A_PID=$!
sleep 1
java -cp "$CP" games.brennan.dungeontrain.liveroom.LiveRoomProbe "127.0.0.1:$PORT" "$ROOM" worldB > "$WORK/b.log" 2>&1 &
B_PID=$!

A_EXIT=0; wait "$A_PID" || A_EXIT=$?
B_EXIT=0; wait "$B_PID" || B_EXIT=$?

echo "--- world A (pid $A_PID) ---"; grep '^world' "$WORK/a.log" || cat "$WORK/a.log"
echo "--- world B (pid $B_PID) ---"; grep '^world' "$WORK/b.log" || cat "$WORK/b.log"

FAIL=0
grep -q '^worldA STATE MATCHED_HOST$' "$WORK/a.log" || { echo "FAIL: world A was not matched as host"; FAIL=1; }
grep -q '^worldB STATE MATCHED_JOINER$' "$WORK/b.log" || { echo "FAIL: world B was not matched as joiner"; FAIL=1; }
grep -q '^worldA HEARD hello from worldB$' "$WORK/a.log" || { echo "FAIL: world A did not hear world B"; FAIL=1; }
grep -q '^worldB HEARD hello from worldA$' "$WORK/b.log" || { echo "FAIL: world B did not hear world A"; FAIL=1; }
[ "$A_EXIT" -eq 0 ] && [ "$B_EXIT" -eq 0 ] || { echo "FAIL: exit codes $A_EXIT and $B_EXIT"; FAIL=1; }

if [ "$FAIL" -eq 0 ]; then echo "PASS: two worlds matched and heard each other"; fi
exit "$FAIL"
