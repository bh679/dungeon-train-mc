#!/usr/bin/env bash
# Two separate "worlds" (two Java processes running the mod's real live room link, no game around
# them) each fetch their own room ticket, meet through the real relay, started here on this machine,
# and trade a message. Passes when each got a ticket on its second ask (the first is answered 503 on
# purpose), one is matched as host, the other as joiner, and each prints the other's line; then world
# B leaves and the relay tells world A "left" (so it took B's LEAVE, side key and all), the relay acks
# each world's result, and world A, still inside its room, looks again and is told "nobody yet".
# The two worlds stamp different rooms: any room can be joined.
#
# Then a second pair at another room: world C looks, turns Free Play while it waits, and world D
# arrives at the same room afterwards. Passes when C drops its look and D is never matched with it.
#
#   scripts/liveroom/two-world-check.sh [udpPort] [ticketPort]
#       defaults 47311 (never the relay's own 47100) and 47312
#
# The tickets come from scripts/liveroom/ticket-stub.js, which answers in the shape of the website
# relay's ticket route. Nobody hands a world a ticket.
#
# Needs node 20+, a JDK 21, and a checkout of the relay (bh679/dt-live-relay) at $DT_LIVE_RELAY,
# default ~/Projects/dt-live-relay. Compiles and makes its test keys in a temp folder; touches
# nothing in either repo. The keys and tickets are throwaway and are never printed.
#
# The relay must be at protocol version 2 (v0.05.0000 or later): pull the checkout if this fails on
# "left" or on the results. It is started with ALLOW_REPEAT_PAIRS=1, a test-rig switch: without it the
# same two players are not matched twice in a row.
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
PORT="${1:-47311}"
TICKET_PORT="${2:-47312}"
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

GSON="$(find "${GRADLE_USER_HOME:-$HOME/.gradle}/caches/modules-2/files-2.1/com.google.code.gson/gson" -name 'gson-2*.jar' ! -name '*sources*' 2>/dev/null | sort | tail -1)"
if [ -z "$GSON" ]; then
  echo "No gson 2.x jar in the Gradle cache. Run ./gradlew build -x test once, then try again." >&2
  exit 2
fi

WORK="$(mktemp -d)"
RELAY_PID=""
STUB_PID=""
cleanup() {
  if [ -n "$RELAY_PID" ]; then kill "$RELAY_PID" 2>/dev/null || true; fi
  if [ -n "$STUB_PID" ]; then kill "$STUB_PID" 2>/dev/null || true; fi
  wait 2>/dev/null || true
  rm -r "$WORK"
}
trap cleanup EXIT

# Everything in the package except LiveRooms.java, the one file that needs the game.
SOURCES=()
while IFS= read -r file; do SOURCES+=("$file"); done \
  < <(find "$MAIN" -name '*.java' ! -name 'LiveRooms.java')
javac -nowarn -d "$WORK/classes" -cp "$SLF4J:$GSON" "${SOURCES[@]}" "$PROBE"

# A throwaway ticket issuer. The stub signs with it; the relay checks with its public half.
node "$RELAY/scripts/make-keys.js" "$WORK/keys" > "$WORK/keys.env"
TICKET_PUBLIC_KEY="$(sed -n 's/^TICKET_PUBLIC_KEY=//p' "$WORK/keys.env")"
SCORE_KEY="$(sed -n 's/^SCORE_KEY=//p' "$WORK/keys.env")"

# SCORE_KEY is the key the ticket stub seals scores with (it reads it from the same issuer file): the
# relay refuses a ticket whose score it cannot open.
PORT="$PORT" BIND=127.0.0.1 TICKET_PUBLIC_KEY="$TICKET_PUBLIC_KEY" SCORE_KEY="$SCORE_KEY" ALLOW_REPEAT_PAIRS=1 \
  RELAY_SECRET="$(node -e 'console.log(require("crypto").randomBytes(32).toString("hex"))')" \
  node "$RELAY/src/server.js" > "$WORK/relay.log" 2>&1 &
RELAY_PID=$!
sleep 1
if ! kill -0 "$RELAY_PID" 2>/dev/null; then
  echo "The relay did not start. Is UDP port $PORT in use?" >&2
  cat "$WORK/relay.log" >&2
  exit 2
fi

node "$ROOT/scripts/liveroom/ticket-stub.js" "$TICKET_PORT" "$WORK/keys/issuer.key" "$RELAY" > "$WORK/stub.log" 2>&1 &
STUB_PID=$!
sleep 1
if ! kill -0 "$STUB_PID" 2>/dev/null; then
  echo "The ticket stub did not start. Is TCP port $TICKET_PORT in use?" >&2
  cat "$WORK/stub.log" >&2
  exit 2
fi
TICKETS="http://127.0.0.1:$TICKET_PORT/dev"

CP="$WORK/classes:$SLF4J:$GSON"
ROOM="check-$$"
# World A is already inside its room, so it is the host; world B is still approaching, at another room.
# A stays when B leaves, and then looks again.
java -cp "$CP" games.brennan.dungeontrain.liveroom.LiveRoomProbe "127.0.0.1:$PORT" "$ROOM" worldA "$TICKETS" inside stay > "$WORK/a.log" 2>&1 &
A_PID=$!
sleep 3
java -cp "$CP" games.brennan.dungeontrain.liveroom.LiveRoomProbe "127.0.0.1:$PORT" "$ROOM-other" worldB "$TICKETS" > "$WORK/b.log" 2>&1 &
B_PID=$!

A_EXIT=0; wait "$A_PID" || A_EXIT=$?
B_EXIT=0; wait "$B_PID" || B_EXIT=$?

echo "--- world A (pid $A_PID) ---"; grep '^world' "$WORK/a.log" || cat "$WORK/a.log"
echo "--- world B (pid $B_PID) ---"; grep '^world' "$WORK/b.log" || cat "$WORK/b.log"

echo "--- ticket stub ---"; grep '^ticket [0-9]' "$WORK/stub.log" || cat "$WORK/stub.log"

# World C waits at its own room and turns Free Play 3 s in. World D comes to that room after, while the
# relay would still remember an unwithdrawn look, and must wait alone.
ROOM2="check-freeplay-$$"
java -cp "$CP" games.brennan.dungeontrain.liveroom.LiveRoomProbe "127.0.0.1:$PORT" "$ROOM2" worldC "$TICKETS" inside freeplay-after=3000 alone-for=9000 > "$WORK/c.log" 2>&1 &
C_PID=$!
sleep 4
java -cp "$CP" games.brennan.dungeontrain.liveroom.LiveRoomProbe "127.0.0.1:$PORT" "$ROOM2" worldD "$TICKETS" alone-for=6000 > "$WORK/d.log" 2>&1 &
D_PID=$!
C_EXIT=0; wait "$C_PID" || C_EXIT=$?
D_EXIT=0; wait "$D_PID" || D_EXIT=$?

echo "--- world C (pid $C_PID) ---"; grep '^world' "$WORK/c.log" || cat "$WORK/c.log"
echo "--- world D (pid $D_PID) ---"; grep '^world' "$WORK/d.log" || cat "$WORK/d.log"

FAIL=0
grep -q '^worldC STATE NOBODY_YET$' "$WORK/c.log" || { echo "FAIL: world C never reached the relay before it turned Free Play"; FAIL=1; }
grep -q '^worldC STATE GATE_CLOSED (a rider is in Free Play)$' "$WORK/c.log" || { echo "FAIL: world C did not drop its look when it turned Free Play"; FAIL=1; }
grep -q '^worldD STATE NOBODY_YET$' "$WORK/d.log" || { echo "FAIL: world D did not reach the relay"; FAIL=1; }
if grep -q 'MATCHED\|PEER_GONE\|PEERS\|HEARD' "$WORK/c.log" "$WORK/d.log"; then echo "FAIL: a world that turned Free Play was matched"; FAIL=1; fi
if grep -q 'worldC' "$WORK/d.log"; then echo "FAIL: world D was told about world C"; FAIL=1; fi
[ "$C_EXIT" -eq 0 ] && [ "$D_EXIT" -eq 0 ] || { echo "FAIL: exit codes $C_EXIT and $D_EXIT for worlds C and D"; FAIL=1; }

for world in worldA worldB; do
  [ "$(grep -c "^ticket 503 $world\$" "$WORK/stub.log")" -eq 1 ] || { echo "FAIL: $world was not told to try again exactly once"; FAIL=1; }
done
# World A fetches a second ticket for its second look.
[ "$(grep -c '^ticket 200 worldA$' "$WORK/stub.log")" -eq 2 ] || { echo "FAIL: world A did not get one ticket per look"; FAIL=1; }
[ "$(grep -c '^ticket 200 worldB$' "$WORK/stub.log")" -eq 1 ] || { echo "FAIL: world B did not get exactly one ticket"; FAIL=1; }
grep -q '^worldA STATE PEER_GONE (the other side left)$' "$WORK/a.log" || { echo "FAIL: the relay did not take world B's LEAVE (world A was not told it left)"; FAIL=1; }
grep -q '^worldA RESULT taken$' "$WORK/a.log" || { echo "FAIL: the relay did not ack world A's result"; FAIL=1; }
grep -q '^worldB RESULT taken$' "$WORK/b.log" || { echo "FAIL: the relay did not ack world B's result"; FAIL=1; }
grep -q '^worldA AGAIN waiting to be joined$' "$WORK/a.log" || { echo "FAIL: world A, still inside, could not look again"; FAIL=1; }
grep -q '^worldA STATE NOBODY_YET$' "$WORK/a.log" || { echo "FAIL: world A was not told nobody yet"; FAIL=1; }
grep -q '^worldA STATE MATCHED_HOST$' "$WORK/a.log" || { echo "FAIL: world A was not matched as host"; FAIL=1; }
grep -q '^worldB STATE MATCHED_JOINER$' "$WORK/b.log" || { echo "FAIL: world B was not matched as joiner"; FAIL=1; }
grep -q '^worldA PEERS \[worldB\]$' "$WORK/a.log" || { echo "FAIL: world A was not told who world B is"; FAIL=1; }
grep -q '^worldA HEARD hello from worldB$' "$WORK/a.log" || { echo "FAIL: world A did not hear world B"; FAIL=1; }
grep -q '^worldB HEARD hello from worldA$' "$WORK/b.log" || { echo "FAIL: world B did not hear world A"; FAIL=1; }
[ "$A_EXIT" -eq 0 ] && [ "$B_EXIT" -eq 0 ] || { echo "FAIL: exit codes $A_EXIT and $B_EXIT"; FAIL=1; }

if [ "$FAIL" -eq 0 ]; then echo "PASS: two worlds at different rooms fetched their own tickets, matched through the real relay and heard each other; the relay took the LEAVE and acked both results; the host looked again; a world that turned Free Play mid-look was matched with nobody"; else echo "--- relay ---"; cat "$WORK/relay.log"; fi
exit "$FAIL"
