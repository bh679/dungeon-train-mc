#!/usr/bin/env python3
"""Unit tests for analyze.py's [mspt] parser.

The line has grown fields four times (physMs in 2026-09, the freeze attribution in 0.1003.1, the
collider batching in 0.1018, the GC/chunk/entity counters after it), and player logs of every
vintage are still being read. The parser keys by name so each vintage parses; these fixtures pin that.

Run: python3 -m pytest scripts/perf/test_analyze.py
"""
import analyze

PREFIX = "[29Sep2026 10:00:00.000] [Server thread/DEBUG] [games.brennan.dungeontrain.jitter/]: "

OLD = PREFIX + ("[mspt] dim=minecraft:overworld avgTickMs=31.40 carriages=12 near=4 trains=1 "
                "physMs=18.20 substeps=2 blockChanges=0")
FREEZE = OLD + (" activeTracked=4 activeEntity=0 activeSettling=0 frozen=8 maxBodyLag=3.5 "
                "reparks=1 reanchors=0")
BATCH = FREEZE + " colliderRebuilds=2 batchedBlockChanges=310 blockChangeMs=4.20"
CURRENT = BATCH + (" gcMs=42 gcN=3 heapUsedMb=2811 heapMaxMb=4096 chunkWaitMs=12.75 chunkWaits=5 "
                    "chunksLoaded=1893 pendingChunkTasks=7 entities=412 onCarriages=96 tickMaxMs=88.10")
PHASED = CURRENT + (" stepDeferred=0 secluded=0 tickMs=66.6 entMs=31.2 beMs=2.1 chunkMs=6.4 evMs=5.8 "
                    "otherDimsMs=0.9 restMs=0.1")
PHASES = PREFIX + ("[mspt.phases] dim=minecraft:overworld tickMs=66.6 srvPre=0.1 srvOther=0.2 conn=1.0 "
                   "players=0.1 save=0.0 evPre=0.3 world=0.1 pending=0.8 chunkTickets=0.2 chunkTick=5.9 "
                   "chunkUnload=0.3 blockEvents=0.0 ent=31.2 entPlayers=0.6 entCarriage=24.5 entWorld=6.1 "
                   "be=2.1 entityMgmt=0.2 evPost=5.5 phys=16.4 chunkWait=1.2 otherDims=0.9 rest=0.1 "
                   "top=zombie:9.1,skeleton:4.0,item:1.2")

CHUNK_PARTS = PHASES + (" ctFilter=0.2 ctCount=0.6 ctSpawn=2.1 ctBlocks=0.9 ctCustom=0.0 ctBroadcast=0.3 "
                        "ctTrack=1.5 ctRest=0.3 spTries=9120 spLookups=2210 spBuilt=64 spAdded=3 spRefused=61 "
                        "spRefDensity=58 spRefTrain=4 spRefBasement=0 spRefPortal=0 spRefBand=0")


def test_non_mspt_lines_are_ignored():
    assert analyze.parse_mspt(PREFIX + "[despawn] swept pIdx=3 entities=4") is None
    assert analyze.parse_mspt("") is None


def test_oldest_line_parses_without_new_fields():
    m = analyze.parse_mspt(OLD)
    assert m["dim"] == "minecraft:overworld"
    assert m["avgTickMs"] == 31.40
    assert m["carriages"] == 12 and m["near"] == 4
    assert "gcMs" not in m and "frozen" not in m


def test_freeze_fields_line():
    m = analyze.parse_mspt(FREEZE)
    assert m["frozen"] == 8
    assert m["maxBodyLag"] == 3.5
    assert "tickMaxMs" not in m


def test_current_line_carries_every_load_field():
    m = analyze.parse_mspt(CURRENT)
    for k in analyze.LOAD_FIELDS:
        assert k in m, k
    assert m["gcMs"] == 42 and m["gcN"] == 3
    assert m["heapMaxMb"] == 4096
    assert m["chunkWaitMs"] == 12.75 and m["chunkWaits"] == 5
    assert m["pendingChunkTasks"] == 7
    assert m["entities"] == 412 and m["onCarriages"] == 96
    assert m["tickMaxMs"] == 88.10
    # Earlier fields keep their values — the new ones are appended, not interleaved.
    assert m["avgTickMs"] == 31.40 and m["reanchors"] == 0
    assert m["batchedBlockChanges"] == 310 and m["blockChangeMs"] == 4.20


def test_prefix_text_is_not_mistaken_for_fields():
    m = analyze.parse_mspt("thread=Server foo=1 " + CURRENT)
    assert "thread" not in m and "foo" not in m


def test_phase_fields_are_appended():
    m = analyze.parse_mspt(PHASED)
    for k in analyze.PHASE_FIELDS:
        assert k in m, k
    assert m["tickMs"] == 66.6 and m["entMs"] == 31.2 and m["restMs"] == 0.1
    # A line from before the phase clock simply lacks them.
    assert "tickMs" not in analyze.parse_mspt(CURRENT)
    assert m["tickMaxMs"] == 88.10 and m["avgTickMs"] == 31.40


def test_phases_line():
    assert analyze.parse_phases(PHASED) is None
    assert analyze.parse_mspt(PHASES) is None
    p = analyze.parse_phases(PHASES)
    assert p["dim"] == "minecraft:overworld"
    assert p["ent"] == 31.2 and p["entCarriage"] == 24.5 and p["phys"] == 16.4
    assert p["top"] == "zombie:9.1,skeleton:4.0,item:1.2"
    parts = ("srvPre", "srvOther", "conn", "players", "save", "evPre", "world", "pending",
             "chunkTickets", "chunkTick", "chunkUnload", "blockEvents", "ent", "be", "entityMgmt",
             "evPost", "phys", "chunkWait", "otherDims", "rest")
    assert abs(sum(p[k] for k in parts) - p["tickMs"]) < 0.11


def test_chunk_parts_add_up_to_chunk_tick():
    old, p = analyze.parse_phases(PHASES), analyze.parse_phases(CHUNK_PARTS)
    assert {k: p[k] for k in old} == old, "the older fields read the same"
    assert abs(sum(p[k] for k in analyze.CHUNK_PART_FIELDS) - p["chunkTick"]) < 0.11
    assert p["spBuilt"] == p["spAdded"] + p["spRefused"]


CPU = PHASED + (" physCpuMs=1.04 physSteps=280 physMaxMs=168.6 otherDimsPhysMs=0.8 procCores=1.29 "
                "sysLoad=1.00 cores=12")
DIMS = CHUNK_PARTS + (" spMonsters=12 spChunks=289 spNear=3 "
                      "dims=deeperdarker:otherside:12.4/10.8,minecraft:the_end:7.7/6.0,minecraft:the_nether:9.6/8.4")


def test_cpu_fields_append_to_mspt():
    old, m = analyze.parse_mspt(PHASED), analyze.parse_mspt(CPU)
    assert {k: m[k] for k in old} == old, "the older fields read the same"
    assert m["physCpuMs"] == 1.04 and m["physSteps"] == 280 and m["cores"] == 12
    assert m["otherDimsPhysMs"] <= m["otherDimsMs"]


def test_dims_split():
    assert analyze.parse_dims(analyze.parse_phases(CHUNK_PARTS).get("dims")) == {}
    assert analyze.parse_dims("none") == {}
    d = analyze.parse_dims(analyze.parse_phases(DIMS)["dims"])
    assert d["minecraft:the_nether"] == (9.6, 8.4)
    assert d["deeperdarker:otherside"] == (12.4, 10.8)
    assert len(d) == 3
    assert analyze.parse_dims("broken,minecraft:the_end:x/1") == {}
