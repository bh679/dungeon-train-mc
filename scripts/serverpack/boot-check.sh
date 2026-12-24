#!/usr/bin/env bash
# Build the server pack, install it with its own installer, and boot the dedicated server.
#
# This is the automated check that a server owner following docs/guides/server.md gets a server
# that starts: the same Install.java, the same mod list (every modpack file marked server-side),
# real jars on a real NeoForge server. The Dungeon Train jar is the one just built.
#
# Passes only when the server reaches "Done", answers a status ping, and stops cleanly.
#
# Usage: scripts/serverpack/boot-check.sh [path/to/dungeontrain-<version>.jar]
#   SERVERPACK_CACHE   where downloaded jars and the resolved pack are kept
#                      (default ~/.cache/dungeontrain-serverpack)
#   SERVERPACK_PORT    port to boot on (default 25741; never the shared test ports)
#   SERVERPACK_XMX     server heap (default 4G)
#   SERVERPACK_KEEP=1  on success, leave the server folder in place (to join it by hand)
set -euo pipefail

HERE="$(cd "$(dirname "$0")" && pwd)"
REPO="$(cd "$HERE/../.." && pwd)"
CACHE="${SERVERPACK_CACHE:-$HOME/.cache/dungeontrain-serverpack}"
PORT="${SERVERPACK_PORT:-25741}"
XMX="${SERVERPACK_XMX:-4G}"
BOOT_TIMEOUT=600

# Gradle provisions a JDK 21 for the build; reuse it when the shell's java is older.
find_jdk21() {
  local candidate
  while IFS= read -r candidate; do
    if "$candidate" -version 2>&1 | head -1 | grep -q '"21\.'; then
      echo "${candidate%/bin/java}"; return 0
    fi
  done < <(find "$HOME/.gradle/jdks" -maxdepth 6 -type f -name java -path "*/bin/java" 2>/dev/null)
  return 1
}
if [ -z "${JAVA_HOME:-}" ] || ! "${JAVA_HOME}/bin/java" -version 2>&1 | head -1 | grep -q '"21\.'; then
  JAVA_HOME="$(find_jdk21 || true)"
fi
[ -n "${JAVA_HOME:-}" ] && [ -x "$JAVA_HOME/bin/java" ] || { echo "ERROR: no JDK 21 found; set JAVA_HOME." >&2; exit 2; }
export JAVA_HOME
JAVA="$JAVA_HOME/bin/java"

DT_JAR="${1:-$(ls -t "$REPO"/build/libs/dungeontrain-*.jar 2>/dev/null | grep -v -- '-sources\.jar$' | grep -v -- '-curseforge\.jar$' | head -1 || true)}"
[ -n "$DT_JAR" ] && [ -f "$DT_JAR" ] || { echo "ERROR: no Dungeon Train jar; run ./gradlew build first." >&2; exit 2; }

mkdir -p "$CACHE" "$REPO/build/serverpack-boot"
WORK="$(mktemp -d "$REPO/build/serverpack-boot/run.XXXXXX")"
SERVER="$WORK/server"
LOG="$WORK/server.log"
mkdir -p "$SERVER"

# Resolving ~60 pins from Modrinth takes a while and can fail; the answer only changes when one
# of these files does, so the built pack is cached under their combined hash.
PACK_KEY="$(cat "$REPO/modpack/modpack.config.json" "$REPO/scripts/modpack/build-serverpack.py" \
  "$REPO/scripts/modpack/build-mrpack.py" "$REPO"/modpack/server/* \
  <(grep -E '^(minecraft_version|modpack_neo_version)=' "$REPO/gradle.properties") | shasum -a 256 | cut -c1-16)"
PACK="$CACHE/pack-$PACK_KEY.zip"
if [ ! -f "$PACK" ]; then
  echo "==> Building the server pack from modpack.config.json"
  python3 "$REPO/scripts/modpack/build-serverpack.py" --resolve --output "$PACK.tmp"
  mv "$PACK.tmp" "$PACK"
fi

echo "==> Installing into ${SERVER#"$REPO"/}"
unzip -q "$PACK" -d "$SERVER"
( cd "$SERVER" && "$JAVA" Install.java --cache "$CACHE" ) | grep -v ' ok$\| from cache$' || { echo "ERROR: installer failed" >&2; exit 1; }
[ -f "$SERVER/.dungeontrain-server-pack" ] || { echo "ERROR: installer did not finish" >&2; exit 1; }
cp "$DT_JAR" "$SERVER/mods/"
echo "  + $(basename "$DT_JAR") (this build)"
echo "  $(ls "$SERVER/mods" | wc -l | tr -d ' ') jars in mods/"

# Test-only settings. A real owner accepts the EULA themselves; the installer never does.
echo "eula=true" > "$SERVER/eula.txt"
printf 'server-port=%s\nlevel-seed=dungeontrain-boot-check\nmax-players=2\nenable-rcon=false\n' "$PORT" >> "$SERVER/server.properties"
printf -- '-Xmx%s\n' "$XMX" > "$SERVER/user_jvm_args.txt"

NEO="$(awk -F'\t' '$1=="#neoforge"{print $2}' "$SERVER/server-mods.tsv")"
echo "==> Booting (NeoForge $NEO, port $PORT)"
mkfifo "$WORK/stdin"
( cd "$SERVER" && exec "$JAVA" @user_jvm_args.txt @"libraries/net/neoforged/neoforge/$NEO/unix_args.txt" --nogui ) \
  < "$WORK/stdin" > "$LOG" 2>&1 &
JVM=$!
exec 3> "$WORK/stdin"
cleanup() { exec 3>&- 2>/dev/null || true; kill "$JVM" 2>/dev/null || true; }
trap cleanup EXIT

START=$SECONDS
BOOTED=0
while kill -0 "$JVM" 2>/dev/null; do
  if grep -qaE 'Done \([0-9.]+s\)! For help' "$LOG"; then BOOTED=1; break; fi
  if [ $((SECONDS - START)) -ge "$BOOT_TIMEOUT" ]; then break; fi
  sleep 2
done

FAIL=0
fail() { echo "  FAIL: $1"; FAIL=1; }

if [ "$BOOTED" = 1 ]; then
  echo "  server reached Done after $((SECONDS - START)) s"
  # The status answer only exists once the first server tick has finished, a while after "Done".
  PINGED=0
  for _ in $(seq 1 30); do
    if PING_OUT="$(python3 "$HERE/status-ping.py" --port "$PORT" 2>&1)"; then PINGED=1; break; fi
    kill -0 "$JVM" 2>/dev/null || break
    sleep 3
  done
  echo "  $PING_OUT"
  [ "$PINGED" = 1 ] || fail "no answer to a status ping on port $PORT"
  echo "stop" >&3
  for _ in $(seq 1 90); do kill -0 "$JVM" 2>/dev/null || break; sleep 2; done
  if kill -0 "$JVM" 2>/dev/null; then fail "server did not stop within 180 s of 'stop'"; fi
else
  fail "server never reached Done (waited $((SECONDS - START)) s)"
fi

# Logs carry ANSI colour codes, so grep with -a and match on the stable text.
if grep -qaE "Missing or unsupported mandatory dependencies|Mod Loading has failed|LoadingFailedException" "$LOG"; then
  fail "mod loading failed"
  grep -aoE "Mod ID: '[^']+', Requested by: '[^']+', Expected range: '[^']+', Actual version: '[^']+'" "$LOG" | sort -u | sed 's/^/    /'
fi
if grep -qaE "Mixin apply (for mod [a-z_]+ )?failed|MixinApplyError|InvalidMixinException|Attempted to load class .* for invalid dist DEDICATED_SERVER" "$LOG"; then
  fail "a mixin or a client-only class failed on the dedicated server"
  grep -aE "Mixin apply|MixinApplyError|InvalidMixinException|invalid dist DEDICATED_SERVER" "$LOG" | head -10 | cut -c1-300 | sed 's/^/    /'
fi
# Servers are still being tested: every world a dedicated server loads must be marked Server Test
# (cheat/ServerTest.ACTIVE). The release that ends testing flips that switch and removes this check.
if ! grep -qaF "[DungeonTrain] Server Test world" "$LOG"; then
  fail "the world was not marked Server Test (cheat/ServerTest.ACTIVE; see docs/guides/server.md)"
fi
if ls "$SERVER"/crash-reports/*.txt >/dev/null 2>&1; then
  fail "the server wrote a crash report"
  head -30 "$(ls "$SERVER"/crash-reports/*.txt | head -1)" | sed 's/^/    /'
fi

if [ "$FAIL" = 0 ]; then
  echo "RESULT: SERVER PACK BOOTS CLEAN"
  cp "$LOG" "$REPO/build/serverpack-boot/last-success.log"
  if [ "${SERVERPACK_KEEP:-}" = 1 ]; then
    echo "  kept: ${SERVER#"$REPO"/}"
  else
    python3 -c 'import shutil, sys; shutil.rmtree(sys.argv[1])' "$WORK"
  fi
  exit 0
fi
echo "RESULT: SERVER PACK DID NOT BOOT CLEAN"
echo "  log: ${LOG#"$REPO"/}"
tail -40 "$LOG" | cut -c1-300 | sed 's/^/    /'
exit 1
