# Handover: gravity roll in the upside-down band

Branch `dev/upside-down-gravity-roll`, written 2026-12-24 at code commit `a5cc8f666f`. No PR yet.

## Where it stands

- Gate 1 (plan) was approved. **Gate 2 (test) is not approved yet**: Brennan has been testing and sending fixes.
- The last thing he asked for was crouching: it must stop you at block edges and stop you changing surface.
  `a5cc8f666f` fixes that on the train. He has not given feedback on it.
- His first Gate 2 report was sent back before most of this work, and the plan file's copy describes that first
  version. Write a new report from the current behaviour.
- 247 commits behind `main` on 2026-12-24. See "Merging main" below.

## What he asked for

- From lap 2, gravity turns slowly round the track (X axis) through the upside-down band: down, left (−Z), up,
  right (+Z), down. It starts where the world flips and ends on a whole turn midway through the Reassembly.
- Lap 1 unchanged. Lap 2 turns once, lap 3 four times, lap 4 sixteen times.
- Players only, camera included, at full strength everywhere, carriages too.
- No wind for the whole span.
- Jumping goes against gravity.
- Any surface within 70° of "up" can be walked on, up to two at once. In a corner you stand on both.
- Looking, walking and camera all turn, and you walk the way you face, including up a 45° wall.
- The train carries you whether you stand in it, stand on it or jump on it.
- The player model and hitbox turn, so feet point toward gravity.
- Gravity is normal inside a dimensional room. The portal hallway and its copy keep rolling with the train.
- No launches when jumping off a wall, and walls can be stood on.
- Crouching works on any surface: you crouch, can't walk off block edges, and can't change surface.

## How it works

| Part | File |
|---|---|
| Angle and turns for a world X, wind cut | `worldgen/GravityRoll`, `worldgen/WorldGenCycle#upsideDownRollFraction` |
| Pure frame maths: look, walking, standing | `worldgen/GravityFrame` |
| Hitbox, eyes, who is affected | `worldgen/GravityBody` |
| Walking, crouch guard, contacts (client) | `client/GravityWalk` |
| Jump, camera, swimming/ladder pull | `client/GravityRollClient` |
| Player model | `client/GravityBodyRender` |
| Fly-kick guard, dimensional room sync | `worldgen/GravityRollServer`, `net/GravityRoomPacket`, `client/GravityRoomClient` |
| Mixins | `mixin/*Gravity*`, `mixin/client/*Gravity*` (not `WorldGenTickAccessGravityMixin`, which is older and unrelated) |

The angle is worked out on both sides from the synced cycle config and X, so it needs no packet. The only packet
says whether the player is in a dimensional room.

## Traps already hit

- **Don't cancel `travel`.** Sable carries players from a hook at its RETURN, so cancelling it leaves them behind.
  Only the inner move is replaced, and the velocity is corrected at RETURN.
- **The hitbox must stay bottom-centred on the position.** Sable's collision assumes it. Other anchors, or a box
  that flips suddenly, throw the player off walls. The body eases at 3° a tick for that reason.
- **The box must grow away from the surface gravity presses on** (`restOnGravitySide`), or it ends up in the wall.
- **Vanilla `noCollision` can't see the train.** The crouch guard asks Sable's `CanFallAtleastHelper`, a Sable
  internal, so check it again on every Sable bump.
- **`SNEAK_PROBE` is 0.6 on purpose.** At 0.05 Sable never found the deck, and crouching on the train froze you.
- **`makeBoundingBox` runs inside the entity constructor**, before abilities and game mode exist. Keep the null
  guards in `GravityBody.theta`.

## Tested

Unit tests: `GravityRollTest` (6), `GravityFrameTest` (8), `GravityBodyTest` (6). All pass, and so did the last full
`./gradlew build`, which ran just before `a5cc8f666f` was committed.

In game, with temporary probes that have since been deleted:

- Riding, standing and jumping on the moving train at about 10°, 46°, 61°, 86° and 180°, with no launches.
- Crouching in place at 10°, 30°, 45°, 90° and 180°. Climbing with W at 30° and 45°.
- Crouch edge guard on a floating platform (10°) and wall (90°), at a wall at 34°, and on the moving train at
  about 10 to 15°.
- Dedicated server with `allow-flight=false`: no fly kick over 8 seconds. **This was the first version only**, before
  the walking and hitbox work.

## Not tested

- Walking in and out of a dimensional room.
- Crouching on carriage walls or ceilings of the moving train.
- A whole ride through the span without teleporting.
- Two players, or how others see a rolled player. Other players in a dimensional room may look rotated.
- Laps 3 and 4 in game, elytra, and a dedicated server on the current version.

## Seen but not explained

- At about 15° on the train, walking forward without crouching ended in a low spot: forced crouch, and the train
  stopped carrying the player (X stayed constant). Seen once.
- Pressing W on the train at 46°, 61° and 86° went nowhere in one probe. It could have been a wall ahead or a bug.
- The crouch guard may stop about a block early on the train's left side (stopped at z≈1.45, deck still there at
  z≈0.05).
- Sprint-jumping still gets its boost along the world yaw, not the rolled one.

## Testing it

`./gradlew runClient -Pbot=false`, in a world with cheats. Positions are for the default config, lap 2:

| Command | Gravity |
|---|---|
| `/dtp 131900` | 45° |
| `/dtp 133050` | 90° |
| `/dtp 135351` | upside down |
| `/dtp 139990` | the end, back to normal |
| `/dtp upside_down` | lap 1, should be unchanged |

## Merging main

A trial merge on 2026-12-24 had one conflict, in `net/DungeonTrainNet.java`. This branch set `PROTOCOL_VERSION` to
270, but `main` has since used 270 for something else and is at 274. Take the next free number (275 that day) and
keep both sides' packets.

`main` also changed the upside-down exit since this branch started (#3615: the band sync now carries the carriage
width). It merges without a conflict, but the roll ends in that same stretch, so re-test the end of the span
afterwards.

## What's left

1. Brennan's feedback on the crouch fix, and the untested list above.
2. Merge `main`, then run the build and tests again.
3. A new Gate 2 report for his approval.
4. Gate 3: PR, and a changelog entry kept vague with no band spoilers. Merge only once he approves.
