#!/usr/bin/env bash
# Stage an exact mods/ set into a real NeoForge server and report how mod loading ended.
#
# Usage: scripts/deptest/run-case.sh "<case name>" <mod-key> [<mod-key> ...]
#
# Mod keys:
#   dt         the freshly built Dungeon Train jar (build/libs/)
#   dtcf       the freshly built CurseForge-only jar (build/libs/*-curseforge.jar)
#   sable      the pinned Sable build
#   ain ais pmob ecp te  the five un-bundled sibling mods, at their pinned versions
#   perks      Dungeon Perks, un-bundled too, at its pinned version
#   kt db sff  the three hybrid siblings (also jarJar'd in the DT jar), at their pinned versions
#   fp moon    Fast Paintings + its Moonlight library (third-party required deps)
#   bn bclib wover wunder  BetterNether: New Dawn + its three libraries (third-party required deps)
#   be         BetterEnd: New Dawn (shares BetterNether's three libraries)
#   wwoo cristel bop tb glitch  WWOO + Cristel Lib, Biomes O' Plenty + TerraBlender + GlitchCore
#   blc                         Big Lost City
#   lctf       Lost City Terrain Fit (hybrid: jarJar'd AND a CurseForge sibling)
#   vb pf      VanillaBackport + its Platform library (third-party required deps)
#   dd         Deeper Darker (third-party required dep — the Deeper Dark pass's Otherside)
#   ppro       Piglin Proliferation (third-party required dep — carriage piglins)
#   exp expp   Exposure + its Polaroid add-on (third-party required deps)
#              (second-lap overworld mods, third-party required deps)
#   sp         Sable Pathfinder (Modrinth-required, `optional` in mods.toml — absent on CurseForge)
#   pmob-new   PlayerMob ABOVE the declared floor (uses playermob_version)
#   pmob-old   PlayerMob BELOW the declared floor (downloaded, see README)
#   te-old     Trade Everything BELOW the declared floor (downloaded, see README)
#   watut coro What Are They Up To + its CoroUtil library (modpack companions, downloaded by
#              setup.sh at the modpack's pins — not Gradle deps, so not in the Gradle cache)
#
# Everything is resolved from the Gradle cache, so the versions tested are exactly the ones
# gradle.properties declares — there is no second list to keep in sync.
#
# Expected result (optional, environment; run-all.sh sets both):
#   EXPECT="start"                       the server must start cleanly
#   EXPECT="refuse <modid>[=<version>] ..."  exactly these mods must be named in the dependency error;
#                                        `=<version>` also pins the version reported (default [MISSING])
#   EXPECT_LOG=$'<regex>\n!<regex>'       lines the log must have, or with `!` must not have
#
# CASE_TIMEOUT=<seconds> (default 300) is how long a boot may take; raise it on a busy machine.
#
# Exit code: 0 = as expected (or nothing was expected), 1 = not as expected, 2 = could not run
# (no server, no JDK 21, a missing jar).
#
# See README.md for why ./gradlew runServer cannot substitute for this.
set -uo pipefail

HERE="$(cd "$(dirname "$0")" && pwd)"
REPO="$(cd "$HERE/../.." && pwd)"
SERVER="$HERE/server"
GC="$HOME/.gradle/caches/modules-2/files-2.1"

prop() { grep "^$1=" "$REPO/gradle.properties" | head -1 | cut -d= -f2-; }

# What the modpacks install. NEO_VERSION=<neo_version> tests the oldest NeoForge DT accepts instead.
NEO_VERSION="${NEO_VERSION:-$(prop modpack_neo_version)}"
ARGS_FILE="libraries/net/neoforged/neoforge/$NEO_VERSION/unix_args.txt"

# Gradle provisions a JDK 21 for the build; reuse it so this doesn't depend on the shell's
# default java (which on this project's machines is often 8 or 17 and cannot run MC 1.21.1).
find_jdk21() {
  # Layout differs by OS: macOS nests <dist>/<jdk>/Contents/Home, Linux is <dist>/<jdk>.
  # Match on an actual java binary rather than guessing the shape, and confirm the version.
  local candidate
  while IFS= read -r candidate; do
    if "$candidate" -version 2>&1 | head -1 | grep -q '"21\.'; then
      # strip /bin/java to get JAVA_HOME
      echo "${candidate%/bin/java}"
      return 0
    fi
  done < <(find "$HOME/.gradle/jdks" -maxdepth 6 -type f -name java -path "*/bin/java" 2>/dev/null)
  return 1
}

if [ -z "${JAVA_HOME:-}" ] || [ ! -x "${JAVA_HOME:-}/bin/java" ]; then
  JAVA_HOME="$(find_jdk21 || true)"
fi
if [ -z "$JAVA_HOME" ] || [ ! -x "$JAVA_HOME/bin/java" ]; then
  echo "ERROR: no JDK 21 found. Set JAVA_HOME to a Java 21 install." >&2
  exit 2
fi
export JAVA_HOME

# Newest non-sources jar under a Gradle cache module directory.
cached() { find "$GC/$1/$2" -name "*.jar" ! -name "*sources*" 2>/dev/null | head -1; }

resolve() {
  case "$1" in
    dt)       ls -t "$REPO"/build/libs/dungeontrain-*.jar 2>/dev/null | grep -v -- '-sources\.jar$' | grep -v -- '-curseforge\.jar$' | head -1 ;;
    # The CurseForge-only jar: the main jar minus the jarJar'd Stream Detect + DPI Bypass Detect.
    dtcf)     ls -t "$REPO"/build/libs/dungeontrain-*-curseforge.jar 2>/dev/null | head -1 ;;
    sable)    cached "maven.modrinth/sable"          "$(prop sable_version)" ;;
    ain)      cached "bh679/adventureitemnames"      "$(prop adventureitemnames_version)" ;;
    ais)      cached "bh679/adventureitemstats"      "$(prop adventureitemstats_version)" ;;
    ecp)      cached "bh679/enderchestpersistence"   "$(prop enderchestpersistence_version)" ;;
    te)       cached "bh679/tradeeverything"         "$(prop tradeeverything_version)" ;;
    perks)    cached "bh679/dungeonperks"            "$(prop dungeonperks_version)" ;;
    # Third-party required deps, keyed by Modrinth VERSION ID (see gradle.properties).
    fp)       cached "maven.modrinth/fast-paintings" "$(prop fastpaintings_version)" ;;
    moon)     cached "maven.modrinth/moonlight"      "$(prop moonlight_version)" ;;
    vista)    cached "maven.modrinth/vista_tv"       "$(prop vista_version)" ;;
    sp)       cached "maven.modrinth/sable-pathfinder" "$(prop sablepathfinder_version)" ;;
    bn)       cached "maven.modrinth/betternether-neoforge" "$(prop betternether_version)" ;;
    bclib)    cached "maven.modrinth/bclib-neoforge"        "$(prop bclib_version)" ;;
    wover)    cached "maven.modrinth/worldweaver-neoforge"  "$(prop worldweaver_version)" ;;
    wunder)   cached "maven.modrinth/wunderlib-neoforge"    "$(prop wunderlib_version)" ;;
    be)       cached "maven.modrinth/betterend-neoforge"    "$(prop betterend_version)" ;;
    wwoo)     cached "maven.modrinth/wwoo"            "$(prop wwoo_version)" ;;
    cristel)  cached "maven.modrinth/cristel-lib"     "$(prop cristellib_version)" ;;
    bop)      cached "maven.modrinth/biomes-o-plenty" "$(prop biomesoplenty_version)" ;;
    tb)       cached "maven.modrinth/terrablender"    "$(prop terrablender_version)" ;;
    glitch)   cached "maven.modrinth/glitchcore"      "$(prop glitchcore_version)" ;;
    # Big Lost City — required structure datapack mod for the Lost City era (#1599).
    blc)      cached "maven.modrinth/big-lost-city"   "$(prop biglostcity_version)" ;;
    # VanillaBackport + Platform — required; the Nether-exit sulfur caves.
    vb)       cached "maven.modrinth/vanillabackport" "$(prop vanillabackport_version)" ;;
    dd)       cached "maven.modrinth/deeperdarker" "$(prop deeperdarker_version)" ;;
    lm)       cached "maven.modrinth/luminous-monsters" "$(prop luminous_monsters_version)" ;;
    # Async Locator Refined — required; structure searches off the server thread.
    al)       cached "maven.modrinth/async-locator-refined" "$(prop asynclocator_version)" ;;
    # Creeper Overhaul + its libraries — required; biome creepers in carriages.
    co)       cached "maven.modrinth/creeper-overhaul" "$(prop creeperoverhaul_version)" ;;
    gl)       cached "maven.modrinth/geckolib"         "$(prop geckolib_version)" ;;
    rlib)     cached "maven.modrinth/resourceful-lib"  "$(prop resourcefullib_version)" ;;
    rcfg)     cached "maven.modrinth/resourceful-config" "$(prop resourcefulconfig_version)" ;;
    ppro)     cached "maven.modrinth/piglin-proliferation" "$(prop piglinproliferation_version)" ;;
    pf)       cached "maven.modrinth/platform"        "$(prop platform_version)" ;;
    # Sable: Ragdolls + its Patch — required; the body a player leaves where they died.
    rag)      cached "maven.modrinth/sable-ragdolls"     "$(prop sableragdolls_version)" ;;
    ragp)     cached "maven.modrinth/sableragdoll-patch" "$(prop sableragdollpatch_version)" ;;
    # Exposure + its Polaroid add-on — required; the cameras, film and photographs.
    exp)      cached "maven.modrinth/exposure"        "$(prop exposure_version)" ;;
    expp)     cached "maven.modrinth/exposure-polaroid" "$(prop exposurepolaroid_version)" ;;
    # Hybrid siblings — ALSO jarJar'd inside the DT jar. Present as top-level jars they model the
    # CurseForge-app install (nested copy must be skipped); absent they model Modrinth/manual.
    kt)       cached "bh679/keeptrim"                "$(prop keeptrim_version)" ;;
    db)       cached "bh679/dungeonbackup"           "$(prop dungeonbackup_version)" ;;
    sff)      cached "bh679/sable_fence_trapdoor_fix" "$(prop sablefencetrapdoorfix_version)" ;;
    # Stream Detect / DPI Bypass Detect — hybrid like kt/db/sff: ALSO jarJar'd inside the DT jar.
    # Present (Case A) they model the CurseForge-app install (nested copy skipped); absent they
    # model Modrinth/manual, loading from the nested copy.
    sd)       cached "bh679/streamdetect"            "$(prop streamdetect_version)" ;;
    dmv)      cached "bh679/dtmodverify"             "$(prop dtmodverify_version)" ;;
    jsc)      cached "bh679/mcjavasafetycheck"       "$(prop mcjavasafetycheck_version)" ;;
    dbd)      cached "bh679/dpibypassdetect"         "$(prop dpibypassdetect_version)" ;;
    # Pigman Villagers — hybrid like sd/dbd: jarJar'd inside the DT jar; present (Case A) models the
    # CurseForge-app install (nested copy skipped in favour of the top-level one).
    pv)       cached "bh679/pigmanvillagers"         "$(prop pigmanvillagers_version)" ;;
    # Lost City Terrain Fit — hybrid like pv: jarJar'd inside the DT jar; present (Case A) models the
    # CurseForge-app install (top-level copy wins), absent (Case G) the nested copy loads.
    lctf)     cached "bh679/lostcityterrainfit"      "$(prop lostcityterrainfit_version)" ;;
    # Edible Backpacks — hybrid like lctf: jarJar'd inside the DT jar; present (Case A) models the
    # CurseForge-app install (top-level copy wins), absent (Case G) the nested copy loads.
    eb)       cached "bh679/ediblebackpacks"         "$(prop ediblebackpacks_version)" ;;
    # Discord Presence — hybrid like eb: jarJar'd inside the DT jar; present (Case A) models the
    # CurseForge-app install (top-level copy wins), absent (Case G) the nested copy loads.
    dp)       cached "bh679/discordpresence"         "$(prop discordpresence_version)" ;;
    # Dungeon Totems — jarJar'd inside the DT jar and not yet listed anywhere. Present (Case A) it models
    # the future CurseForge-app install (top-level copy wins); every other case loads the nested copy.
    bt)       cached "bh679/dungeontotems"          "$(prop dungeontotems_version)" ;;
    # At the declared floor — the oldest build DT claims to support.
    pmob)     cached "bh679/playermob"               "$(prop playermob_min_version)" ;;
    # Above the floor: whatever the cascade has moved playermob_version to. When those two
    # values differ, this case is the live proof that cascade bumps don't break players.
    pmob-new) cached "bh679/playermob"               "$(prop playermob_version)" ;;
    pmob-old) echo "$HERE/playermob-old.jar" ;;
    te-old)   echo "$HERE/tradeeverything-old.jar" ;;
    # Modpack companions (on by default in both packs), at the modpack's pins.
    watut)    echo "$HERE/watut.jar" ;;
    coro)     echo "$HERE/coroutil.jar" ;;
    *) echo "unknown mod key: $1" >&2; return 1 ;;
  esac
}

if [ ! -f "$SERVER/$ARGS_FILE" ]; then
  echo "ERROR: no NeoForge $NEO_VERSION server at $SERVER — run the setup in README.md first." >&2
  exit 2
fi

CASE_NAME="$1"; shift
rm -rf "$SERVER/mods"; mkdir -p "$SERVER/mods"
echo "eula=true" > "$SERVER/eula.txt"

echo "=== CASE: $CASE_NAME ==="
for key in "$@"; do
  src="$(resolve "$key")"
  if [ -z "$src" ] || [ ! -f "$src" ]; then
    echo "  !! no jar for '$key' — build the mod first, or see README.md for the downloaded ones"
    exit 2
  fi
  cp "$src" "$SERVER/mods/"
  echo "  + $(basename "$src")"
done

CASE_TIMEOUT="${CASE_TIMEOUT:-300}"
EXPECT="${EXPECT:-}"
EXPECT_LOG="${EXPECT_LOG:-}"
case "$EXPECT" in
  ""|start|"refuse "?*) ;;
  *) echo "ERROR: EXPECT must be 'start' or 'refuse <modid> ...', got '$EXPECT'" >&2; exit 2 ;;
esac

mkdir -p "$HERE/logs"
LOG="$HERE/logs/$(echo "$CASE_NAME" | tr ' /' '__').log"

# On success the server would run forever, so feed it `stop`: the console handler consumes it
# once boot completes. On a mod-loading failure the JVM exits before ever reading stdin.
# macOS ships no coreutils `timeout`, hence the explicit watchdog. `--port 0` takes any free port, so
# another server on this machine can't fail the boot.
cd "$SERVER"
( echo "stop" ) | "$JAVA_HOME/bin/java" -Xmx2G @"$ARGS_FILE" --nogui --port 0 > "$LOG" 2>&1 &
JVM_PID=$!
( sleep "$CASE_TIMEOUT"; kill -9 "$JVM_PID" ) >/dev/null 2>&1 &
WATCHDOG=$!
wait "$JVM_PID"
JVM_STATUS=$?
kill "$WATCHDOG" 2>/dev/null
wait "$WATCHDOG" 2>/dev/null

# Logs carry ANSI colour codes, so grep with -a and match on the stable text.
if grep -qaE "Missing or unsupported mandatory dependencies|Mod Loading has failed|LoadingFailedException" "$LOG"; then
  OUTCOME=refuse
  echo "  RESULT: MOD LOADING FAILED (dependency error)"
  grep -aoE "Mod ID: '[^']+', Requested by: '[^']+', Expected range: '[^']+', Actual version: '[^']+'" "$LOG" \
    | sort -u | sed 's/^/    /'
elif grep -qaE 'Done \([0-9.]+s\)! For help' "$LOG"; then
  OUTCOME=start
  echo "  RESULT: SERVER STARTED CLEANLY"
  # Hybrid siblings (jarJar'd for Modrinth, separate Includes on CurseForge): when a top-level
  # copy is in mods/ NeoForge's JarSelector must drop the nested one. Surface which ids it did.
  grep -aoE "Attempted to select a dependency jar for JarJar which was passed in as source: [a-z_]+" "$LOG" \
    | sed -E 's/.*source: /    JarJar: nested copy skipped, mods\/ copy wins: /' | sort -u
elif [ "$JVM_STATUS" -eq 137 ]; then  # 128 + SIGKILL: the watchdog
  OUTCOME="timed out"
  echo "  RESULT: TIMED OUT after ${CASE_TIMEOUT}s — raise CASE_TIMEOUT if the machine is busy"
else
  OUTCOME=inconclusive
  echo "  RESULT: INCONCLUSIVE — inspect the log"
  tail -5 "$LOG" | cut -c1-160 | sed 's/^/    /'
fi
echo "  log: ${LOG#$REPO/}"

# --- Compare with the expected result ---------------------------------------------------------
if [ -z "$EXPECT" ] && [ -z "$EXPECT_LOG" ]; then
  echo
  exit 0
fi

PROBLEMS=0
problem() { echo "  !! $1"; PROBLEMS=$((PROBLEMS + 1)); }

# "<modid>=<version the loader saw>" for every mod the dependency error names.
refused_mods() {
  grep -aoE "Mod ID: '[^']+', Requested by: '[^']+', Expected range: '[^']+', Actual version: '[^']+'" "$LOG" \
    | sed -E "s/^Mod ID: '([^']+)'.*Actual version: '([^']+)'$/\1=\2/" | sort -u
}

# The same form, from EXPECT.
expected_mods() {
  local mod
  for mod in ${EXPECT#refuse }; do
    if [ "$mod" = "${mod%=*}" ]; then echo "$mod=[MISSING]"; else echo "$mod"; fi
  done | sort -u
}

case "$EXPECT" in
  start)
    [ "$OUTCOME" = start ] || problem "expected the server to start, got: $OUTCOME" ;;
  refuse*)
    if [ "$OUTCOME" != refuse ]; then
      problem "expected a dependency error, got: $OUTCOME"
    else
      wanted="$(expected_mods)"
      actual="$(refused_mods)"
      while IFS= read -r mod; do
        [ -z "$mod" ] || problem "expected in the error but not named: $mod"
      done < <(comm -23 <(echo "$wanted") <(echo "$actual"))
      while IFS= read -r mod; do
        [ -z "$mod" ] || problem "named in the error but not expected: $mod"
      done < <(comm -13 <(echo "$wanted") <(echo "$actual"))
    fi ;;
esac

while IFS= read -r check; do
  case "$check" in
    "") ;;
    !*) if grep -qaE -- "${check#!}" "$LOG"; then problem "log should not have: ${check#!}"; fi ;;
    *)  grep -qaE -- "$check" "$LOG" || problem "log should have: $check" ;;
  esac
done <<< "$EXPECT_LOG"

if [ "$PROBLEMS" -gt 0 ]; then
  echo "  CHECK: FAIL"
  echo
  exit 1
fi
echo "  CHECK: PASS"
echo
