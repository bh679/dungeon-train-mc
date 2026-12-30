#!/usr/bin/env bash
# Two separate "worlds" (two Java processes running the mod's real live room link, no game around
# them) meet through the real relay, started here on this machine, and trade a message. Passes when
# one is matched as host, the other as joiner, and each prints the other's line.
#
#   scripts/liveroom/two-world-check.sh [udpPort]      default 47311 (never the relay's own 47100)
#
# Needs node 20+, a JDK 21, and a checkout of the relay (bh679/dt-live-relay) at $DT_LIVE_RELAY,
# default ~/Projects/dt-live-relay. Compiles and makes its test keys in a temp folder; touches
# nothing in either repo. The keys and tickets are throwaway and are never printed.
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
PORT="${1:-47311}"
RELAY="${DT_LIVE_RELAY:-$HOME/Projects/dt-live-relay}"
MAIN="$ROOT/src/main/java/games/brennan/dungeontrain/liveroom"
PROBE="$ROOT/src/test/java/games/brennan/dungeontrain/liveroom/LiveRoomProbe.java"

if [ ! -f "$RELAY/src/server.js" ]; then
  echo "No relay checkout at $RELAY. Clone bh679/dt-live-relay there, or set DT_LIVE_RELAY." >&2
  exit 2
fi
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

# A throwaway ticket issuer, and one ticket per world (two different players: the relay never pairs a player with themself).
node "$RELAY/scripts/make-keys.js" "$WORK/keys" > "$WORK/keys.env"
TICKET_PUBLIC_KEY="$(sed -n 's/^TICKET_PUBLIC_KEY=//p' "$WORK/keys.env")"
SCORE_KEY="$(sed -n 's/^SCORE_KEY=//p' "$WORK/keys.env")"
TICKET_A="$(node "$RELAY/scripts/sign-ticket.js" "$WORK/keys/issuer.key" 000000000000000000000000000000aa WorldA 5)"
TICKET_B="$(node "$RELAY/scripts/sign-ticket.js" "$WORK/keys/issuer.key" 000000000000000000000000000000bb WorldB 5)"

PORT="$PORT" BIND=127.0.0.1 TICKET_PUBLIC_KEY="$TICKET_PUBLIC_KEY" SCORE_KEY="$SCORE_KEY" \
  RELAY_SECRET="$(node -e 'console.log(require("crypto").randomBytes(32).toString("hex"))')" \
  node "$RELAY/src/server.js" > "$WORK/relay.log" 2>&1 &
RELAY_PID=$!
sleep 1
if ! kill -0 "$RELAY_PID" 2>/dev/null; then
  echo "The relay did not start. Is UDP port $PORT in use?" >&2
  cat "$WORK/relay.log" >&2
  exit 2
fi

CP="$WORK/classes:$SLF4J"
ROOM="check-$$"
# World A is already inside its room, so it is the host; world B is still approaching.
java -cp "$CP" games.brennan.dungeontrain.liveroom.LiveRoomProbe "127.0.0.1:$PORT" "$ROOM" worldA "$TICKET_A" inside > "$WORK/a.log" 2>&1 &
A_PID=$!
sleep 2
java -cp "$CP" games.brennan.dungeontrain.liveroom.LiveRoomProbe "127.0.0.1:$PORT" "$ROOM" worldB "$TICKET_B" > "$WORK/b.log" 2>&1 &
B_PID=$!

A_EXIT=0; wait "$A_PID" || A_EXIT=$?
B_EXIT=0; wait "$B_PID" || B_EXIT=$?

echo "--- world A (pid $A_PID) ---"; grep '^world' "$WORK/a.log" || cat "$WORK/a.log"
echo "--- world B (pid $B_PID) ---"; grep '^world' "$WORK/b.log" || cat "$WORK/b.log"

FAIL=0
grep -q '^worldA STATE NOBODY_YET$' "$WORK/a.log" || { echo "FAIL: world A was not told nobody yet"; FAIL=1; }
grep -q '^worldA STATE MATCHED_HOST$' "$WORK/a.log" || { echo "FAIL: world A was not matched as host"; FAIL=1; }
grep -q '^worldB STATE MATCHED_JOINER$' "$WORK/b.log" || { echo "FAIL: world B was not matched as joiner"; FAIL=1; }
grep -q '^worldA PEERS \[WorldB\]$' "$WORK/a.log" || { echo "FAIL: world A was not told who world B is"; FAIL=1; }
grep -q '^worldA HEARD hello from worldB$' "$WORK/a.log" || { echo "FAIL: world A did not hear world B"; FAIL=1; }
grep -q '^worldB HEARD hello from worldA$' "$WORK/b.log" || { echo "FAIL: world B did not hear world A"; FAIL=1; }
[ "$A_EXIT" -eq 0 ] && [ "$B_EXIT" -eq 0 ] || { echo "FAIL: exit codes $A_EXIT and $B_EXIT"; FAIL=1; }

if [ "$FAIL" -eq 0 ]; then echo "PASS: two worlds matched through the real relay and heard each other"; else echo "--- relay ---"; cat "$WORK/relay.log"; fi
exit "$FAIL"
