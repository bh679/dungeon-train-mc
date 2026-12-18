#!/usr/bin/env bash
# The dependency-contract suite. Run before a release that touches dependency declarations.
#
#   scripts/deptest/setup.sh      # once
#   ./gradlew build               # the jar under test
#   scripts/deptest/run-all.sh
#
# Expected results are tabulated in README.md — a deviation is a regression, not a puzzle.
set -uo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"

# Positive control first: if A fails, every later "failed" result is meaningless.
"$HERE/run-case.sh" "A - full set (positive control)"                  dt sable ain ais pmob ecp te kt db sff fp moon bn bclib wover wunder be wwoo cristel bop tb glitch sd dmv jsc dbd pv lctf eb dp bt smp blc vb pf dd ppro exp expp vista lm co gl rlib rcfg rag ragp al
"$HERE/run-case.sh" "B - missing AIN only"                             dt sable ais pmob ecp te kt db sff fp moon bn bclib wover wunder be wwoo cristel bop tb glitch blc vb pf dd ppro exp expp vista lm co gl rlib rcfg rag ragp al
"$HERE/run-case.sh" "C - missing all five siblings (upgrade path)"      dt sable fp moon bn bclib wover wunder be wwoo cristel bop tb glitch blc vb pf dd ppro exp expp vista lm co gl rlib rcfg rag ragp al
"$HERE/run-case.sh" "D - PlayerMob above floor (cascade tolerance)"    dt sable ain ais pmob-new ecp te kt db sff fp moon bn bclib wover wunder be wwoo cristel bop tb glitch blc vb pf dd ppro exp expp vista lm co gl rlib rcfg rag ragp al
"$HERE/run-case.sh" "E - PlayerMob below floor"                        dt sable ain ais pmob-old ecp te kt db sff fp moon bn bclib wover wunder be wwoo cristel bop tb glitch blc vb pf dd ppro exp expp vista lm co gl rlib rcfg rag ragp al
"$HERE/run-case.sh" "F - missing Sable (exact-pin control)"            dt ain ais pmob ecp te kt db sff fp moon bn bclib wover wunder be wwoo cristel bop tb glitch blc vb pf dd ppro exp expp vista lm co gl rlib rcfg rag ragp al
# Hybrid siblings (Keep Trim, Dungeon Backup, Sable Fence & Trapdoor Fix) are jarJar'd AND CurseForge
# Includes. A above = CurseForge-app layout (top-level copies present, nested ones skipped);
# G = Modrinth / manual layout (nested copies only).
"$HERE/run-case.sh" "G - hybrid siblings nested only (Modrinth path)"  dt sable ain ais pmob ecp te fp moon bn bclib wover wunder be wwoo cristel bop tb glitch blc vb pf dd ppro exp expp vista lm co gl rlib rcfg rag ragp al
"$HERE/run-case.sh" "H - missing Fast Paintings + Moonlight"           dt sable ain ais pmob ecp te kt db sff bn bclib wover wunder be wwoo cristel bop tb glitch blc vb pf dd ppro exp expp vista lm co gl rlib rcfg rag ragp al
"$HERE/run-case.sh" "I - missing BetterNether (libraries present)"      dt sable ain ais pmob ecp te kt db sff fp moon bclib wover wunder be wwoo cristel bop tb glitch blc vb pf dd ppro exp expp vista lm co gl rlib rcfg rag ragp al
"$HERE/run-case.sh" "J - missing BetterEnd (libraries present)"        dt sable ain ais pmob ecp te kt db sff fp moon bn bclib wover wunder wwoo cristel bop tb glitch blc vb pf dd ppro exp expp vista lm co gl rlib rcfg rag ragp al
"$HERE/run-case.sh" "K - missing WWOO + Biomes O' Plenty (libraries present)" dt sable ain ais pmob ecp te kt db sff fp moon bn bclib wover wunder be cristel tb glitch blc vb pf dd ppro exp expp vista lm co gl rlib rcfg rag ragp al
# Sable Pathfinder is no longer required anywhere (Sable Mob Paths does the job), but older Modrinth
# installs still have it: `optional` in mods.toml, so L must boot with it and Sable Mob Paths must yield.
"$HERE/run-case.sh" "L - Sable Pathfinder still installed (old Modrinth install)" dt sable ain ais pmob ecp te kt db sff fp moon bn bclib wover wunder be wwoo cristel bop tb glitch sp blc vb pf dd ppro exp expp vista lm co gl rlib rcfg rag ragp al
# VanillaBackport (+ Platform) is required on both sides for the Nether-exit sulfur caves.
"$HERE/run-case.sh" "M - missing VanillaBackport (Platform present)"   dt sable ain ais pmob ecp te kt db sff fp moon bn bclib wover wunder be wwoo cristel bop tb glitch blc pf dd ppro exp expp vista lm co gl rlib rcfg rag ragp al
# Big Lost City is required with a `[x,)` floor; N is the only case without `blc`.
"$HERE/run-case.sh" "N - missing Big Lost City"                        dt sable ain ais pmob ecp te kt db sff fp moon bn bclib wover wunder be wwoo cristel bop tb glitch vb pf dd ppro exp expp vista lm co gl rlib rcfg rag ragp al
# What Are They Up To + CoroUtil are modpack companions (on by default), needed on client AND
# server. O = a server that runs the pack's set; P = WATUT without its library.
"$HERE/run-case.sh" "O - modpack companions WATUT + CoroUtil"          dt sable ain ais pmob ecp te kt db sff fp moon bn bclib wover wunder be wwoo cristel bop tb glitch sd dmv jsc dbd pv lctf smp blc vb pf dd ppro exp expp vista watut coro lm co gl rlib rcfg rag ragp al
"$HERE/run-case.sh" "P - WATUT without CoroUtil"                       dt sable ain ais pmob ecp te kt db sff fp moon bn bclib wover wunder be wwoo cristel bop tb glitch blc vb pf dd ppro exp expp vista watut lm co gl rlib rcfg rag ragp al
# Exposure and its Polaroid add-on are required with `[x,)` floors; Q is the only case without them.
"$HERE/run-case.sh" "Q - missing Exposure + Polaroid"                  dt sable ain ais pmob ecp te kt db sff fp moon bn bclib wover wunder be wwoo cristel bop tb glitch blc vb pf dd ppro vista lm co gl rlib rcfg rag ragp al
# TerraBlender has a `[x,)` floor of DT's own (DT compiles against it and mixes into it); R is the only case without it.
"$HERE/run-case.sh" "R - missing TerraBlender"                         dt sable ain ais pmob ecp te kt db sff fp moon bn bclib wover wunder be wwoo cristel bop glitch blc vb pf dd ppro exp expp vista lm co gl rlib rcfg rag ragp al
# The CurseForge-only jar leaves Stream Detect + DPI Bypass Detect out of jarJar (both stay `optional`).
# S = the CurseForge-app layout (L's set, top-level sd/dbd); T = a manual CurseForge download without them.
"$HERE/run-case.sh" "S - CurseForge jar, CurseForge-app layout"        dtcf sable ain ais pmob ecp te kt db sff fp moon bn bclib wover wunder be wwoo cristel bop tb glitch sd dmv jsc dbd pv lctf eb dp smp blc vb pf dd ppro exp expp vista lm co gl rlib rcfg rag ragp al
"$HERE/run-case.sh" "T - CurseForge jar without Stream/DPI Detect"     dtcf sable ain ais pmob ecp te kt db sff fp moon bn bclib wover wunder be wwoo cristel bop tb glitch dmv jsc pv lctf eb dp smp blc vb pf dd ppro exp expp vista lm co gl rlib rcfg rag ragp al
# Deeper Darker is required with a `[x,)` floor (the Deeper Dark pass copies its Otherside); U is the only case without it.
"$HERE/run-case.sh" "U - missing Deeper Darker"                        dt sable ain ais pmob ecp te kt db sff fp moon bn bclib wover wunder be wwoo cristel bop tb glitch blc vb pf exp expp vista lm co gl rlib rcfg rag ragp al
# Luminous Monsters is required with a `[x,)` floor (its mobs are natural spawns); V is the only case without it.
"$HERE/run-case.sh" "V - missing Luminous Monsters"                    dt sable ain ais pmob ecp te kt db sff fp moon bn bclib wover wunder be wwoo cristel bop tb glitch sd dmv jsc dbd pv lctf eb dp blc vb pf dd ppro exp expp vista co gl rlib rcfg rag ragp al
# Creeper Overhaul is required with a `[x,)` floor (its creepers stand in carriages); W is the only case without it
# (its three libraries stay, so the failure names `creeperoverhaul` alone).
"$HERE/run-case.sh" "W - missing Creeper Overhaul"                      dt sable ain ais pmob ecp te kt db sff fp moon bn bclib wover wunder be wwoo cristel bop tb glitch sd dmv jsc dbd pv lctf eb dp blc vb pf dd ppro exp expp vista lm gl rlib rcfg rag ragp al
# Sable: Ragdolls is required with a `[x,)` floor (the body a player leaves where they died); its Patch
# needs it, so both go. X is the only case without them.
"$HERE/run-case.sh" "X - missing Sable: Ragdolls"                        dt sable ain ais pmob ecp te kt db sff fp moon bn bclib wover wunder be wwoo cristel bop tb glitch sd dmv jsc dbd pv lctf eb dp blc vb pf dd ppro exp expp vista lm co gl rlib rcfg al
# Async Locator Refined is required with a `[x,)` floor (structure searches off the server thread); Y is the only
# case without it.
"$HERE/run-case.sh" "Y - missing Async Locator Refined"                  dt sable ain ais pmob ecp te kt db sff fp moon bn bclib wover wunder be wwoo cristel bop tb glitch sd dmv jsc dbd pv lctf eb dp bt blc vb pf dd ppro exp expp vista lm co gl rlib rcfg rag ragp
