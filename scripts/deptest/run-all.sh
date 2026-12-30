#!/usr/bin/env bash
# The dependency-contract suite. Run before a release that touches dependency declarations.
#
#   scripts/deptest/setup.sh      # once
#   ./gradlew build               # the jar under test
#   scripts/deptest/run-all.sh
#
# Each case carries its expected result (README.md says why); the summary at the end lists every
# case that did not match. Exit code: 0 = none failed, 1 = at least one did.
set -uo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"
REPO="$(cd "$HERE/../.." && pwd)"

prop() { grep "^$1=" "$REPO/gradle.properties" | head -1 | cut -d= -f2-; }

PASSED=0
SKIPPED=()
FAILED=()
LOG_CHECKS=""

# log_checks <regex> ... — what the next case's log must have (`!` in front: must not have).
log_checks() { LOG_CHECKS="$(printf '%s\n' "$@")"; }

# run <name> <expected result, see run-case.sh> <mod-key> ...
run() {
  local name="$1" expect="$2"; shift 2
  if EXPECT="$expect" EXPECT_LOG="$LOG_CHECKS" "$HERE/run-case.sh" "$name" "$@"; then
    PASSED=$((PASSED + 1))
  else
    FAILED+=("$name")
  fi
  LOG_CHECKS=""
}

# skip <name> <reason>
skip() {
  echo "=== CASE: $1 ==="
  echo "  SKIPPED: $2"
  echo
  SKIPPED+=("$1")
  LOG_CHECKS=""
}

# Prints the totals and ends the script.
summary() {
  echo "=== SUMMARY: $PASSED passed, ${#SKIPPED[@]} skipped, ${#FAILED[@]} failed ==="
  local name
  # The ${x[@]+...} form is for macOS's bash 3.2, where `set -u` rejects an empty array.
  for name in ${SKIPPED[@]+"${SKIPPED[@]}"}; do echo "  skipped: $name"; done
  for name in ${FAILED[@]+"${FAILED[@]}"}; do echo "  FAILED:  $name"; done
  [ "${#FAILED[@]}" -eq 0 ]
  exit
}

# Log lines the README promises.
PATHS_OFF='\[SableMobPaths\] off'
PATHS_ACTIVE='\[SableMobPaths\] active'
MOUNT_FIX='\[SableMountFix\] active'
SAFETY_CHECK='\[MC Java Safety Check\] CVE-2026-114938'
# Loaded mods are listed as `Stream Detect 0.1.1 (streamdetect)`.
NO_DETECTORS='![0-9] \((streamdetect|dpibypassdetect)\)'
# Every jarJar'd mod Case A also has in mods/: its nested copy must step aside.
NESTED_SKIPPED=()
for id in keeptrim dungeonbackup sable_fence_trapdoor_fix streamdetect dtmodverify mcjavasafetycheck \
          dpibypassdetect pigmanvillagers lostcityterrainfit ediblebackpacks discordpresence dungeontotems; do
  NESTED_SKIPPED+=("passed in as source: $id\\.")
done

# Positive control first: if A fails, every later "failed" result is meaningless.
log_checks "$PATHS_OFF" "$MOUNT_FIX" "$SAFETY_CHECK" "${NESTED_SKIPPED[@]}"
run "A - full set (positive control)" "start" \
  dt sable perks ain ais pmob ecp te kt db sff fp moon bn bclib wover wunder be wwoo cristel bop tb glitch sd dmv jsc dbd pv lctf eb dp sp bt blc vb pf dd ppro exp expp vista lm co gl rlib rcfg rag ragp al
if [ "${#FAILED[@]}" -gt 0 ]; then
  echo "Case A is the positive control: until it passes, no other result means anything. Stopping."
  summary
fi
run "B - missing AIN only" "refuse adventureitemnames" \
  dt sable perks ais pmob ecp te kt db sff fp moon bn bclib wover wunder be wwoo cristel bop tb glitch blc vb pf dd ppro exp expp vista lm co gl rlib rcfg rag ragp al
run "C - missing all six siblings (upgrade path)" "refuse adventureitemnames adventureitemstats enderchestpersistence playermob tradeeverything dungeonperks" \
  dt sable fp moon bn bclib wover wunder be wwoo cristel bop tb glitch blc vb pf dd ppro exp expp vista lm co gl rlib rcfg rag ragp al
log_checks "$PATHS_OFF"
if [ "$(prop playermob_version)" = "$(prop playermob_min_version)" ]; then
  skip "D - PlayerMob above floor (cascade tolerance)" "playermob_version is the minimum itself ($(prop playermob_min_version)), so there is no newer build to try"
else
  run "D - PlayerMob above floor (cascade tolerance)" "start" \
    dt sable perks ain ais pmob-new ecp te kt db sff fp moon bn bclib wover wunder be wwoo cristel bop tb glitch sp blc vb pf dd ppro exp expp vista lm co gl rlib rcfg rag ragp al
fi
run "E - PlayerMob below floor" "refuse playermob=0.50.0" \
  dt sable perks ain ais pmob-old ecp te kt db sff fp moon bn bclib wover wunder be wwoo cristel bop tb glitch blc vb pf dd ppro exp expp vista lm co gl rlib rcfg rag ragp al
run "F - missing Sable (exact-pin control)" "refuse sable" \
  dt perks ain ais pmob ecp te kt db sff fp moon bn bclib wover wunder be wwoo cristel bop tb glitch blc vb pf dd ppro exp expp vista lm co gl rlib rcfg rag ragp al
# Hybrid siblings (Keep Trim, Dungeon Backup, Sable Fence & Trapdoor Fix) are jarJar'd AND CurseForge
# Includes. A above = CurseForge-app layout (top-level copies present, nested ones skipped);
# G = Modrinth / manual layout (nested copies only).
log_checks "$PATHS_OFF" "$MOUNT_FIX"
run "G - hybrid siblings nested only (Modrinth path)" "start" \
  dt sable perks ain ais pmob ecp te fp moon bn bclib wover wunder be wwoo cristel bop tb glitch sp blc vb pf dd ppro exp expp vista lm co gl rlib rcfg rag ragp al
run "H - missing Fast Paintings + Moonlight" "refuse fastpaintings moonlight" \
  dt sable perks ain ais pmob ecp te kt db sff bn bclib wover wunder be wwoo cristel bop tb glitch blc vb pf dd ppro exp expp vista lm co gl rlib rcfg rag ragp al
run "I - missing BetterNether (libraries present)" "refuse betternether" \
  dt sable perks ain ais pmob ecp te kt db sff fp moon bclib wover wunder be wwoo cristel bop tb glitch blc vb pf dd ppro exp expp vista lm co gl rlib rcfg rag ragp al
run "J - missing BetterEnd (libraries present)" "refuse betterend" \
  dt sable perks ain ais pmob ecp te kt db sff fp moon bn bclib wover wunder wwoo cristel bop tb glitch blc vb pf dd ppro exp expp vista lm co gl rlib rcfg rag ragp al
run "K - missing WWOO + Biomes O' Plenty (libraries present)" "refuse biomesoplenty wwoo" \
  dt sable perks ain ais pmob ecp te kt db sff fp moon bn bclib wover wunder be cristel tb glitch blc vb pf dd ppro exp expp vista lm co gl rlib rcfg rag ragp al
# Sable Pathfinder is Modrinth-only: required there, `optional` in mods.toml so the CurseForge
# layout (no Sable Pathfinder) must still boot. A/D/G carry it, so its mixins apply on a real server.
log_checks "$PATHS_ACTIVE"
run "L - no Sable Pathfinder (CurseForge path)" "start" \
  dt sable perks ain ais pmob ecp te kt db sff fp moon bn bclib wover wunder be wwoo cristel bop tb glitch blc vb pf dd ppro exp expp vista lm co gl rlib rcfg rag ragp al
# VanillaBackport (+ Platform) is required on both sides for the Nether-exit sulfur caves.
run "M - missing VanillaBackport (Platform present)" "refuse vanillabackport" \
  dt sable perks ain ais pmob ecp te kt db sff fp moon bn bclib wover wunder be wwoo cristel bop tb glitch blc pf dd ppro exp expp vista lm co gl rlib rcfg rag ragp al
# Big Lost City is required with a `[x,)` floor; N is the only case without `blc`.
run "N - missing Big Lost City" "refuse big_lost_city" \
  dt sable perks ain ais pmob ecp te kt db sff fp moon bn bclib wover wunder be wwoo cristel bop tb glitch vb pf dd ppro exp expp vista lm co gl rlib rcfg rag ragp al
# What Are They Up To + CoroUtil are modpack companions (on by default), needed on client AND
# server. O = a server that runs the pack's set; P = WATUT without its library.
log_checks "$SAFETY_CHECK"
run "O - modpack companions WATUT + CoroUtil" "start" \
  dt sable perks ain ais pmob ecp te kt db sff fp moon bn bclib wover wunder be wwoo cristel bop tb glitch sd dmv jsc dbd pv lctf sp blc vb pf dd ppro exp expp vista watut coro lm co gl rlib rcfg rag ragp al
run "P - WATUT without CoroUtil" "refuse coroutil" \
  dt sable perks ain ais pmob ecp te kt db sff fp moon bn bclib wover wunder be wwoo cristel bop tb glitch blc vb pf dd ppro exp expp vista watut lm co gl rlib rcfg rag ragp al
# Exposure and its Polaroid add-on are required with `[x,)` floors; Q is the only case without them.
run "Q - missing Exposure + Polaroid" "refuse exposure exposure_polaroid" \
  dt sable perks ain ais pmob ecp te kt db sff fp moon bn bclib wover wunder be wwoo cristel bop tb glitch blc vb pf dd ppro vista lm co gl rlib rcfg rag ragp al
# TerraBlender has a `[x,)` floor of DT's own (DT compiles against it and mixes into it); R is the only case without it.
run "R - missing TerraBlender" "refuse terrablender" \
  dt sable perks ain ais pmob ecp te kt db sff fp moon bn bclib wover wunder be wwoo cristel bop glitch blc vb pf dd ppro exp expp vista lm co gl rlib rcfg rag ragp al
# The CurseForge-only jar leaves Stream Detect + DPI Bypass Detect out of jarJar (both stay `optional`).
# S = the CurseForge-app layout (L's set, top-level sd/dbd); T = a manual CurseForge download without them.
log_checks "$SAFETY_CHECK"
run "S - CurseForge jar, CurseForge-app layout" "start" \
  dtcf sable perks ain ais pmob ecp te kt db sff fp moon bn bclib wover wunder be wwoo cristel bop tb glitch sd dmv jsc dbd pv lctf eb dp blc vb pf dd ppro exp expp vista lm co gl rlib rcfg rag ragp al
log_checks "$NO_DETECTORS"
run "T - CurseForge jar without Stream/DPI Detect" "start" \
  dtcf sable perks ain ais pmob ecp te kt db sff fp moon bn bclib wover wunder be wwoo cristel bop tb glitch dmv jsc pv lctf eb dp blc vb pf dd ppro exp expp vista lm co gl rlib rcfg rag ragp al
# Deeper Darker is required with a `[x,)` floor (the Deeper Dark pass copies its Otherside); U is the only case without it.
run "U - missing Deeper Darker" "refuse deeperdarker" \
  dt sable perks ain ais pmob ecp te kt db sff fp moon bn bclib wover wunder be wwoo cristel bop tb glitch blc vb pf ppro exp expp vista lm co gl rlib rcfg rag ragp al
# Luminous Monsters is required with a `[x,)` floor (its mobs are natural spawns); V is the only case without it.
run "V - missing Luminous Monsters" "refuse luminous_monsters" \
  dt sable perks ain ais pmob ecp te kt db sff fp moon bn bclib wover wunder be wwoo cristel bop tb glitch sd dmv jsc dbd pv lctf eb dp sp blc vb pf dd ppro exp expp vista co gl rlib rcfg rag ragp al
# Creeper Overhaul is required with a `[x,)` floor (its creepers stand in carriages); W is the only case without it
# (its three libraries stay, so the failure names `creeperoverhaul` alone).
run "W - missing Creeper Overhaul" "refuse creeperoverhaul" \
  dt sable perks ain ais pmob ecp te kt db sff fp moon bn bclib wover wunder be wwoo cristel bop tb glitch sd dmv jsc dbd pv lctf eb dp sp blc vb pf dd ppro exp expp vista lm gl rlib rcfg rag ragp al
# Sable: Ragdolls is required with a `[x,)` floor (the body a player leaves where they died); its Patch
# needs it, so both go. X is the only case without them.
run "X - missing Sable: Ragdolls" "refuse sable_player_ragdoll" \
  dt sable perks ain ais pmob ecp te kt db sff fp moon bn bclib wover wunder be wwoo cristel bop tb glitch sd dmv jsc dbd pv lctf eb dp sp blc vb pf dd ppro exp expp vista lm co gl rlib rcfg al
# Async Locator Refined is required with a `[x,)` floor (structure searches off the server thread); Y is the only
# case without it.
run "Y - missing Async Locator Refined" "refuse asynclocator" \
  dt sable perks ain ais pmob ecp te kt db sff fp moon bn bclib wover wunder be wwoo cristel bop tb glitch sd dmv jsc dbd pv lctf eb dp sp bt blc vb pf dd ppro exp expp vista lm co gl rlib rcfg rag ragp
# Trade Everything's floor was raised to 0.19.0; Z proves the build before it is refused.
run "Z - Trade Everything below floor" "refuse tradeeverything=0.18.0" \
  dt sable perks ain ais pmob ecp te-old kt db sff fp moon bn bclib wover wunder be wwoo cristel bop tb glitch sd dmv jsc dbd pv lctf eb dp sp bt blc vb pf dd ppro exp expp vista lm co gl rlib rcfg rag ragp al
# Dungeon Perks is a required download, no longer jarJar'd; AA is the only case (with C) without it.
run "AA - missing Dungeon Perks" "refuse dungeonperks" \
  dt sable ain ais pmob ecp te kt db sff fp moon bn bclib wover wunder be wwoo cristel bop tb glitch sd dmv jsc dbd pv lctf eb dp sp bt blc vb pf dd ppro exp expp vista lm co gl rlib rcfg rag ragp al

summary
