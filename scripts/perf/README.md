# Server-tick A/B benchmarking

Measures DT's server tick cost (`avgTickMs`) across a toggle, on a **pinned-seed superflat world**
so the measurement isn't drowned in chunk-generation noise.

```bash
git worktree add ../dt-perf-armB --detach <your-branch>   # once
bash scripts/perf/run-ab.sh ../dt-perf-armB               # ~11 min
```

Arm A = feature OFF (baseline), arm B = ON. Results print at the end; raw logs land in
`scripts/perf/out/`.

## Perf-test mode

The environment half lives in the mod, not here — see
[`PerfTestMode`](../../src/main/java/games/brennan/dungeontrain/perf/PerfTestMode.java).

| | |
|---|---|
| **Superflat** | world preset `dungeontrain:dungeon_train_flat` — fixed layer stack, surface at y=77 so the train sits at its default y=78, no features/lakes/structures except DT's own track (absent before the runtime track filler was removed, so don't compare numbers across that change) |
| **Pinned seed** | `PerfTestMode.DEFAULT_SEED`. The world seed alone pins the **train** seed too — `DungeonTrainWorldData` derives `generationSeed` from it, so there is no second seed to set |
| **Quiet world** | `-PperfTest` applies `doDaylightCycle`, `doWeatherCycle`, `doMobSpawning`, `doFireTick` = false and `randomTickSpeed=0` on server start |

```bash
./gradlew runClient -PperfTest                 # flat, pinned-seed quick-world
./gradlew runClient -PperfTest -PperfSeed=123  # different pinned seed
./gradlew runServer -PperfTest                 # quiet rules; preset+seed from server.properties
```

**A flat world cannot measure DT's worldgen.** `minecraft:flat` bypasses DT's noise settings and
biome-source mixin, so band content (disintegration, the Nether transition) never generates. That
is exactly what makes it a clean baseline for train / AI / physics work — and exactly why you must
not benchmark worldgen changes on it.

## Gotchas

Every one of these produced a confident-looking but **invalid** result before it was understood.

1. **Run it from your own terminal.** The Claude Code harness reaps long-lived background process
   trees (exit 144), killing both servers mid-protocol and firing each arm's cleanup trap. `nohup`
   and `disown` do not help — the process group goes with it. Two runs died this way.
2. **One worktree per arm.** Two servers cannot share `run/`: they clobber each other's world,
   `server.properties` and logs, and contend on the Gradle project lock.
3. **A rider must be aboard.** `TrainCarriageAppender` early-returns when `players.isEmpty()`, so a
   *fully* headless test measures an empty world. This is a headless **server** plus an
   auto-joining client (`-PquickJoin`); the measurement is the server's own `[mspt]` line.
4. **Populate before measuring.** A fresh `/dtp` train is ~95 % PENDING — contents never spawned,
   because the spawn gate needs a player within 48 blocks. The despawn gate deliberately skips those,
   so without a populate walk it holds ~1 mob and no A/B can resolve anything. The walk must stay
   **shorter than the train** (~207 blocks) or the player exits the front, lands on terrain, and
   stops riding.
5. **Off-train offset matters.** 10 blocks sideways keeps the player beside the track with the train
   streaming past. At 30 the train stopped being sustained, drove away, and `[mspt]` — which only
   logs while a train exists — went nearly silent (8 samples instead of 60).
6. **Delete `run/logs/latest.log` before waiting for readiness.** The previous run's `Done (` line
   satisfies the wait instantly; every console command is then typed before the server exists, they
   all vanish, and the run looks like a mysteriously fast success.
7. **Never trust a single ordering.** Run the arms concurrently (what `run-ab.sh` does) or run both
   orderings. Sequentially, whichever arm ran *second* was ~5 ms slower regardless of which it was:
   one pair read **+29 %**, and swapping the order flipped it to **−20 %**. Concurrency removes that,
   at the cost of CPU contention between the two servers — so trust the *sign* of a large delta and
   treat the magnitude as soft.
8. **Honour the validity gates.** `analyze.py` fails an arm on too few samples (train left), or on
   player drift that contradicts the intended on/off-train state. An invalid arm means no result,
   not a smaller one.
9. **`entitiesHeld` is the load check.** If the ON arm barely held anything, a near-zero delta says
   nothing about the feature — only that the scenario never exercised it. The analyzer prints a
   warning below 5.

## `[mspt]` fields

One DEBUG line per level with a train, every 40 ticks, from `TrainTickEvents` (logger
`games.brennan.dungeontrain.jitter`). New fields are only ever **appended**, so a parser keyed by
name (`analyze.parse_mspt`) reads every vintage of player log. "Window" = the 40 ticks since the
previous line.

| field | meaning |
|---|---|
| `dim` | dimension |
| `avgTickMs` | server's mean tick time (vanilla's 100-tick average, all dimensions) |
| `carriages` / `near` / `trains` | resident carriages, carriages near a player, trains |
| `physMs` | mean native Rapier step per tick over the window (`PhysicsStepTimer`), **every dimension together**: Sable steps each level every tick, empty or not. The train level's own step is `physMs` minus `otherDimsPhysMs`, or `phys` on `[mspt.phases]` |
| `substeps` | Sable substeps this window ran with (`PhysicsSubstepTuner`). Up to v0.2470 it was the setting for the *next* window, so in older logs the window a switch landed in is mislabelled |
| `blockChanges` | carriage-block edits that hit the voxel collider in the window |
| `activeTracked` / `activeEntity` / `activeSettling` / `frozen` | why resident carriages are stepped, and how many are parked (`PhysicsFreezeController`, 0.1003.1+) |
| `maxBodyLag` / `reparks` / `reanchors` | parked-body lag (blocks), re-parks and re-anchors in the window |
| `colliderRebuilds` / `batchedBlockChanges` / `blockChangeMs` | whole-section collider uploads `ColliderBatch` made over carriage stamps, the per-block updates it skipped, and total wall time of Sable's per-block handling (ms) in the window (#1650) |
| `gcMs` / `gcN` | GC **pause** time (ms) and collections in the window — stop-the-world beans only (G1 Young/Old; ZGC/Shenandoah "Pauses"), not concurrent cycles. First line after start reads 0 |
| `heapUsedMb` / `heapMaxMb` | heap in use at the sample, and `-Xmx` |
| `chunkWaitMs` / `chunkWaits` | server-thread time blocked on synchronous chunk loads (`ServerChunkCache$MainThreadExecutor.managedBlock` entered with the chunk still pending; outermost wait only) and how many. The first line after server start also carries the spawn-area loads |
| `chunksLoaded` / `pendingChunkTasks` | loaded chunks in this level, and queued main-thread chunk tasks |
| `entities` / `onCarriages` | loaded entities in the level, and how many non-player entities are inside a resident carriage's world box (inflated 1 block, 2 above — the box the contents despawn sweep uses): carriage contents mobs plus anything standing on the train |
| `tickMaxMs` | longest single server tick in the last 40 (all dimensions) |
| `stepDeferred` | block changes a collision callback made inside Sable's native physics step (a carriage breaking glass, ice or leaves), deferred until the step returned (`ColliderBatch#callForced`). Before that deferral each one could freeze the server thread for good. Non-zero is normal — it says the path fired and was handled |
| `secluded` | carriages tracked only by players inside a dimensional carriage (in a portal room and on no train). The freeze counts them as untracked, so they park like any unwatched carriage; `activeTracked` no longer includes them. Toggle the rule with `/dungeontrain debug physicsfreeze rooms <on\|off>` |

| `tickMs` | mean server tick over **this window's 40 ticks** (all dimensions). Unlike `avgTickMs`, it covers the same ticks as every other field, so the phase fields can be summed against it |
| `entMs` / `beMs` | entity ticking and block-entity ticking in this level, mean ms per tick (`TickPhaseClock`) |
| `chunkMs` | this level's chunk-source tick: tickets, mob spawning, random ticks, unloading |
| `evMs` | every mod's `LevelTickEvent` Pre + Post handlers for this level, DT's included (`[stuck.timing]` splits DT's own) |
| `otherDimsMs` | every other level's tick, events included (NeoForge's per-level ring) |
| `restMs` | `tickMs` minus every phase and `otherDimsMs`. The phases partition the tick, so this is near 0; a large value means a timing probe did not apply (another mod displaced it) or the timers are off (`/dungeontrain debug ticktimers off`) |
| `physCpuMs` | CPU the server thread itself used inside all native steps, mean ms per tick. Sable's step hands its work to a rayon worker pool (one thread per logical core) and waits, so `physMs` far above this means the step was **waiting for CPU**, not doing more work. On Windows the thread CPU clock moves in 15.6 ms steps: read it over the window, never per step. 0 where the JVM cannot read it |
| `physSteps` / `physMaxMs` | native steps in the window, all dimensions (280 = overworld at 1 substep plus three other dimensions at 2), and the longest single one |
| `otherDimsPhysMs` | the part of `otherDimsMs` that is the other dimensions' Sable step. Their scenes are empty, so this is a gauge of how long a step waits: under 1 ms healthy, 2 ms or more means the machine is short of CPU |
| `procCores` / `sysLoad` / `cores` | CPU seconds the game used per second, the whole machine's load from 0 to 1, and logical cores (`CpuLoadSampler`). `sysLoad` near 1 with a low `procCores` = another program holds the cores; both high = the game's own threads do. -1 where the JVM cannot read them |

### `[mspt.phases]`

Written after the `[mspt]` line only for a slow window: `tickMs >= 40` or `tickMaxMs >= 100`.
Every value is mean ms per tick over the window, and together they add up to `tickMs`:

```
[mspt.phases] dim= tickMs= srvPre= srvOther= conn= players= save= evPre= world= pending= chunkTickets= chunkTick= chunkUnload= blockEvents= ent= entPlayers= entCarriage= entWorld= be= entityMgmt= evPost= phys= chunkWait= otherDims= rest= top=
```

| field | meaning |
|---|---|
| `srvPre` / `srvOther` | `ServerTickEvent.Pre` handlers and command functions; the gaps between levels and the tick's tail |
| `conn` / `players` / `save` | connection ticking (packet sends), the player list, the autosave when one lands in the window |
| `evPre` / `evPost` | `LevelTickEvent` handlers before and after the level tick |
| `world` | world border, weather, sleep, time, raids |
| `pending` | scheduled block and fluid ticks |
| `chunkTickets` / `chunkTick` / `chunkUnload` | ticket upkeep; mob spawning, random ticks, broadcasts and entity tracking (split by the `ct*` fields below); unloading |
| `ent` | entity ticking. `entPlayers` / `entCarriage` / `entWorld` break it down (players; non-players inside a resident carriage box, the `onCarriages` test; everything else) and are **not** added again |
| `be` / `blockEvents` / `entityMgmt` | block entities, block events, entity section management |
| `phys` / `chunkWait` | Sable's native step and synchronous chunk waits, taken **out of** whichever phase they ran inside (so `ent` never includes a chunk wait an entity caused) |
| `otherDims` / `rest` | as `otherDimsMs` / `restMs` |
| `top` | the three costliest entity types in the window, `type:ms` per tick, or `none` |
| `ctFilter` / `ctCount` | parts of `chunkTick`: listing loaded chunks; counting every entity against the mob caps |
| `ctSpawn` / `ctCustom` | natural spawning, spawn guards included; phantoms, patrols, cats and wandering traders |
| `ctBlocks` / `ctBroadcast` | random ticks, ice, snow and lightning; sending changed blocks |
| `ctTrack` | `ChunkMap.tick()`: who sees which entity, and their movement packets |
| `ctRest` | the rest of `chunkTick`: the shuffle, and asking per chunk whether a player is near |
| `spTries` / `spLookups` | natural spawning over the **whole window** (totals, not per tick): categories tried at a position; spawn lists looked up |
| `spTriesSealed` / `spLookupsSealed` | the share of those whose start is in the empty basement under the bedrock (`PortalTwinSpace`), where every natural spawn is refused. `SealedSpawnStarts` ends those tries at once, so `spLookupsSealed` reads 0 unless `/dungeontrain debug sealedspawns off` |
| `spTriesMonster` / `spLookupsMonster` | the share of those for monsters, the category `ambientMonsterCap` limits |
| `spVetoed` | spawn-list lookups a band emptied or trimmed before any mob was picked (`BandSpawnListGate`). In a band this should be high and `spBuilt` near `spAdded`; `/dungeontrain debug band-spawn-gate off` puts the refusals back at the late guards (`spRefBand`) to compare |
| `spBuilt` / `spAdded` / `spRefused` | mobs built; those that joined the level; those built and then refused by a guard |
| `spRefDensity` / `spRefTrain` / `spRefBasement` / `spRefPortal` / `spRefBand` | refusals by guard. Two guards can refuse one mob, so these can exceed `spRefused` |
| `spMonsters` / `spChunks` | non-persistent monsters counted against vanilla's cap on the last tick, and the chunks that size it (the cap is 70 x `spChunks` / 289) |
| `spNear` | most ambient monsters within 96 blocks of any one player (`AmbientDensity`), the number `ambientMonsterCap` limits; 0 when that cap is off |
| `dims` | every other dimension as `name:tickMs/physMs`, comma separated: its whole tick and the Sable step inside it (`analyze.parse_dims`). `none` with a single level |

The `ct*` parts add up to `chunkTick` and, like `entPlayers`, are **not** added to `tickMs` again.
`/dungeontrain debug ticktimers all` writes this line every window, slow or not, for measuring a
healthy ride (`slow` undoes it).

A GC pause is not a phase: it lands in whichever phase it interrupted, so check `gcMs` before
blaming a phase for one bad window. `analyze.parse_phases` reads the line.

## Stall or whole-process pause

Both stall watchdogs (`[DT-StallWatchdog]`, `[DT-ClientStallWatchdog]`, WARN in `latest.log`) print
`watchdogLateMs=` and `gcMs=` on their dump and "recovered" lines: how late the watchdog thread
itself woke during the stall, and GC pause time over it (`util/PauseEvidence`).

| reading | meaning |
|---|---|
| `watchdogLateMs` near 0 | only the watched thread stalled: a real stall, read the stack |
| `watchdogLateMs` near the stall length | every thread stopped: GC if `gcMs` is about as large, otherwise the OS (swap, suspend, lid) |
| `process paused ~N ms` | a wake 500 ms or more late, logged whether or not a stall was (20 an hour) |
| `stalled ~N ms, no stack dump (dump budget spent); it was in X` | a real stall after the 10-dumps-an-hour budget ran out (60 an hour) |
| `paused=true` | the server thread was stuck while the game was paused: real, but the player was in a menu or book |

**Logs from before #3386:** a stall's length can include a whole singleplayer pause. Look for `Saving and
pausing game...` just before the dump and `Resume after Nms pause` at the end before trusting it.

## Slow chunk starts: `[DT-ChunkPromotion]`

INFO in `latest.log`, at most 20 an hour. One line per server loop in which starting new chunks
(`LevelChunk.postProcessGeneration`) took 250 ms in total, or 100 ms for one chunk:

```
[DT-ChunkPromotion] chunks= nested= totalMs= fluidTicked= fluidSkipped= shapeUpdates= worstMs= worstChunk=x,z worstDim= worstFluidTicked= worstFluidSkipped= worstShapeUpdates= paused=
```

| field | meaning |
|---|---|
| `chunks` / `totalMs` | chunks started in that loop and their time together. `worstMs` near `totalMs` = one slow chunk; far below = many at once |
| `nested` | chunks started from inside another chunk's work (it waited on a chunk load); their time is inside the outer chunk's |
| `fluidTicked` / `fluidSkipped` | marked fluids ticked, and skipped as unable to move (`InertFluidSource`) |
| `shapeUpdates` | marked non-liquid blocks refitted to their neighbours (fences, walls, vines) |
| `worst*` | the same for the slowest chunk, with its chunk position and dimension |

`gcMs`, `chunkWait*` and `physMs` are process-wide counters drained by whichever `[mspt]` line
fires first; with trains in two dimensions they split between the lines. Reading a slow window:
on a build with `tickMs`, read the phase fields (and the `[mspt.phases]` line that follows a slow
window). On an older log `avgTickMs − physMs` is the unattributed part; compare it with `gcMs/40`,
`chunkWaitMs/40` and `entities`. A `tickMaxMs` far above `avgTickMs` means one spike, not steady load.

## Files

| | |
|---|---|
| `run-ab.sh` | both arms concurrently, rendezvous-synced so the windows share a wall clock |
| `run-arm.sh` | one arm end to end |
| `analyze.py` | `[mspt]` parsing (`parse_mspt`) and aggregation, controls, validity gates |
| `test_analyze.py` | parser tests over each vintage of the line (`python3 -m pytest scripts/perf/test_analyze.py`) |
| `stdin.gradle` | wires `runServer`'s stdin so the console can be driven from a pipe |

`run/world.old.*` snapshots accumulate (hundreds of MB); prune them yourself when they add up.
