package games.brennan.dungeontrain.command;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.logging.LogUtils;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.plot.LevelPlot;
import dev.ryanhcode.sable.sublevel.plot.PlotChunkHolder;
import games.brennan.dungeontrain.event.SpheresCometEvents;
import games.brennan.dungeontrain.worldgen.LodGeneration;
import games.brennan.dungeontrain.debug.BackwardGenTrace;
import games.brennan.dungeontrain.debug.CarriageDebug;
import games.brennan.dungeontrain.debug.DebugFlags;
import games.brennan.dungeontrain.editor.ChiseledBookshelfSync;
import games.brennan.dungeontrain.editor.ContainerContentsPool;
import games.brennan.dungeontrain.editor.ContainerContentsRoller;
import games.brennan.dungeontrain.editor.LootPrefabStore;
import games.brennan.dungeontrain.ship.ManagedShip;
import games.brennan.dungeontrain.train.Trains;
import games.brennan.dungeontrain.ship.Shipyards;
import games.brennan.dungeontrain.ship.sable.ColliderBatch;
import games.brennan.dungeontrain.ship.sable.TracksideColliderFilter;
import games.brennan.dungeontrain.ship.sable.PhysicsFreezeController;
import games.brennan.dungeontrain.perf.TickPhaseClock;
import games.brennan.dungeontrain.ship.sable.PhysicsSubstepTuner;
import games.brennan.dungeontrain.ship.sable.SableManagedShip;
import games.brennan.dungeontrain.train.CarriageDims;
import games.brennan.dungeontrain.train.ContentsDespawnController;
import games.brennan.dungeontrain.train.TrainAssembler;
import games.brennan.dungeontrain.train.TrainCarriageAppender;
import games.brennan.dungeontrain.train.TrainTransformProvider;
import games.brennan.dungeontrain.world.DungeonTrainWorldData;
import games.brennan.dungeontrain.worldgen.GenProfiler;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3d;
import org.joml.primitives.AABBdc;
import org.slf4j.Logger;

import java.util.Map;
import java.util.Optional;

/**
 * {@code /dungeontrain debug scan} — walks every active carriage index of
 * every loaded Dungeon Train and reports sliver candidates (non-air blocks
 * outside the canonical footprint) via {@link CarriageDebug}.
 */
public final class DebugCommand {

    private static final Logger LOGGER = LogUtils.getLogger();

    private DebugCommand() {}

    public static LiteralArgumentBuilder<CommandSourceStack> build() {
        return Commands.literal("debug")
            .then(Commands.literal("scan").executes(ctx -> runScan(ctx.getSource())))
            // /dungeontrain debug mailbox mail add <n> | mail clear | place | clear | status
            .then(MailboxDebugCommand.build())
            // /dungeontrain debug liveroom look <room> | cancel | say <text> | status — the live room link, by hand
            .then(LiveRoomDebug.build())
            // /dungeontrain debug portal turn-copy — the room you stand in, turned, for the next pair
            .then(PortalTurnCopyDebug.build())
            // /dungeontrain debug memorial add <flowers> | goto | status
            .then(MemorialDebugCommand.build())
            .then(ChatSpawnDebugCommand.build())
            // /dungeontrain debug date <yyyy-mm-dd|clear>, date-periods — try seasonal templates
            // without changing the machine's clock.
            .then(DatePeriodDebugCommand.date())
            .then(DatePeriodDebugCommand.list())
            // /dungeontrain debug stage-placeholders — walks every live carriage's footprint and
            // counts stage placeholder blocks that survived generation (expected: none) plus the
            // top real blocks, so a build's placeholders can be proven resolved without a client.
            .then(Commands.literal("stage-placeholders").executes(ctx -> runStagePlaceholderScan(ctx.getSource())))
            // /dungeontrain debug track-stage-placeholders [radius] — counts Track Stage blocks
            // (trackstage_*) left in the loaded chunks around the caller (expected: none outside the
            // editor's track plots), and what the nearest one is, so a track stamp can be proven resolved.
            .then(Commands.literal("track-stage-placeholders")
                .executes(ctx -> runTrackStagePlaceholderScan(ctx.getSource(), 8))
                .then(Commands.argument("radius", com.mojang.brigadier.arguments.IntegerArgumentType.integer(1, 32))
                    .executes(ctx -> runTrackStagePlaceholderScan(ctx.getSource(),
                        com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(ctx, "radius")))))
            // /dungeontrain debug editor-locate — the (category, model) the status HUD resolves for
            // the running player, plus the resident category; editor-layer — blocks standing in the
            // plot layer inside vs outside the resident category's plots (loaded chunks). Together
            // they prove a category switch left nothing of the previous one, without a client HUD.
            .then(Commands.literal("editor-locate").executes(ctx -> runEditorLocate(ctx.getSource())))
            .then(Commands.literal("editor-layer").executes(ctx -> runEditorLayer(ctx.getSource())))
            // /dungeontrain debug physicsfreeze <on|off|status> — toggles the #646 physics-freeze
            // of untracked carriages. `off` restores every frozen body next tick. Drives the Gate 2
            // matched-toggle A/B (freeze off vs on, same seed/path — chunk-gen noise cancels).
            // Live Eye text filter: behave as if someone were live (so chat/book masking can be tried
            // without a stream), and walk the strike ladder without typing anything.
            .then(Commands.literal("live-moderation")
                .then(Commands.literal("force")
                    .then(Commands.literal("on").executes(ctx -> setLiveModerationForce(ctx.getSource(), true)))
                    .then(Commands.literal("off").executes(ctx -> setLiveModerationForce(ctx.getSource(), false))))
                .then(Commands.literal("strike").executes(ctx -> liveModerationStrike(ctx.getSource()))))
            .then(Commands.literal("physicsfreeze")
                .then(Commands.literal("on").executes(ctx -> setPhysicsFreeze(ctx.getSource(), true)))
                .then(Commands.literal("off").executes(ctx -> setPhysicsFreeze(ctx.getSource(), false)))
                .then(Commands.literal("status").executes(ctx -> physicsFreezeStatus(ctx.getSource())))
                // rooms <on|off|status> — whether a tracker inside a dimensional carriage counts as
                // watching. Drives the Gate 2 A/B of parking a train while its rider is in a room.
                .then(Commands.literal("rooms")
                    .then(Commands.literal("on").executes(ctx -> setRoomPark(ctx.getSource(), true)))
                    .then(Commands.literal("off").executes(ctx -> setRoomPark(ctx.getSource(), false)))
                    .then(Commands.literal("status").executes(ctx -> physicsFreezeStatus(ctx.getSource())))))
            // /dungeontrain debug colliderbatch <on|off|status> — toggles ColliderBatch, the
            // whole-section Sable collider re-upload that replaces per-block updates over a carriage
            // stamp. `off` restores Sable's per-block path from the next spawnGroup. Drives the Gate 2
            // matched-toggle A/B: same ride, compare [mspt] avgTickMs= / blockChanges= /
            // colliderRebuilds= / batchedBlockChanges= in the seconds after each append.
            .then(Commands.literal("colliderbatch")
                .then(Commands.literal("on").executes(ctx -> setColliderBatch(ctx.getSource(), true)))
                .then(Commands.literal("off").executes(ctx -> setColliderBatch(ctx.getSource(), false)))
                .then(Commands.literal("status").executes(ctx -> colliderBatchStatus(ctx.getSource()))))
            // /dungeontrain debug defer-contents <on|off|status> — toggles PendingContentsFill: a group
            // built far from every player gets its contents on the next tick. `off` fills every group on
            // the tick it is built, as before. A/B inside one ride: compare [stuck.appender] per tick.
            .then(Commands.literal("defer-contents")
                .then(Commands.literal("on").executes(ctx -> setDeferContents(ctx.getSource(), true)))
                .then(Commands.literal("off").executes(ctx -> setDeferContents(ctx.getSource(), false)))
                .then(Commands.literal("status").executes(ctx -> deferContentsStatus(ctx.getSource()))))
            // /dungeontrain debug trackside <on|off|status> — toggles TracksideColliderFilter, which keeps
            // the world blocks touching the train's sides out of Sable's physics. Switching re-uploads the
            // sections beside the track. A/B: park the train in a forest and compare [mspt] physMs=.
            .then(Commands.literal("trackside")
                .then(Commands.literal("on").executes(ctx -> setTrackside(ctx.getSource(), true)))
                .then(Commands.literal("off").executes(ctx -> setTrackside(ctx.getSource(), false)))
                .then(Commands.literal("status").executes(ctx -> tracksideStatus(ctx.getSource()))))
            // /dungeontrain debug substep-tuner <on|off|status> — toggles the adaptive Sable
            // substepsPerTick tuner (2→1 on a long or slow train, see PhysicsSubstepTuner). `off` restores
            // Sable's baseline next reconcile. Drives the Gate 2 matched-toggle A/B: same ride,
            // compare [mspt] physMs= and avgTickMs= at equal carriages= with it on vs off.
            // /dungeontrain debug sealedspawns <on|off> — off lets natural-spawn tries run in the empty
            // basement again (SealedSpawnStarts). Same-ride A/B: compare [mspt.phases] ctSpawn=.
            .then(Commands.literal("sealedspawns")
                .then(Commands.literal("on").executes(ctx -> setSealedSpawns(ctx.getSource(), true)))
                .then(Commands.literal("off").executes(ctx -> setSealedSpawns(ctx.getSource(), false))))
            // /dungeontrain debug band-spawn-gate <on|off|status> — off leaves band spawn refusals to the late
            // FinalizeSpawn handlers again (BandSpawnListGate). Same-ride A/B: compare [mspt.phases]
            // spBuilt= and ctSpawn= inside a band.
            .then(Commands.literal("band-spawn-gate")
                .then(Commands.literal("on").executes(ctx -> setBandSpawnGate(ctx.getSource(), true)))
                .then(Commands.literal("off").executes(ctx -> setBandSpawnGate(ctx.getSource(), false)))
                .then(Commands.literal("status").executes(ctx -> setBandSpawnGate(ctx.getSource(),
                    games.brennan.dungeontrain.event.BandSpawnListGate.ENABLED))))
            // /dungeontrain debug ticktimers <on|off|status> — toggles TickPhaseClock, the per-phase
            // tick timing behind [mspt] entMs=/beMs=/chunkMs=/evMs= and [mspt.phases]. Drives the
            // Gate 2 overhead A/B: same ride, compare [mspt] tickMs= with it on vs off.
            // `all` writes [mspt.phases] every window instead of only slow ones (`slow` undoes it).
            // `stall <ms>` (dev builds only) sleeps the server thread so ServerStallWatchdog can be
            // seen to tell a real stall (watchdogLateMs near 0) from a process pause.
            .then(Commands.literal("ticktimers")
                .then(Commands.literal("on").executes(ctx -> setTickTimers(ctx.getSource(), true)))
                .then(Commands.literal("off").executes(ctx -> setTickTimers(ctx.getSource(), false)))
                .then(Commands.literal("status").executes(ctx -> setTickTimers(ctx.getSource(), TickPhaseClock.ENABLED)))
                .then(Commands.literal("all").executes(ctx -> logEveryWindow(ctx.getSource(), true)))
                .then(Commands.literal("slow").executes(ctx -> logEveryWindow(ctx.getSource(), false)))
                .then(Commands.literal("stall")
                    .then(Commands.argument("ms", com.mojang.brigadier.arguments.IntegerArgumentType.integer(1, 60_000))
                        .executes(ctx -> stallServerThread(ctx.getSource(),
                            com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(ctx, "ms"))))))
            .then(Commands.literal("substep-tuner")
                .then(Commands.literal("on").executes(ctx -> setSubstepTuner(ctx.getSource(), true)))
                .then(Commands.literal("off").executes(ctx -> setSubstepTuner(ctx.getSource(), false)))
                .then(Commands.literal("status").executes(ctx -> substepTunerStatus(ctx.getSource()))))
            // /dungeontrain debug contentsdespawn <on|off|status> — toggles the distance gate that
            // sweeps carriage contents mobs out of the level while no player is near. `off` restores
            // every held snapshot over the next few ticks. Drives the Gate 2 matched-toggle A/B
            // (despawn off vs on, same seed/path — chunk-gen noise cancels).
            .then(Commands.literal("contentsdespawn")
                .then(Commands.literal("on").executes(ctx -> setContentsDespawn(ctx.getSource(), true)))
                .then(Commands.literal("off").executes(ctx -> setContentsDespawn(ctx.getSource(), false)))
                .then(Commands.literal("status").executes(ctx -> contentsDespawnStatus(ctx.getSource())))
                // disk <normal|slow <ms>|fail> — dev builds: fake a slow or failing disk under the
                // snapshot writer, to prove the sweep never waits on it and never loses a mob.
                .then(Commands.literal("disk")
                    .then(Commands.literal("normal").executes(ctx -> setSnapshotDisk(ctx.getSource(), 0, false)))
                    .then(Commands.literal("fail").executes(ctx -> setSnapshotDisk(ctx.getSource(), 0, true)))
                    .then(Commands.literal("slow")
                        .then(Commands.argument("ms", com.mojang.brigadier.arguments.IntegerArgumentType.integer(1, 600_000))
                            .executes(ctx -> setSnapshotDisk(ctx.getSource(),
                                com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(ctx, "ms"), false))))))
            // /dungeontrain debug gen-timing <on|off|status> — toggles the [gen.timing] chunk-gen
            // attribution profiler (see GenProfiler). Default ON in dev, OFF in prod. Grep [gen.timing]
            // in latest.log while riding to read per-chunk DT gen-cost buckets.
            .then(Commands.literal("gen-timing")
                .then(Commands.literal("on").executes(ctx -> setGenTiming(ctx.getSource(), true)))
                .then(Commands.literal("off").executes(ctx -> setGenTiming(ctx.getSource(), false)))
                .then(Commands.literal("status").executes(ctx -> genTimingStatus(ctx.getSource()))))
            // /dungeontrain debug mirror-drain <ready|legacy|status> — A/B the upside-down mirror drain.
            // `ready` (default) drains only the neighbour-complete READY set; `legacy` reverts to the
            // pre-fix full-pending re-scan every tick. Flip live in the band and compare [ud-drain] ms=.
            .then(Commands.literal("mirror-drain")
                .then(Commands.literal("ready").executes(ctx -> setMirrorDrainLegacy(ctx.getSource(), false)))
                .then(Commands.literal("legacy").executes(ctx -> setMirrorDrainLegacy(ctx.getSource(), true)))
                .then(Commands.literal("status").executes(ctx -> mirrorDrainStatus(ctx.getSource()))))
            // /dungeontrain debug band-earlyout <on|off|status> — toggles the worldgen band
            // early-outs (off-band skips in the density raise, biome forcing, track-bed reject).
            // OFF = pre-change code paths, byte-identical output — drives the Gate 2 matched-toggle
            // A/B: same seed/ride, compare [gen.timing] with the optimisation on vs off.
            .then(Commands.literal("band-earlyout")
                .then(Commands.literal("on").executes(ctx -> setBandEarlyOuts(ctx.getSource(), true)))
                .then(Commands.literal("off").executes(ctx -> setBandEarlyOuts(ctx.getSource(), false)))
                .then(Commands.literal("status").executes(ctx -> bandEarlyOutsStatus(ctx.getSource()))))
            // /dungeontrain debug biome-memo <on|off|status> — toggles the per-column memo in the
            // biome-source hook (ColumnBiomePlan). OFF = the pre-change per-quart path, byte-identical
            // output — drives the Gate 2 A/B: same seed, compare [gen.timing] biome= with it on vs off.
            .then(Commands.literal("biome-memo")
                .then(Commands.literal("on").executes(ctx -> setBiomeMemo(ctx.getSource(), true)))
                .then(Commands.literal("off").executes(ctx -> setBiomeMemo(ctx.getSource(), false)))
                .then(Commands.literal("status").executes(ctx -> biomeMemoStatus(ctx.getSource()))))
            // /dungeontrain debug postprocess-fluid <on|off|status> — toggles skipping provably inert
            // fluid ticks when a new chunk starts ticking (InertFluidSource). OFF = vanilla ticks every
            // post-process fluid mark — drives the Gate 2 A/B; status prints skipped/ticked counts.
            .then(Commands.literal("postprocess-fluid")
                .then(Commands.literal("on").executes(ctx -> setPostProcessFluid(ctx.getSource(), true)))
                .then(Commands.literal("off").executes(ctx -> setPostProcessFluid(ctx.getSource(), false)))
                .then(Commands.literal("status").executes(ctx -> postProcessFluidStatus(ctx.getSource()))))
            // /dungeontrain debug lost-city-memo <on|off|status> — toggles the per-chunk memo of the Lost City
            // start veto (LostCityChunkVeto). OFF = the pre-change per-call path, byte-identical output —
            // drives the Gate 2 A/B: same seed, compare the structure starts with it on vs off.
            .then(Commands.literal("lost-city-memo")
                .then(Commands.literal("on").executes(ctx -> setLostCityMemo(ctx.getSource(), true)))
                .then(Commands.literal("off").executes(ctx -> setLostCityMemo(ctx.getSource(), false)))
                .then(Commands.literal("status").executes(ctx -> lostCityMemoStatus(ctx.getSource()))))
            // /dungeontrain debug unsaved-scan: ask for the editor's unsaved list the way the menu does
            // (EditorDirtyScanQueue: plot chunks loaded by ticket first), where `editor unsaved` scans inline.
            // The pair is the A/B for whether the scan makes the server thread wait on chunk loads.
            .then(Commands.literal("unsaved-scan").executes(ctx -> {
                games.brennan.dungeontrain.editor.EditorDirtyScanQueue.request(ctx.getSource().getPlayerOrException());
                return 1;
            }))
            // /dungeontrain debug chunk-saves — overworld chunks dropped vs written since the server started
            // (UntouchedChunkSaves): an untouched chunk with no player near it is not saved.
            // `touch` marks the chunk you stand in as changed by a player, so it is always saved.
            .then(Commands.literal("chunk-saves").executes(ctx -> chunkSavesStatus(ctx.getSource()))
                .then(Commands.literal("touch").executes(ctx -> touchChunk(ctx.getSource())))
                // `pacer on|off`: ChunkSavePacer (per-tick budgeted chunk saves), to measure autosaves with and without it
                .then(Commands.literal("pacer")
                    .then(Commands.literal("on").executes(ctx -> setChunkSavePacer(ctx.getSource(), true)))
                    .then(Commands.literal("off").executes(ctx -> setChunkSavePacer(ctx.getSource(), false))))
                // `leveldata on|off`: LevelDataWriter (autosave writes level.dat off the server thread)
                .then(Commands.literal("leveldata")
                    .then(Commands.literal("on").executes(ctx -> setLevelDataWriter(ctx.getSource(), true)))
                    .then(Commands.literal("off").executes(ctx -> setLevelDataWriter(ctx.getSource(), false)))))
            // /dungeontrain debug disk-memo <on|off|verify|status> — toggles DiskTestMemo, which skips the disk
            // feature's repeated block tests (WWOO's cliff disks). OFF = vanilla's path; VERIFY re-runs the real
            // test on every remembered answer and counts mismatches (expect 0). status prints and resets counts.
            .then(Commands.literal("disk-memo")
                .then(Commands.literal("on").executes(ctx -> setDiskMemo(ctx.getSource(), games.brennan.dungeontrain.worldgen.DiskTestMemo.Mode.ON)))
                .then(Commands.literal("off").executes(ctx -> setDiskMemo(ctx.getSource(), games.brennan.dungeontrain.worldgen.DiskTestMemo.Mode.OFF)))
                .then(Commands.literal("verify").executes(ctx -> setDiskMemo(ctx.getSource(), games.brennan.dungeontrain.worldgen.DiskTestMemo.Mode.VERIFY)))
                .then(Commands.literal("status").executes(ctx -> diskMemoStatus(ctx.getSource()))))
            // /dungeontrain debug lod-lite <auto|force|off|status> — Distant Horizons LOD-lite Nether-core
            // decoration (see LodGeneration). `auto` (default) = lite only on DH-World Gen threads; `force`
            // = lite on every worldgen thread so a headless server measures the saving with no DH
            // installed; `off` = full decoration everywhere (baseline). Compare [gen.timing] deco=.
            .then(Commands.literal("lod-lite")
                .then(Commands.literal("auto").executes(ctx -> setLodLite(ctx.getSource(), LodGeneration.Mode.AUTO)))
                .then(Commands.literal("force").executes(ctx -> setLodLite(ctx.getSource(), LodGeneration.Mode.FORCE_ON)))
                .then(Commands.literal("off").executes(ctx -> setLodLite(ctx.getSource(), LodGeneration.Mode.FORCE_OFF)))
                .then(Commands.literal("status").executes(ctx -> lodLiteStatus(ctx.getSource()))))
            // /dungeontrain debug nether-passes — core X range + core biomes of the first Nether bands
            // (even passes vanilla, odd passes BetterNether). Also logged at INFO for RCON runs.
            .then(Commands.literal("nether-passes").executes(ctx -> NetherPassesDebug.report(ctx.getSource())))
            .then(Commands.literal("room-visits").executes(ctx -> RoomVisitsDebug.report(ctx.getSource()))
                .then(Commands.literal("reset").executes(ctx -> RoomVisitsDebug.reset(ctx.getSource()))))
            // /dungeontrain debug wind [reload|export|on|off] — the train wind at your feet; reload the tuned
            // profile (scripts/wind/); export band edges for the tuner; a temporary on/off. See wind/WindServer.
            .then(WindDebug.build())
            // /dungeontrain debug perk set|unlock|clear|list: dev builds only (perks/Perks).
            .then(PerkDebug.build())
            // /dungeontrain debug apples [report|seed]: dev builds only, the leftover-apple cleanup (perks/AppleCleanup).
            .then(AppleCleanupDebug.build())
            // /dungeontrain debug carriage-id [rebuild <id>|verify|back] — the id of the carriage you're in,
            // that carriage's group stood up again from an id, and a cell-by-cell check against the train.
            .then(CarriageIdDebug.build())
            // /dungeontrain debug market … — drive the consignment trader market without his screens (MarketDebug).
            .then(MarketDebug.build())
            .then(NapGateDebug.build())
            // /dungeontrain debug mixin-guards — the guarded WorldWeaver/BCLib/BetterEnd/TerraBlender mixins
            // that are off this boot and what each falls back to. Also logged at INFO for RCON runs.
            .then(Commands.literal("mixin-guards").executes(ctx -> MixinGuardsDebug.report(ctx.getSource())))
            // /dungeontrain debug fair-play — each online player's Free Play state and why, for a server
            // admin. Read-only, so it is clean from the console. Also logged at INFO for RCON runs.
            .then(Commands.literal("fair-play").executes(ctx ->
                games.brennan.dungeontrain.cheat.SharedWorldFairPlay.report(ctx.getSource())))
            // /dungeontrain debug hack-check — dev-build self-test of hacked-item detection (HackCheckDebug).
            .then(HackCheckDebug.build())
            // /dungeontrain debug lost-city-templates [status|reset|reach|legacy] — the Big Lost City template
            // cache: pre-loads, evictions and cold lookups by thread kind. `legacy` = the pre-change rule
            // (player's own X, no demand signal) for a same-seed A/B against `reach` (default).
            .then(Commands.literal("lost-city-templates")
                .executes(ctx -> LostCityTemplatesDebug.status(ctx.getSource()))
                .then(Commands.literal("status").executes(ctx -> LostCityTemplatesDebug.status(ctx.getSource())))
                .then(Commands.literal("reset").executes(ctx -> LostCityTemplatesDebug.reset(ctx.getSource())))
                .then(Commands.literal("at")
                    .then(Commands.argument("x", IntegerArgumentType.integer())
                        .executes(ctx -> LostCityTemplatesDebug.at(ctx.getSource(), IntegerArgumentType.getInteger(ctx, "x")))))
                .then(Commands.literal("reach").executes(ctx -> LostCityTemplatesDebug.setMode(ctx.getSource(),
                    games.brennan.dungeontrain.worldgen.LostCityTemplatePreload.Mode.REACH)))
                .then(Commands.literal("legacy").executes(ctx -> LostCityTemplatesDebug.setMode(ctx.getSource(),
                    games.brennan.dungeontrain.worldgen.LostCityTemplatePreload.Mode.LEGACY))))
            // /dungeontrain debug trade-values dump — every registered item with its name, Trade
            // Everything's current value and where it comes from, to <server dir>/trade-values-catalog.json.
            // Copied verbatim to the relay page's catalog.json (dungeon.training/items/).
            .then(Commands.literal("trade-values")
                .then(Commands.literal("dump").executes(ctx -> dumpTradeValues(ctx.getSource()))))
            // /dungeontrain debug cycle-layout [runs] — every band slot's world-X range (run 0 and the doubled
            // runs after it) with the phase read at its midpoint. Also logged at INFO for RCON runs.
            // /dungeontrain debug mix-pick — the mix-zone band each chunk around you generates as (a letter grid,
            // +X to the right), plus the candidate counts. Also logged at INFO for RCON runs.
            .then(Commands.literal("mix-pick").executes(ctx -> MixPickDebug.report(ctx.getSource())))
            // /dungeontrain debug sphere-gravity [on|off] — the spheres pulling at your position and the summed
            // pull; on|off force-toggles the server pass (mobs, items, projectiles). Also logged at INFO.
            .then(Commands.literal("sphere-gravity").executes(ctx -> SphereGravityDebug.report(ctx.getSource()))
                .then(Commands.literal("on").executes(ctx -> SphereGravityDebug.setForcedOff(ctx.getSource(), false)))
                .then(Commands.literal("off").executes(ctx -> SphereGravityDebug.setForcedOff(ctx.getSource(), true))))
            // /dungeontrain debug comet [aimed|miss|ahead|shower] — comet chance where you stand and how many are in
            // flight; aimed|miss|ahead launch one at the nearest train now, shower starts a comet shower sized for
            // where you stand, whatever the band. Also logged at INFO.
            .then(Commands.literal("comet").executes(ctx -> SpheresCometDebug.report(ctx.getSource()))
                .then(Commands.literal("aimed").executes(ctx -> SpheresCometDebug.launch(ctx.getSource(),
                    SpheresCometEvents.Aim.HIT)))
                .then(Commands.literal("miss").executes(ctx -> SpheresCometDebug.launch(ctx.getSource(),
                    SpheresCometEvents.Aim.MISS)))
                .then(Commands.literal("ahead").executes(ctx -> SpheresCometDebug.launch(ctx.getSource(),
                    SpheresCometEvents.Aim.MISS_AHEAD)))
                .then(Commands.literal("shower").executes(ctx -> SpheresCometDebug.shower(ctx.getSource()))))
            // /dungeontrain debug spider-jockey — spawn spiders through the carriage variant-mob path
            // at your feet until one rolls a skeleton jockey; reports whether the rider is in the level
            // and carries the contents tag (regression probe for the ghost-passenger bug).
            .then(Commands.literal("spider-jockey").executes(ctx -> SpiderJockeyDebug.run(ctx.getSource())))
            // /dungeontrain debug brokers lineup|pack: one consignment broker per coat in front of you;
            // swing nearby traders' packs open or closed.
            .then(Commands.literal("brokers")
                .then(Commands.literal("lineup").executes(ctx -> BrokerDebug.lineup(ctx.getSource())))
                .then(Commands.literal("pack")
                    .then(Commands.literal("open").executes(ctx -> BrokerDebug.pack(ctx.getSource(), true)))
                    .then(Commands.literal("close").executes(ctx -> BrokerDebug.pack(ctx.getSource(), false)))))
            // /dungeontrain debug archive-bots spawn|status|interact: test Archive Bots without a GUI.
            .then(Commands.literal("archive-bots")
                .then(Commands.literal("spawn").executes(ctx -> ArchiveBotDebug.spawn(ctx.getSource())))
                .then(Commands.literal("status").executes(ctx -> ArchiveBotDebug.status(ctx.getSource())))
                .then(Commands.literal("interact").executes(ctx -> ArchiveBotDebug.interact(ctx.getSource()))))
            // /dungeontrain debug transition-flatbeds — each band transition's world X, timing and the
            // carriage(s) its flatbed claimed (or the lead rider's predicted carriage while pending).
            .then(Commands.literal("transition-flatbeds").executes(ctx -> TransitionFlatbedsDebug.report(ctx.getSource())))
            .then(Commands.literal("cycle-layout")
                .executes(ctx -> CycleLayoutDebug.report(ctx.getSource(), 2))
                .then(Commands.argument("runs", IntegerArgumentType.integer(1, 8))
                    .executes(ctx -> CycleLayoutDebug.report(ctx.getSource(), IntegerArgumentType.getInteger(ctx, "runs")))))
            // /dungeontrain debug band-advancements — the journey advancement chain in layout order (the
            // parents the datapack rewriter applied at load). Also logged at INFO for RCON runs.
            // `at <x>` probes every band trigger's column test at that world-X (what a player there would earn).
            .then(Commands.literal("band-advancements")
                .executes(ctx -> BandAdvancementsDebug.report(ctx.getSource()))
                .then(Commands.literal("at")
                    .then(Commands.argument("x", IntegerArgumentType.integer())
                        .executes(ctx -> BandAdvancementsDebug.probe(ctx.getSource(), IntegerArgumentType.getInteger(ctx, "x"))))))
            // /dungeontrain debug overworld-laps — the overworld gaps either side of the first Nether bands,
            // which second-lap mod owns each (WWOO before, Biomes O' Plenty after, odd laps) and a biome
            // census sampled from the overworld source. Also logged at INFO for RCON runs.
            .then(Commands.literal("overworld-laps").executes(ctx -> OverworldLapsDebug.report(ctx.getSource())))
            // /dungeontrain debug event-countdown — all four upcoming-event chat lines (24 h, 1 h, 10 min,
            // now) for the next update-page event, sent to you at once.
            .then(Commands.literal("event-countdown").executes(ctx ->
                games.brennan.dungeontrain.event.upcoming.EventCountdownDebug.preview(ctx.getSource())))
            // /dungeontrain debug sampler-pool — the shared End-band / sphere sampler pool: threads, jobs
            // waiting, and what the queue cap has evicted or refused since this world loaded.
            .then(Commands.literal("sampler-pool").executes(ctx -> {
                games.brennan.dungeontrain.worldgen.SamplerPool pool = games.brennan.dungeontrain.worldgen.SamplerPool.shared();
                games.brennan.dungeontrain.worldgen.SamplerPool.Stats stats = pool.stats();
                ctx.getSource().sendSuccess(() -> Component.literal("[sampler-pool] threads=" + pool.threads()
                        + " queued=" + stats.queued() + " peak=" + stats.peakQueued()
                        + " evicted=" + stats.evicted() + " refused=" + stats.refused()
                        + " dropped=" + stats.dropped()), false);
                return 1;
            }))
            // /dungeontrain debug portal-sites [count] — which stretch each overworld dimensional
            // carriage's sample site sits in, old scattered rule vs the stretch rules. INFO-logged too.
            .then(Commands.literal("portal-sites")
                .executes(ctx -> PortalSitesDebug.report(ctx.getSource(), PortalSitesDebug.DEFAULT_COUNT))
                .then(Commands.literal("probe-end")
                    .executes(ctx -> PortalSitesDebug.probeEnd(ctx.getSource(), 3))
                    .then(Commands.argument("count", IntegerArgumentType.integer(1, 20))
                        .executes(ctx -> PortalSitesDebug.probeEnd(ctx.getSource(), IntegerArgumentType.getInteger(ctx, "count")))))
                .then(Commands.argument("count", IntegerArgumentType.integer(1, 100_000))
                    .executes(ctx -> PortalSitesDebug.report(ctx.getSource(), IntegerArgumentType.getInteger(ctx, "count")))))
            // /dungeontrain debug author-rooms [count] [player] — how often the lottery lands on an
            // author room, the share each rolls and the sub-room that fits it. INFO-logged too.
            .then(Commands.literal("author-rooms")
                .executes(ctx -> AuthorRoomsDebug.report(ctx.getSource(), AuthorRoomsDebug.DEFAULT_COUNT, null))
                .then(Commands.argument("count", IntegerArgumentType.integer(1, 100_000))
                    .executes(ctx -> AuthorRoomsDebug.report(ctx.getSource(),
                        IntegerArgumentType.getInteger(ctx, "count"), null))
                    .then(Commands.argument("player", net.minecraft.commands.arguments.EntityArgument.player())
                        .executes(ctx -> AuthorRoomsDebug.report(ctx.getSource(),
                            IntegerArgumentType.getInteger(ctx, "count"),
                            net.minecraft.commands.arguments.EntityArgument.getPlayer(ctx, "player"))))))
            .then(Commands.literal("pair")
                .executes(ctx -> runPair(ctx.getSource(), 0.0))
                .then(Commands.argument("velocity", DoubleArgumentType.doubleArg())
                    .executes(ctx -> runPair(ctx.getSource(), DoubleArgumentType.getDouble(ctx, "velocity")))))
            // /dungeontrain debug wireframes <type|all> on|off — each of
            // the five wireframes has its own toggle. {@code all} flips
            // every flag at once. Legacy {@code wireframes on|off}
            // (without a type literal) is kept as an alias for
            // {@code wireframes all on|off} so muscle memory survives.
            .then(Commands.literal("wireframes")
                .then(Commands.literal("on").executes(ctx -> setAllWireframes(ctx.getSource(), true)))
                .then(Commands.literal("off").executes(ctx -> setAllWireframes(ctx.getSource(), false)))
                .then(Commands.literal("all")
                    .then(Commands.literal("on").executes(ctx -> setAllWireframes(ctx.getSource(), true)))
                    .then(Commands.literal("off").executes(ctx -> setAllWireframes(ctx.getSource(), false))))
                .then(Commands.literal("gap-cubes")
                    .then(Commands.literal("on").executes(ctx -> setGapCubes(ctx.getSource(), true)))
                    .then(Commands.literal("off").executes(ctx -> setGapCubes(ctx.getSource(), false))))
                .then(Commands.literal("gap-line")
                    .then(Commands.literal("on").executes(ctx -> setGapLine(ctx.getSource(), true)))
                    .then(Commands.literal("off").executes(ctx -> setGapLine(ctx.getSource(), false))))
                .then(Commands.literal("next-spawn")
                    .then(Commands.literal("on").executes(ctx -> setNextSpawn(ctx.getSource(), true)))
                    .then(Commands.literal("off").executes(ctx -> setNextSpawn(ctx.getSource(), false))))
                .then(Commands.literal("collision")
                    .then(Commands.literal("on").executes(ctx -> setCollision(ctx.getSource(), true)))
                    .then(Commands.literal("off").executes(ctx -> setCollision(ctx.getSource(), false))))
                .then(Commands.literal("hud-distance")
                    .then(Commands.literal("on").executes(ctx -> setHudDistance(ctx.getSource(), true)))
                    .then(Commands.literal("off").executes(ctx -> setHudDistance(ctx.getSource(), false)))))
            // /dungeontrain debug chatlogs <type|all> on|off — gates the
            // in-game CHAT broadcasts emitted by the spawn / collision
            // codepaths. Independent of the wireframes sub-tree so a
            // player can keep visual overlays on while silencing chat
            // (or vice versa). All flags default off.
            .then(Commands.literal("chatlogs")
                .then(Commands.literal("all")
                    .then(Commands.literal("on").executes(ctx -> setAllChatLogs(ctx.getSource(), true)))
                    .then(Commands.literal("off").executes(ctx -> setAllChatLogs(ctx.getSource(), false))))
                .then(Commands.literal("train-spawn")
                    .then(Commands.literal("on").executes(ctx -> setChatTrainSpawn(ctx.getSource(), true)))
                    .then(Commands.literal("off").executes(ctx -> setChatTrainSpawn(ctx.getSource(), false))))
                .then(Commands.literal("stall")
                    .then(Commands.literal("on").executes(ctx -> setChatStallTrain(ctx.getSource(), true)))
                    .then(Commands.literal("off").executes(ctx -> setChatStallTrain(ctx.getSource(), false))))
                .then(Commands.literal("collision")
                    .then(Commands.literal("on").executes(ctx -> setChatCollision(ctx.getSource(), true)))
                    .then(Commands.literal("off").executes(ctx -> setChatCollision(ctx.getSource(), false)))))
            // /dungeontrain debug spawnmode auto|manual — switches the
            // appender between auto-spawn and J-keybind manual spawn.
            .then(Commands.literal("spawnmode")
                .then(Commands.literal("auto").executes(ctx -> setSpawnMode(ctx.getSource(), false)))
                .then(Commands.literal("manual").executes(ctx -> setSpawnMode(ctx.getSource(), true))))
            // /dungeontrain debug contents-entities on|off — gates verbose
            // lifecycle logging for contents entities (per-entity JOIN /
            // LEAVE with stack trace, plus per-entity spawn lines). Off by
            // default — flip on when investigating entity-disappearance
            // regressions. The kill-ahead exemption that prevents the
            // original disappearance bug doesn't depend on this flag; it
            // uses the entity tag alone, which is always set.
            .then(Commands.literal("contents-entities")
                .then(Commands.literal("on").executes(ctx -> setLogContentsEntities(ctx.getSource(), true)))
                .then(Commands.literal("off").executes(ctx -> setLogContentsEntities(ctx.getSource(), false))))
            // /dungeontrain debug loot-rolls on|off — gates the per-furnace-roll
            // diagnostic in ContainerContentsRoller. Off by default; turn on when
            // troubleshooting why a furnace came out empty or wrong.
            .then(Commands.literal("loot-rolls")
                .then(Commands.literal("on").executes(ctx -> setLogLootRolls(ctx.getSource(), true)))
                .then(Commands.literal("off").executes(ctx -> setLogLootRolls(ctx.getSource(), false))))
            // /dungeontrain debug vault-roll <trial|ominous|green> [times] — rolls a vault type's default
            // reward as that many players and logs every item ([DT-vault-roll]); chat gets the tally.
            .then(VaultRollDebug.node())
            // /dungeontrain debug live-eye-boost status | sample <prefab> [rolls] | stream start|stop (LiveEyeBoostDebug).
            .then(LiveEyeBoostDebug.node())
            // /dungeontrain debug hacked <mark|info|registry>: the hacked-item flag (provenance.HackedItem).
            .then(HackedDebug.node())
            // /dungeontrain debug lucky-gear <level> [count] [entity] — runs the carriage difficulty pass on
            // off-world mobs and reports the lucky-gear share and lucky vs normal armor (LuckyGearDebug).
            .then(LuckyGearDebug.node())
            // /dungeontrain debug traingen on|off|status — the backward-generation
            // investigation switch. `on` arms EVERY probe the backward lane has in one
            // go (the [bwdgen] decision trace, the spawn-stall detector, the
            // [seamgap]/[anchor-div]/[bwd-place] probes, and their chat announcements)
            // so a test ride needs a single command. `status` prints the newest
            // backward-lane state per train IN CHAT — the point being that when the
            // train visibly stops extending, one command names the gate that stopped it
            // without leaving the game or reading a log.
            .then(Commands.literal("traingen")
                .then(Commands.literal("on").executes(ctx -> setTrainGenTrace(ctx.getSource(), true)))
                .then(Commands.literal("off").executes(ctx -> setTrainGenTrace(ctx.getSource(), false)))
                .then(Commands.literal("status").executes(ctx -> trainGenStatus(ctx.getSource()))))
            // /dungeontrain debug seamgap-trace on|off — opt-in backward-seam-gap
            // diagnostic probes ([seamgap]/[bwd-place]/[anchor-div]/[capture-lag]).
            // Off by default; turn on for a backward-ride session to capture the
            // per-seam world-gap-vs-pIdx time series that diagnoses the growing
            // backward-gap regression. Server-side logging only.
            .then(Commands.literal("seamgap-trace")
                .then(Commands.literal("on").executes(ctx -> setSeamGapTrace(ctx.getSource(), true)))
                .then(Commands.literal("off").executes(ctx -> setSeamGapTrace(ctx.getSource(), false))))
            // /dungeontrain debug trains-trace on|off — the per-call roster of every loaded
            // carriage ([trains]). Off by default: byTrainId runs several times a tick, so this
            // is a heavy line to leave on, and it used to be gated on LOGGER.isDebugEnabled(),
            // which NeoForge leaves true for every player. Turn it on to see which sub-levels a
            // train actually claims when membership looks wrong. Server-side logging only.
            .then(Commands.literal("trains-trace")
                .then(Commands.literal("on").executes(ctx -> setTrainsTrace(ctx.getSource(), true)))
                .then(Commands.literal("off").executes(ctx -> setTrainsTrace(ctx.getSource(), false))))
            // /dungeontrain debug puppet-trace on|off — where each portal puppet is described to be,
            // every tick, and (single-player) where the client resolves the nearest one each frame.
            // For chasing shimmer: it says whether the wobble is in the numbers the server sends or
            // in how the client draws them.
            .then(Commands.literal("puppet-trace")
                .then(Commands.literal("on").executes(ctx -> setPuppetTrace(ctx.getSource(), true)))
                .then(Commands.literal("off").executes(ctx -> setPuppetTrace(ctx.getSource(), false))))
            // /dungeontrain debug dupe-guard on|off|status — the duplicate-anchor guard.
            // Two live sub-levels can land on one anchor (a group reaped as gone and respawned,
            // then resurrected from Sable's holding store), which reads in-game as two identical
            // trains stacked on each other. on|off gates the DELETION half only: detection and
            // its [dupe] logging stay on regardless, so a suspected false positive can be turned
            // off without losing the diagnosis. status reports the counters and the holding index.
            .then(Commands.literal("dupe-guard")
                .then(Commands.literal("on").executes(ctx -> setDupeGuard(ctx.getSource(), true)))
                .then(Commands.literal("off").executes(ctx -> setDupeGuard(ctx.getSource(), false)))
                .then(Commands.literal("status").executes(ctx -> dupeGuardStatus(ctx.getSource()))))
            // /dungeontrain debug reroll <prefabId> — scan every loaded ship's
            // bounding box for blocks whose state matches the prefab's source
            // block, then re-roll their NBT through the current pool. Fixes
            // already-spawned carriage containers whose contents were rolled
            // before a template edit landed.
            .then(Commands.literal("reroll")
                .then(Commands.argument("prefabId", StringArgumentType.string())
                    .executes(ctx -> runReroll(ctx.getSource(), StringArgumentType.getString(ctx, "prefabId")))));
    }

    /**
     * Arm (or disarm) every backward-generation probe at once. Deliberately a
     * master switch rather than four separate toggles: the failure being
     * investigated is intermittent, so a ride that has to be repeated because one
     * probe was left off is a wasted test.
     */
    private static int setTrainGenTrace(CommandSourceStack source, boolean on) {
        setTrainGenTraceProbes(source.getServer(), on);
        source.sendSuccess(() -> Component.literal(
            "[DungeonTrain] Backward-generation trace " + (on ? "ON" : "OFF")
                + (on ? " — [bwdgen] + stall detector + [seamgap]/[anchor-div] armed; "
                        + "run '/dungeontrain debug traingen status' when the train stops extending"
                      : "")
        ).withStyle(on ? ChatFormatting.GREEN : ChatFormatting.GRAY), true);
        return 1;
    }

    /**
     * The four train-generation probes behind {@code /dungeontrain debug traingen}, as one switch.
     * Also armed by default on dev builds ({@link games.brennan.dungeontrain.debug.DevTraceDefaults})
     * so a test ride never has to be repeated because the trace was off.
     */
    public static void setTrainGenTraceProbes(net.minecraft.server.MinecraftServer server, boolean on) {
        BackwardGenTrace.setEnabled(on);
        TrainCarriageAppender.setStallDetectionEnabled(on);
        TrainCarriageAppender.setSeamGapTraceEnabled(on);
        games.brennan.dungeontrain.train.Trains.setTrainsTraceEnabled(on);
        DebugFlags.setChatStallTrain(server, on);
    }

    /**
     * Print the newest backward-lane sample for every loaded train. Answers "why
     * did the train stop growing behind me?" at the moment it happens.
     */
    private static int trainGenStatus(CommandSourceStack source) {
        java.util.List<String> lines = BackwardGenTrace.statusLines();
        source.sendSuccess(() -> Component.literal(
            "[DungeonTrain] Backward-gen trace " + (BackwardGenTrace.enabled() ? "ON" : "OFF")
                + " — " + lines.size() + " train(s) sampled"
        ).withStyle(BackwardGenTrace.enabled() ? ChatFormatting.GREEN : ChatFormatting.GRAY), false);
        if (lines.isEmpty()) {
            source.sendSuccess(() -> Component.literal(
                "  no samples yet — is the trace on, and is a train loaded?"
            ).withStyle(ChatFormatting.GRAY), false);
            return 1;
        }
        for (String line : lines) {
            source.sendSuccess(() -> Component.literal("  " + line).withStyle(ChatFormatting.YELLOW), false);
        }
        return lines.size();
    }

    private static int setLiveModerationForce(CommandSourceStack source, boolean on) {
        games.brennan.dungeontrain.moderation.LiveModerationScope.devForce = on;
        source.sendSuccess(() -> Component.literal(
            "[DungeonTrain] Live text filter forced " + (on ? "ON — chat and books are checked as if someone were live" : "OFF")
        ).withStyle(on ? ChatFormatting.GREEN : ChatFormatting.GRAY), true);
        return 1;
    }

    private static int liveModerationStrike(CommandSourceStack source) {
        ServerPlayer player = source.getPlayer();
        if (player == null) {
            source.sendFailure(Component.literal("live-moderation strike needs a player."));
            return 0;
        }
        games.brennan.dungeontrain.event.LiveModeration.strike(player, "debug", java.util.List.of("debug"), "/dungeontrain debug live-moderation strike");
        return 1;
    }

    private static int setPhysicsFreeze(CommandSourceStack source, boolean on) {
        PhysicsFreezeController.ENABLED = on;
        source.sendSuccess(() -> Component.literal(
            "[DungeonTrain] Physics-freeze " + (on ? "ON" : "OFF — all bodies restored next tick")
        ).withStyle(on ? ChatFormatting.GREEN : ChatFormatting.GRAY), true);
        return 1;
    }

    private static int runEditorLocate(CommandSourceStack source) {
        ServerPlayer player = source.getPlayer();
        if (player == null) {
            source.sendFailure(Component.literal("editor-locate needs a player (execute as <name> run …)."));
            return 0;
        }
        CarriageDims dims = DungeonTrainWorldData.get(source.getServer().overworld()).dims();
        String line = games.brennan.dungeontrain.editor.EditorLayerDebug.locateLine(player, dims);
        LOGGER.info(line);
        source.sendSuccess(() -> Component.literal(line), false);
        return 1;
    }

    private static int runEditorLayer(CommandSourceStack source) {
        ServerLevel overworld = source.getServer().overworld();
        CarriageDims dims = DungeonTrainWorldData.get(overworld).dims();
        String line = games.brennan.dungeontrain.editor.EditorLayerDebug.layerLine(overworld, dims);
        LOGGER.info(line);
        source.sendSuccess(() -> Component.literal(line), false);
        return 1;
    }

    private static int setRoomPark(CommandSourceStack source, boolean on) {
        PhysicsFreezeController.ROOM_PARK_ENABLED = on;
        source.sendSuccess(() -> Component.literal(
            "[DungeonTrain] Physics-freeze rooms " + (on
                ? "ON — a player in a dimensional carriage no longer keeps the carriages above live"
                : "OFF — any tracker keeps a carriage live")
        ).withStyle(on ? ChatFormatting.GREEN : ChatFormatting.GRAY), true);
        return 1;
    }

    private static int physicsFreezeStatus(CommandSourceStack source) {
        source.sendSuccess(() -> Component.literal(String.format(
            "[DungeonTrain] Physics-freeze %s (rooms %s) — resident=%d active=%d frozen=%d secluded=%d",
            PhysicsFreezeController.ENABLED ? "ON" : "OFF",
            PhysicsFreezeController.ROOM_PARK_ENABLED ? "ON" : "OFF",
            PhysicsFreezeController.lastResident(), PhysicsFreezeController.lastActive(),
            PhysicsFreezeController.lastFrozen(), PhysicsFreezeController.lastSecluded())), false);
        return 1;
    }

    private static int setColliderBatch(CommandSourceStack source, boolean on) {
        ColliderBatch.ENABLED = on;
        source.sendSuccess(() -> Component.literal(
            "[DungeonTrain] Collider-batch " + (on ? "ON" : "OFF — per-block Sable collider updates from the next stamp")
        ).withStyle(on ? ChatFormatting.GREEN : ChatFormatting.GRAY), true);
        return 1;
    }

    private static int colliderBatchStatus(CommandSourceStack source) {
        source.sendSuccess(() -> Component.literal(
            "[DungeonTrain] Collider-batch " + (ColliderBatch.ENABLED ? "ON" : "OFF")), false);
        return 1;
    }

    private static int setDeferContents(CommandSourceStack source, boolean on) {
        games.brennan.dungeontrain.train.PendingContentsFill.setEnabled(on);
        source.sendSuccess(() -> Component.literal(
            "[DungeonTrain] Contents on the next tick " + (on ? "ON" : "OFF, every group is filled on the tick it is built")
        ).withStyle(on ? ChatFormatting.GREEN : ChatFormatting.GRAY), true);
        return 1;
    }

    private static int deferContentsStatus(CommandSourceStack source) {
        source.sendSuccess(() -> Component.literal(
            "[DungeonTrain] Contents on the next tick "
                + (games.brennan.dungeontrain.train.PendingContentsFill.enabled() ? "ON" : "OFF")), false);
        return 1;
    }

    private static int setTrackside(CommandSourceStack source, boolean on) {
        TracksideColliderFilter.ENABLED = on;
        int sections = TracksideColliderFilter.reupload(source.getServer().overworld());
        source.sendSuccess(() -> Component.literal(
            "[DungeonTrain] Trackside filter " + (on ? "ON" : "OFF") + " — " + sections + " section(s) uploaded again"
        ).withStyle(on ? ChatFormatting.GREEN : ChatFormatting.GRAY), true);
        return 1;
    }

    private static int tracksideStatus(CommandSourceStack source) {
        source.sendSuccess(() -> Component.literal(
            "[DungeonTrain] Trackside filter " + (TracksideColliderFilter.ENABLED ? "ON" : "OFF")), false);
        return 1;
    }

    private static int setTickTimers(CommandSourceStack source, boolean on) {
        TickPhaseClock.ENABLED = on;
        source.sendSuccess(() -> Component.literal(
            "[DungeonTrain] Tick timers " + (on ? "ON" : "OFF — [mspt] phase fields read 0 from the next tick")
        ).withStyle(on ? ChatFormatting.GREEN : ChatFormatting.GRAY), true);
        return 1;
    }

    private static int setSealedSpawns(CommandSourceStack source, boolean on) {
        games.brennan.dungeontrain.spawn.SealedSpawnStarts.ENABLED = on;
        source.sendSuccess(() -> Component.literal(
            "[DungeonTrain] Skipping spawn tries under the bedrock " + (on ? "ON" : "OFF")), true);
        return 1;
    }

    private static int setBandSpawnGate(CommandSourceStack source, boolean on) {
        games.brennan.dungeontrain.event.BandSpawnListGate.ENABLED = on;
        source.sendSuccess(() -> Component.literal(
            "[DungeonTrain] Refusing band spawns at the spawn list " + (on ? "ON" : "OFF")), true);
        return 1;
    }

    /** {@code all}: the {@code [mspt.phases]} line every window, so a healthy ride can be measured; {@code slow}: the default. */
    private static int logEveryWindow(CommandSourceStack source, boolean all) {
        TickPhaseClock.LOG_EVERY_WINDOW = all;
        source.sendSuccess(() -> Component.literal(
            "[DungeonTrain] Tick phase split logged for " + (all ? "every window" : "slow windows only")), true);
        return 1;
    }

    private static int stallServerThread(CommandSourceStack source, int ms) {
        if (!games.brennan.dungeontrain.DungeonTrain.isDevBuild()) {
            source.sendFailure(Component.literal("[DungeonTrain] Stalling the server thread is dev builds only"));
            return 0;
        }
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        source.sendSuccess(() -> Component.literal("[DungeonTrain] Server thread slept " + ms + " ms"), true);
        return 1;
    }

    private static int setSubstepTuner(CommandSourceStack source, boolean on) {
        PhysicsSubstepTuner.ENABLED = on;
        source.sendSuccess(() -> Component.literal(
            "[DungeonTrain] Substep-tuner " + (on ? "ON" : "OFF — Sable baseline substeps restored next reconcile")
        ).withStyle(on ? ChatFormatting.GREEN : ChatFormatting.GRAY), true);
        return 1;
    }

    private static int substepTunerStatus(CommandSourceStack source) {
        source.sendSuccess(() -> Component.literal(String.format(
            "[DungeonTrain] Substep-tuner %s — residents=%d physMs=%.1f substeps=%d reason=%s landing=%.1fs (live overworld=%d)",
            PhysicsSubstepTuner.ENABLED ? "ON" : "OFF",
            PhysicsSubstepTuner.lastResidents(), PhysicsSubstepTuner.lastPhysMs(),
            PhysicsSubstepTuner.lastSubsteps(), PhysicsSubstepTuner.lastReason().name().toLowerCase(java.util.Locale.ROOT),
            PhysicsSubstepTuner.landingTicks(source.getServer().overworld()) / 20.0,
            PhysicsSubstepTuner.currentSubsteps(source.getServer().overworld()))), false);
        return 1;
    }

    private static int setContentsDespawn(CommandSourceStack source, boolean on) {
        ContentsDespawnController.ENABLED = on;
        source.sendSuccess(() -> Component.literal(
            "[DungeonTrain] Contents-despawn " + (on ? "ON" : "OFF — all held contents restored next tick")
        ).withStyle(on ? ChatFormatting.GREEN : ChatFormatting.GRAY), true);
        return 1;
    }

    private static int contentsDespawnStatus(CommandSourceStack source) {
        source.sendSuccess(() -> Component.literal(String.format(
            "[DungeonTrain] Contents-despawn %s — groups=%d away=%d snapshotted=%d entitiesHeld=%d writeBacklog=%b",
            ContentsDespawnController.ENABLED ? "ON" : "OFF",
            ContentsDespawnController.lastGroups(), ContentsDespawnController.lastAway(),
            ContentsDespawnController.lastSnapshotted(), ContentsDespawnController.lastEntitiesHeld(),
            games.brennan.dungeontrain.train.ContentsSnapshotStore.hasBacklog())), false);
        return 1;
    }

    private static int setSnapshotDisk(CommandSourceStack source, int delayMs, boolean fail) {
        if (!games.brennan.dungeontrain.DungeonTrain.isDevBuild()) {
            source.sendFailure(Component.literal("[DungeonTrain] Snapshot disk faking is dev builds only"));
            return 0;
        }
        games.brennan.dungeontrain.train.ContentsSnapshotStore.setDevDisk(delayMs, fail);
        source.sendSuccess(() -> Component.literal(String.format(
            "[DungeonTrain] Contents-despawn snapshot disk: delay=%d ms fail=%b", delayMs, fail)), true);
        return 1;
    }

    private static int setMirrorDrainLegacy(CommandSourceStack source, boolean legacy) {
        games.brennan.dungeontrain.event.TrainTickEvents.mirrorDrainLegacy = legacy;
        source.sendSuccess(() -> Component.literal(
            "[DungeonTrain] Upside-down mirror drain: " + (legacy
                ? "LEGACY (pre-fix — re-scans full pending set every tick; watch [ud-drain] ms=)"
                : "READY (fix — drains only neighbour-complete chunks)")
        ).withStyle(legacy ? ChatFormatting.YELLOW : ChatFormatting.GREEN), true);
        return 1;
    }

    private static int mirrorDrainStatus(CommandSourceStack source) {
        source.sendSuccess(() -> Component.literal("[DungeonTrain] Upside-down mirror drain: "
            + (games.brennan.dungeontrain.event.TrainTickEvents.mirrorDrainLegacy ? "LEGACY" : "READY (fix)")), false);
        return 1;
    }

    private static int setGenTiming(CommandSourceStack source, boolean on) {
        GenProfiler.setEnabled(on);
        source.sendSuccess(() -> Component.literal(
            "[DungeonTrain] Gen-timing profiler " + (on
                ? "ON — grep [gen.timing] in latest.log while riding forward"
                : "OFF")
        ).withStyle(on ? ChatFormatting.GREEN : ChatFormatting.GRAY), true);
        return 1;
    }

    private static int setBandEarlyOuts(CommandSourceStack source, boolean on) {
        games.brennan.dungeontrain.worldgen.BandEarlyOuts.ENABLED = on;
        source.sendSuccess(() -> Component.literal(
            "[DungeonTrain] Worldgen band early-outs " + (on
                ? "ON (optimised skip paths)"
                : "OFF (pre-change baseline paths — A/B mode)")
        ).withStyle(on ? ChatFormatting.GREEN : ChatFormatting.GOLD), true);
        return 1;
    }

    private static int setLodLite(CommandSourceStack source, LodGeneration.Mode mode) {
        LodGeneration.MODE = mode;
        source.sendSuccess(() -> Component.literal(
            "[DungeonTrain] LOD-lite Nether-core decoration: " + describeLodLite(mode)
        ).withStyle(mode == LodGeneration.Mode.FORCE_OFF ? ChatFormatting.GOLD : ChatFormatting.GREEN), true);
        return 1;
    }

    private static int lodLiteStatus(CommandSourceStack source) {
        LodGeneration.Mode mode = LodGeneration.MODE;
        boolean configOn = games.brennan.dungeontrain.config.DungeonTrainCommonConfig.isDistantLodLiteDecoration();
        source.sendSuccess(() -> Component.literal(
            "[DungeonTrain] LOD-lite Nether-core decoration: " + describeLodLite(mode)
                + " (config distantLodLiteDecoration=" + configOn + "); DH pause-hold: "
                + games.brennan.dungeontrain.worldgen.LodGenerationHold.describe(System.currentTimeMillis())
        ).withStyle(configOn && mode != LodGeneration.Mode.FORCE_OFF ? ChatFormatting.GREEN : ChatFormatting.GOLD), false);
        return 1;
    }

    private static String describeLodLite(LodGeneration.Mode mode) {
        return switch (mode) {
            case AUTO -> "AUTO (lite only on DH-World Gen threads)";
            case FORCE_ON -> "FORCE (lite on every worldgen thread — A/B mode)";
            case FORCE_OFF -> "OFF (full decoration everywhere — baseline)";
        };
    }

    private static int bandEarlyOutsStatus(CommandSourceStack source) {
        boolean on = games.brennan.dungeontrain.worldgen.BandEarlyOuts.ENABLED;
        source.sendSuccess(() -> Component.literal(
            "[DungeonTrain] Worldgen band early-outs " + (on ? "ON" : "OFF")
        ).withStyle(on ? ChatFormatting.GREEN : ChatFormatting.GOLD), false);
        return 1;
    }

    private static int setPostProcessFluid(CommandSourceStack source, boolean on) {
        games.brennan.dungeontrain.world.InertFluidSource.enabled = on;
        source.sendSuccess(() -> Component.literal(
            "[DungeonTrain] Post-process inert fluid skip " + (on
                ? "ON (inert source ticks skipped)"
                : "OFF (vanilla: every mark ticked, A/B mode)")
        ).withStyle(on ? ChatFormatting.GREEN : ChatFormatting.GOLD), true);
        return 1;
    }

    private static int postProcessFluidStatus(CommandSourceStack source) {
        boolean on = games.brennan.dungeontrain.world.InertFluidSource.enabled;
        long skipped = games.brennan.dungeontrain.world.InertFluidSource.SKIPPED.get();
        long ticked = games.brennan.dungeontrain.world.InertFluidSource.TICKED.get();
        String line = "[DungeonTrain] Post-process inert fluid skip " + (on ? "ON" : "OFF")
            + " skipped=" + skipped + " ticked=" + ticked;
        LOGGER.info(line);
        source.sendSuccess(() -> Component.literal(line)
            .withStyle(on ? ChatFormatting.GREEN : ChatFormatting.GOLD), false);
        return 1;
    }

    private static int setBiomeMemo(CommandSourceStack source, boolean on) {
        games.brennan.dungeontrain.worldgen.density.ColumnBiomePlan.ENABLED = on;
        source.sendSuccess(() -> Component.literal(
            "[DungeonTrain] Biome-source column memo " + (on
                ? "ON (per-column decisions memoised)"
                : "OFF (pre-change per-quart path — A/B mode)")
        ).withStyle(on ? ChatFormatting.GREEN : ChatFormatting.GOLD), true);
        return 1;
    }

    private static int biomeMemoStatus(CommandSourceStack source) {
        boolean on = games.brennan.dungeontrain.worldgen.density.ColumnBiomePlan.ENABLED;
        source.sendSuccess(() -> Component.literal(
            "[DungeonTrain] Biome-source column memo " + (on ? "ON" : "OFF")
        ).withStyle(on ? ChatFormatting.GREEN : ChatFormatting.GOLD), false);
        return 1;
    }

    private static int setDiskMemo(CommandSourceStack source, games.brennan.dungeontrain.worldgen.DiskTestMemo.Mode mode) {
        games.brennan.dungeontrain.worldgen.DiskTestMemo.mode = mode;
        boolean off = mode == games.brennan.dungeontrain.worldgen.DiskTestMemo.Mode.OFF;
        source.sendSuccess(() -> Component.literal(
            "[DungeonTrain] Disk test memo " + mode + (off ? " (vanilla path, A/B mode)" : "")
        ).withStyle(off ? ChatFormatting.GOLD : ChatFormatting.GREEN), true);
        return 1;
    }

    private static int setLevelDataWriter(CommandSourceStack source, boolean on) {
        games.brennan.dungeontrain.world.LevelDataWriter.setEnabled(on);
        source.sendSuccess(() -> Component.literal("[DungeonTrain] level.dat background writer " + (on ? "on" : "off")), true);
        return 1;
    }

    private static int setChunkSavePacer(CommandSourceStack source, boolean on) {
        games.brennan.dungeontrain.world.ChunkSavePacer.setEnabled(on);
        source.sendSuccess(() -> Component.literal("[DungeonTrain] Chunk save pacer " + (on ? "on" : "off")), true);
        return 1;
    }

    private static int chunkSavesStatus(CommandSourceStack source) {
        long dropped = games.brennan.dungeontrain.worldgen.UntouchedChunkSaves.dropped();
        long kept = games.brennan.dungeontrain.worldgen.UntouchedChunkSaves.kept();
        int rooms = games.brennan.dungeontrain.portal.PortalRoomSaveHold.heldChunks();
        long judged = games.brennan.dungeontrain.worldgen.UntouchedChunkSaves.judged();
        long cacheHits = games.brennan.dungeontrain.worldgen.UntouchedChunkSaves.terrainCacheHits();
        long cacheMisses = games.brennan.dungeontrain.worldgen.UntouchedChunkSaves.terrainCacheMisses();
        boolean off = !games.brennan.dungeontrain.config.DungeonTrainCommonConfig.isDropUntouchedWorldGen();
        source.sendSuccess(() -> Component.literal(
            "[DungeonTrain] Chunk saves: dropped=" + dropped + " chunks, kept=" + kept + " saves, roomChunks=" + rooms + " held, judged="
                + judged + " saves, terrain cached=" + cacheHits + " worked out=" + cacheMisses
                + (off ? " (dropUntouchedWorldGen is off: nothing is dropped)" : "")
                + "; " + games.brennan.dungeontrain.world.AutosaveStats.summary()
        ), false);
        return 1;
    }

    private static int touchChunk(CommandSourceStack source) {
        net.minecraft.core.BlockPos pos = net.minecraft.core.BlockPos.containing(source.getPosition());
        games.brennan.dungeontrain.world.TouchedChunks.mark(source.getLevel(), pos);
        source.sendSuccess(() -> Component.literal(
            "[DungeonTrain] Chunk " + new net.minecraft.world.level.ChunkPos(pos) + " marked as changed: it is always saved"
        ), false);
        return 1;
    }

    private static int diskMemoStatus(CommandSourceStack source) {
        String counters = games.brennan.dungeontrain.worldgen.DiskTestMemo.drainCounters();
        source.sendSuccess(() -> Component.literal(
            "[DungeonTrain] Disk test memo " + games.brennan.dungeontrain.worldgen.DiskTestMemo.mode + " " + counters
        ), false);
        return 1;
    }

    private static int setLostCityMemo(CommandSourceStack source, boolean on) {
        games.brennan.dungeontrain.worldgen.LostCityChunkVeto.ENABLED = on;
        source.sendSuccess(() -> Component.literal(
            "[DungeonTrain] Lost City veto chunk memo " + (on
                ? "ON (one verdict per chunk)"
                : "OFF (pre-change per-call path — A/B mode)")
        ).withStyle(on ? ChatFormatting.GREEN : ChatFormatting.GOLD), true);
        return 1;
    }

    private static int lostCityMemoStatus(CommandSourceStack source) {
        boolean on = games.brennan.dungeontrain.worldgen.LostCityChunkVeto.ENABLED;
        source.sendSuccess(() -> Component.literal(
            "[DungeonTrain] Lost City veto chunk memo " + (on ? "ON" : "OFF")
        ).withStyle(on ? ChatFormatting.GREEN : ChatFormatting.GOLD), false);
        return 1;
    }

    private static int genTimingStatus(CommandSourceStack source) {
        source.sendSuccess(() -> Component.literal(
            "[DungeonTrain] Gen-timing profiler " + (GenProfiler.enabled() ? "ON" : "OFF")
        ).withStyle(GenProfiler.enabled() ? ChatFormatting.GREEN : ChatFormatting.GRAY), false);
        return 1;
    }

    private static int setAllWireframes(CommandSourceStack source, boolean enabled) {
        DebugFlags.setAllWireframes(source.getServer(), enabled);
        source.sendSuccess(() -> Component.literal(
            "[DungeonTrain] Wireframes (all) " + (enabled ? "ON" : "OFF")
        ).withStyle(enabled ? ChatFormatting.GREEN : ChatFormatting.GRAY), true);
        return 1;
    }

    private static int setGapCubes(CommandSourceStack source, boolean enabled) {
        DebugFlags.setGapCubes(source.getServer(), enabled);
        source.sendSuccess(() -> Component.literal(
            "[DungeonTrain] Wireframe gap-cubes " + (enabled ? "ON" : "OFF")
        ).withStyle(enabled ? ChatFormatting.GREEN : ChatFormatting.GRAY), true);
        return 1;
    }

    private static int setGapLine(CommandSourceStack source, boolean enabled) {
        DebugFlags.setGapLine(source.getServer(), enabled);
        source.sendSuccess(() -> Component.literal(
            "[DungeonTrain] Wireframe gap-line " + (enabled ? "ON" : "OFF")
        ).withStyle(enabled ? ChatFormatting.GREEN : ChatFormatting.GRAY), true);
        return 1;
    }

    private static int setNextSpawn(CommandSourceStack source, boolean enabled) {
        DebugFlags.setNextSpawn(source.getServer(), enabled);
        source.sendSuccess(() -> Component.literal(
            "[DungeonTrain] Wireframe next-spawn " + (enabled ? "ON" : "OFF")
        ).withStyle(enabled ? ChatFormatting.GREEN : ChatFormatting.GRAY), true);
        return 1;
    }

    private static int setCollision(CommandSourceStack source, boolean enabled) {
        DebugFlags.setCollision(source.getServer(), enabled);
        source.sendSuccess(() -> Component.literal(
            "[DungeonTrain] Wireframe collision " + (enabled ? "ON" : "OFF")
        ).withStyle(enabled ? ChatFormatting.GREEN : ChatFormatting.GRAY), true);
        return 1;
    }

    private static int setHudDistance(CommandSourceStack source, boolean enabled) {
        DebugFlags.setHudDistance(source.getServer(), enabled);
        source.sendSuccess(() -> Component.literal(
            "[DungeonTrain] Wireframe hud-distance " + (enabled ? "ON" : "OFF")
        ).withStyle(enabled ? ChatFormatting.GREEN : ChatFormatting.GRAY), true);
        return 1;
    }

    private static int setSpawnMode(CommandSourceStack source, boolean manual) {
        DebugFlags.setManualSpawnMode(source.getServer(), manual);
        source.sendSuccess(() -> Component.literal(
            "[DungeonTrain] Spawn mode: " + (manual ? "MANUAL (press J)" : "AUTO")
        ).withStyle(manual ? ChatFormatting.YELLOW : ChatFormatting.GREEN), true);
        return 1;
    }

    private static int setAllChatLogs(CommandSourceStack source, boolean enabled) {
        DebugFlags.setAllChatLogs(source.getServer(), enabled);
        source.sendSuccess(() -> Component.literal(
            "[DungeonTrain] Chat-logs (all) " + (enabled ? "ON" : "OFF")
        ).withStyle(enabled ? ChatFormatting.GREEN : ChatFormatting.GRAY), true);
        return 1;
    }

    private static int setChatTrainSpawn(CommandSourceStack source, boolean enabled) {
        DebugFlags.setChatTrainSpawn(source.getServer(), enabled);
        source.sendSuccess(() -> Component.literal(
            "[DungeonTrain] Chat-log train-spawn " + (enabled ? "ON" : "OFF")
        ).withStyle(enabled ? ChatFormatting.GREEN : ChatFormatting.GRAY), true);
        return 1;
    }

    private static int setChatCollision(CommandSourceStack source, boolean enabled) {
        DebugFlags.setChatCollision(source.getServer(), enabled);
        source.sendSuccess(() -> Component.literal(
            "[DungeonTrain] Chat-log collision " + (enabled ? "ON" : "OFF")
        ).withStyle(enabled ? ChatFormatting.GREEN : ChatFormatting.GRAY), true);
        return 1;
    }

    private static int setChatStallTrain(CommandSourceStack source, boolean enabled) {
        DebugFlags.setChatStallTrain(source.getServer(), enabled);
        source.sendSuccess(() -> Component.literal(
            "[DungeonTrain] Chat-log stall " + (enabled ? "ON" : "OFF")
        ).withStyle(enabled ? ChatFormatting.GREEN : ChatFormatting.GRAY), true);
        return 1;
    }

    private static int setLogContentsEntities(CommandSourceStack source, boolean enabled) {
        DebugFlags.setLogContentsEntities(source.getServer(), enabled);
        source.sendSuccess(() -> Component.literal(
            "[DungeonTrain] Contents-entity logging " + (enabled ? "ON" : "OFF")
        ).withStyle(enabled ? ChatFormatting.GREEN : ChatFormatting.GRAY), true);
        return 1;
    }

    private static int setLogLootRolls(CommandSourceStack source, boolean enabled) {
        DebugFlags.setLogLootRolls(source.getServer(), enabled);
        source.sendSuccess(() -> Component.literal(
            "[DungeonTrain] Loot-roll logging " + (enabled ? "ON" : "OFF")
        ).withStyle(enabled ? ChatFormatting.GREEN : ChatFormatting.GRAY), true);
        return 1;
    }

    private static int setSeamGapTrace(CommandSourceStack source, boolean enabled) {
        games.brennan.dungeontrain.train.TrainCarriageAppender.setSeamGapTraceEnabled(enabled);
        LOGGER.info("[DungeonTrain] seamgap-trace diagnostic {}", enabled ? "ENABLED" : "DISABLED");
        source.sendSuccess(() -> Component.literal(
            "[DungeonTrain] Seam-gap trace " + (enabled ? "ON" : "OFF")
                + (enabled ? " — grep [seamgap]/[bwd-place]/[anchor-div]/[capture-lag] in latest.log" : "")
        ).withStyle(enabled ? ChatFormatting.GREEN : ChatFormatting.GRAY), true);
        return 1;
    }

    private static int setPuppetTrace(CommandSourceStack source, boolean enabled) {
        games.brennan.dungeontrain.portal.PortalPuppetTrace.setEnabled(enabled);
        LOGGER.info("[DungeonTrain] puppet-trace diagnostic {}", enabled ? "ENABLED" : "DISABLED");
        source.sendSuccess(() -> Component.literal(
            "[DungeonTrain] Portal puppet trace " + (enabled ? "ON" : "OFF")
                + (enabled ? " — grep [puppet] in latest.log" : "")
        ).withStyle(enabled ? ChatFormatting.GREEN : ChatFormatting.GRAY), true);
        return 1;
    }

    private static int setTrainsTrace(CommandSourceStack source, boolean enabled) {
        games.brennan.dungeontrain.train.Trains.setTrainsTraceEnabled(enabled);
        LOGGER.info("[DungeonTrain] trains-trace diagnostic {}", enabled ? "ENABLED" : "DISABLED");
        source.sendSuccess(() -> Component.literal(
            "[DungeonTrain] Trains roster trace " + (enabled ? "ON" : "OFF")
                + (enabled ? " — grep [trains] in latest.log" : "")
        ).withStyle(enabled ? ChatFormatting.GREEN : ChatFormatting.GRAY), true);
        return 1;
    }

    private static int setDupeGuard(CommandSourceStack source, boolean enabled) {
        games.brennan.dungeontrain.train.TrainCarriageAppender.setDupeGuardDeleteEnabled(enabled);
        LOGGER.info("[DungeonTrain] duplicate-anchor guard deletion {}", enabled ? "ENABLED" : "DISABLED");
        source.sendSuccess(() -> Component.literal(
            "[DungeonTrain] Duplicate-anchor guard deletion " + (enabled ? "ON" : "OFF")
                + " — detection and [dupe] logging stay on either way"
        ).withStyle(enabled ? ChatFormatting.GREEN : ChatFormatting.GRAY), true);
        return 1;
    }

    private static int dupeGuardStatus(CommandSourceStack source) {
        int[] c = games.brennan.dungeontrain.train.TrainCarriageAppender.dupeGuardCounters();
        boolean deleting = games.brennan.dungeontrain.train.TrainCarriageAppender.isDupeGuardDeleteEnabled();
        boolean indexOn = games.brennan.dungeontrain.ship.sable.SableHoldingIndex.isEnabled();
        String line = "[DungeonTrain] dupe-guard: deletion=" + (deleting ? "ON" : "OFF")
            + " observed=" + c[0] + " deleted=" + c[1] + " ambiguous=" + c[2]
            + " | holding index: " + (indexOn ? "on" : "DISABLED")
            + " held=" + games.brennan.dungeontrain.ship.sable.SableHoldingIndex.size()
            + " filed=" + games.brennan.dungeontrain.ship.sable.SableHoldingIndex.filedCount()
            + " gaveUp=" + games.brennan.dungeontrain.ship.sable.SableHoldingIndex.gaveUpCount()
            + " | leftover groups deleted=" + games.brennan.dungeontrain.ship.sable.DriverlessCarriageReaper.reapedCount();
        LOGGER.info(line);
        source.sendSuccess(() -> Component.literal(line)
            .withStyle(c[0] == 0 ? ChatFormatting.GREEN : ChatFormatting.YELLOW), false);
        return 1;
    }

    private static int runStagePlaceholderScan(CommandSourceStack source) {
        ServerLevel level = source.getLevel();
        int leaked = 0;
        int carriages = 0;
        java.util.Map<String, Integer> tally = new java.util.HashMap<>();
        for (java.util.List<games.brennan.dungeontrain.train.Trains.Carriage> train
                : games.brennan.dungeontrain.train.Trains.byTrainId(level).values()) {
            for (games.brennan.dungeontrain.train.Trains.Carriage c : train) {
                CarriageDims dims = c.provider().dims();
                BlockPos o = c.provider().getShipyardOrigin();
                int here = 0;
                for (int x = 0; x < dims.length(); x++) {
                    for (int y = 0; y < dims.height(); y++) {
                        for (int z = 0; z < dims.width(); z++) {
                            BlockState s = level.getBlockState(o.offset(x, y, z));
                            if (s.isAir()) continue;
                            String id = net.minecraft.core.registries.BuiltInRegistries.BLOCK
                                .getKey(s.getBlock()).toString();
                            tally.merge(id, 1, Integer::sum);
                            if (games.brennan.dungeontrain.block.stage.StagePlaceholderBlocks.isPlaceholder(s)) here++;
                        }
                    }
                }
                if (here > 0) {
                    final int fHere = here;
                    final int pIdx = c.provider().getPIdx();
                    source.sendSuccess(() -> Component.literal("pIdx " + pIdx + ": " + fHere
                        + " placeholder block(s) LEAKED").withStyle(ChatFormatting.RED), false);
                }
                leaked += here;
                carriages++;
            }
        }
        java.util.List<java.util.Map.Entry<String, Integer>> top = new java.util.ArrayList<>(tally.entrySet());
        top.sort((a, b) -> b.getValue() - a.getValue());
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < Math.min(8, top.size()); i++) {
            sb.append(top.get(i).getKey()).append('=').append(top.get(i).getValue()).append(' ');
        }
        final int fLeaked = leaked;
        final int fCarriages = carriages;
        final String fTop = sb.toString().trim();
        source.sendSuccess(() -> Component.literal("Stage placeholders: " + fLeaked + " leaked across "
            + fCarriages + " carriage(s). Top blocks: " + fTop)
            .withStyle(fLeaked == 0 ? ChatFormatting.GREEN : ChatFormatting.RED), false);
        LOGGER.info("[DungeonTrain] Stage placeholder scan: {} leaked across {} carriage(s); top {}",
            leaked, carriages, fTop);
        return leaked == 0 ? 1 : 0;
    }

    /** Count {@code trackstage_*} blocks in the loaded chunks within {@code radius} chunks of the caller. */
    private static int runTrackStagePlaceholderScan(CommandSourceStack source, int radius) {
        ServerLevel level = source.getLevel();
        net.minecraft.world.level.ChunkPos centre = new net.minecraft.world.level.ChunkPos(
            BlockPos.containing(source.getPosition()));
        java.util.function.Predicate<BlockState> isTrackStage =
            games.brennan.dungeontrain.block.stage.TrackStagePlaceholderBlocks::isPlaceholder;
        int found = 0;
        int chunks = 0;
        BlockPos first = null;
        for (int cx = centre.x - radius; cx <= centre.x + radius; cx++) {
            for (int cz = centre.z - radius; cz <= centre.z + radius; cz++) {
                net.minecraft.world.level.chunk.LevelChunk chunk = level.getChunkSource().getChunkNow(cx, cz);
                if (chunk == null) continue;
                chunks++;
                net.minecraft.world.level.chunk.LevelChunkSection[] sections = chunk.getSections();
                for (int i = 0; i < sections.length; i++) {
                    net.minecraft.world.level.chunk.LevelChunkSection sec = sections[i];
                    if (sec.hasOnlyAir() || !sec.maybeHas(isTrackStage)) continue;
                    int baseY = net.minecraft.core.SectionPos.sectionToBlockCoord(chunk.getSectionYFromSectionIndex(i));
                    for (int x = 0; x < 16; x++) {
                        for (int y = 0; y < 16; y++) {
                            for (int z = 0; z < 16; z++) {
                                if (!isTrackStage.test(sec.getBlockState(x, y, z))) continue;
                                found++;
                                if (first == null) first = new BlockPos(cx * 16 + x, baseY + y, cz * 16 + z);
                            }
                        }
                    }
                }
            }
        }
        final int fFound = found;
        final int fChunks = chunks;
        final String where = first == null ? "" : " First at " + first.toShortString() + ".";
        source.sendSuccess(() -> Component.literal("Track Stage placeholders: " + fFound + " in " + fChunks
            + " loaded chunk(s)." + where)
            .withStyle(fFound == 0 ? ChatFormatting.GREEN : ChatFormatting.RED), false);
        LOGGER.info("[DungeonTrain] Track stage placeholder scan: {} in {} chunk(s){}", found, chunks, where);
        return found == 0 ? 1 : 0;
    }

    /** See {@link games.brennan.dungeontrain.compat.TradeValuesCatalogDump}. Gated like the bridge. */
    private static int dumpTradeValues(CommandSourceStack source) {
        if (!net.neoforged.fml.ModList.get().isLoaded("tradeeverything")) {
            source.sendFailure(Component.literal("Trade Everything is not loaded."));
            return 0;
        }
        String version = net.neoforged.fml.ModList.get().getModContainerById("dungeontrain")
            .map(c -> c.getModInfo().getVersion().toString()).orElse("dev");
        try {
            java.nio.file.Path out = games.brennan.dungeontrain.compat.TradeValuesCatalogDump.dump(source.getServer(), version);
            source.sendSuccess(() -> Component.literal("Wrote " + out.toAbsolutePath()), false);
            return 1;
        } catch (Throwable t) {
            LOGGER.warn("[trade-values] dump failed", t);
            source.sendFailure(Component.literal("Dump failed: " + t));
            return 0;
        }
    }

    private static int runScan(CommandSourceStack source) {
        ServerLevel level = source.getLevel();
        int totalStrays = 0;
        int carriagesScanned = 0;

        // Per-carriage architecture: each carriage is its own sub-level
        // with its own shipyardOrigin. Scan each one individually for
        // sliver candidates outside its canonical footprint.
        java.util.Map<java.util.UUID, java.util.List<games.brennan.dungeontrain.train.Trains.Carriage>> trainsById =
            games.brennan.dungeontrain.train.Trains.byTrainId(level);

        for (java.util.Map.Entry<java.util.UUID, java.util.List<games.brennan.dungeontrain.train.Trains.Carriage>> entry : trainsById.entrySet()) {
            java.util.UUID trainId = entry.getKey();
            java.util.List<games.brennan.dungeontrain.train.Trains.Carriage> train = entry.getValue();
            int trainStrays = 0;
            for (games.brennan.dungeontrain.train.Trains.Carriage c : train) {
                CarriageDims dims = c.provider().dims();
                BlockPos carriageOrigin = c.provider().getShipyardOrigin();
                int strays = CarriageDebug.scanForStrays(level, carriageOrigin,
                    "debug-cmd shipId=" + c.ship().id() + " trainId=" + trainId + " pIdx=" + c.provider().getPIdx(),
                    dims);
                trainStrays += strays;
                carriagesScanned++;
            }
            final int fTrainStrays = trainStrays;
            final java.util.UUID fTrainId = trainId;
            final int fCarriageCount = train.size();
            source.sendSuccess(() -> Component.literal(
                "Train " + fTrainId + " — " + fTrainStrays + " stray(s) across "
                    + fCarriageCount + " carriage(s)"
            ), false);
            totalStrays += trainStrays;
        }

        if (carriagesScanned == 0) {
            source.sendFailure(Component.literal("No Dungeon Train carriages loaded in this level."));
            return 0;
        }
        final int fTotal = totalStrays;
        final int fTrains = trainsById.size();
        final int fCarriages = carriagesScanned;
        source.sendSuccess(() -> Component.literal(
            "Debug scan complete: " + fTotal + " total stray(s) across "
                + fCarriages + " carriage(s) in " + fTrains + " train(s). "
                + "See server log for offsets."
        ).withStyle(fTotal == 0 ? ChatFormatting.GREEN : ChatFormatting.YELLOW), false);
        LOGGER.info("[DungeonTrain][DEBUG] /dungeontrain debug scan: {} strays across {} carriage(s) in {} train(s)",
            totalStrays, carriagesScanned, trainsById.size());
        return 1;
    }

    /**
     * Probe entry point — see {@code plans/wild-leaping-taco.md} (Gate A).
     *
     * <p>Spawns two single-carriage Sable sub-levels side by side along +X at
     * the player's current world position, both attached to the kinematic
     * driver with identical {@code velocity} (0 = static probe; positive =
     * moving probe). Both providers get {@code appenderDisabled = true} so
     * the rolling appender does NOT extend the probe ships — they stay
     * exactly the size they were assembled at, which keeps the seam
     * geometry visible.</p>
     *
     * <p>The user walks across the seam between A and B and observes
     * Sable's player↔sub-level handoff. Outcome decides whether to commit
     * to the per-group sub-level refactor.</p>
     */
    /**
     * Iterate every loaded {@link ManagedShip} across all server levels, walk
     * each ship's world AABB block-by-block, and re-roll any BE whose state
     * matches the prefab's source block. Picks the current pool from
     * {@link LootPrefabStore} so menu-bumped fillMax / weight changes apply.
     *
     * <p>One-shot fix for already-spawned carriages whose contents were rolled
     * by an older code path or against an older pool. New rolls go through the
     * current {@link ContainerContentsRoller#roll} which respects fillMax and
     * the priority-cascade slot semantics.</p>
     */
    private static int runReroll(CommandSourceStack source, String prefabId) {
        Optional<LootPrefabStore.Data> loaded = LootPrefabStore.load(prefabId);
        if (loaded.isEmpty()) {
            source.sendFailure(Component.literal("Unknown loot prefab '" + prefabId + "'"));
            return 0;
        }
        ContainerContentsPool pool = loaded.get().pool();
        ResourceLocation sourceBlockId = loaded.get().sourceBlock();
        Block sourceBlock = BuiltInRegistries.BLOCK.get(sourceBlockId);
        if (pool.isEmpty()) {
            source.sendFailure(Component.literal("Prefab '" + prefabId + "' has an empty pool — nothing to roll"));
            return 0;
        }

        int touched = 0;
        int ships = 0;
        // Distinct salt per command invocation so re-rolling the same chest
        // twice produces fresh contents rather than re-deriving the prior
        // roll's items.
        //
        // SEED FRAME ONLY — see the diffIndex passed alongside it below. A nanoTime draw spans the
        // whole positive int range, and the collapsed-frame roll() overload would forward it as the
        // difficulty frame as well, asking DifficultyProgression.positionTier for the tier "a
        // billion carriages out" and rerolling every chest with AIS stats in the millions.
        int salt = (int) (System.nanoTime() & 0x7FFFFFFFL);

        MinecraftServer server = source.getServer();
        for (ServerLevel level : server.getAllLevels()) {
            long worldSeed = level.getSeed();
            // These are LIVE carriages, so unlike the editor-plot propagator each one has a real
            // position to scale against — reroll must reproduce the tier that carriage's loot was
            // rolled at, not flatten it. Resolved per ship up front; a block entity in a ship that
            // is not a train carriage has no position and falls back to the editor sentinel (tier 0).
            java.util.Map<ManagedShip, Integer> pIdxByShip = new java.util.HashMap<>();
            for (Trains.Carriage carriage : Trains.allCarriages(level)) {
                pIdxByShip.put(carriage.ship(), carriage.provider().getPIdx());
            }
            for (ManagedShip ship : Shipyards.of(level).findAll()) {
                ships++;
                // Sable stores each ship's blocks in a LevelPlot inside the
                // parent level (offset to a far chunk). worldAABB() returns
                // the rendered post-transform position, not the storage
                // coords — iterate the plot's loaded chunks instead so we
                // hit the real BE positions.
                if (!(ship instanceof SableManagedShip sableShip)) continue;
                ServerSubLevel subLevel = sableShip.subLevel();
                if (subLevel == null) continue;
                LevelPlot plot = subLevel.getPlot();
                int beInShip = 0;
                int matched = 0;
                for (PlotChunkHolder holder : plot.getLoadedChunks()) {
                    LevelChunk chunk = holder.getChunk();
                    if (chunk == null) continue;
                    for (Map.Entry<BlockPos, BlockEntity> entry : chunk.getBlockEntities().entrySet()) {
                        BlockPos pos = entry.getKey();
                        BlockEntity be = entry.getValue();
                        beInShip++;
                        BlockState state = be.getBlockState();
                        if (!state.is(sourceBlock)) continue;
                        matched++;
                        CompoundTag baseNbt = be.saveWithFullMetadata(level.registryAccess());
                        // Unknown ship → carriage 0 (tier 0). Never the editor sentinel, which is
                        // a compare-only marker and not a plausible position.
                        int diffIndex = pIdxByShip.getOrDefault(ship, 0);
                        CompoundTag rolled = ContainerContentsRoller.roll(
                            pool, state, pos, worldSeed, salt, diffIndex, baseNbt,
                            level.registryAccess(), level);
                        if (rolled == null) continue;
                        be.loadCustomOnly(rolled, level.registryAccess());
                        be.setChanged();
                        ChiseledBookshelfSync.syncIfNeeded(level, pos);
                        touched++;
                    }
                }
                LOGGER.info("[DT-reroll] ship subLevelId={} plot.getLoadedChunks={} beTotal={} matched={}",
                    ship.subLevelId(), plot.getLoadedChunks().size(), beInShip, matched);
            }
        }

        final int finalTouched = touched;
        final int finalShips = ships;
        source.sendSuccess(() -> Component.literal(
            "Re-rolled " + finalTouched + " " + sourceBlockId + " BE(s) across " + finalShips
                + " loaded ship(s) with prefab '" + prefabId + "'"
        ).withStyle(ChatFormatting.GREEN), true);
        LOGGER.info("[DungeonTrain] /debug reroll {}: touched={} ships={}", prefabId, touched, ships);
        return touched;
    }

    private static int runPair(CommandSourceStack source, double velocity) {
        ServerPlayer player;
        try {
            player = source.getPlayerOrException();
        } catch (Exception e) {
            source.sendFailure(Component.literal("This command must be run by a player."));
            return 0;
        }

        ServerLevel level = source.getLevel();
        Vec3 pp = player.position();
        // Spawn the carriage with its floor at the player's feet block. The
        // floor is at carriage.dy=0, so origin.y == player feet => player
        // visibly steps onto the carriage by 1 block.
        BlockPos shipAOrigin = BlockPos.containing(pp.x, pp.y, pp.z);
        CarriageDims dims = DungeonTrainWorldData.get(source.getServer().overworld()).dims();
        BlockPos shipBOrigin = shipAOrigin.offset(dims.length(), 0, 0);

        Vector3d vel = new Vector3d(velocity, 0.0, 0.0);

        LOGGER.info("[DungeonTrain][probe] /dt debug pair velocity={} dims={}x{}x{} player={} → shipA origin={} shipB origin={}",
            velocity, dims.length(), dims.height(), dims.width(), pp, shipAOrigin, shipBOrigin);

        try {
            // The probe spawns 2 separate single-carriage sub-levels — bypass
            // the production spawnTrain path (which would create a single
            // train with groupSize-many carriages) and call spawnGroup
            // directly with groupSize=1. Each ship gets its own trainId so
            // they're truly independent for the handoff test.
            TrainAssembler.deleteAllTrains(level);
            java.util.UUID trainIdA = java.util.UUID.randomUUID();
            java.util.UUID trainIdB = java.util.UUID.randomUUID();
            ManagedShip shipA = TrainAssembler.spawnGroup(level, shipAOrigin, vel, 0, 1, dims, trainIdA);
            ManagedShip shipB = TrainAssembler.spawnGroup(level, shipBOrigin, vel, 0, 1, dims, trainIdB);

            // Disable appender on both — the probe must stay exactly 1+1
            // carriages so the seam geometry remains observable.
            if (shipA.getKinematicDriver() instanceof TrainTransformProvider providerA) {
                providerA.setAppenderDisabled(true);
            }
            if (shipB.getKinematicDriver() instanceof TrainTransformProvider providerB) {
                providerB.setAppenderDisabled(true);
            }

            long shipAId = shipA.id();
            long shipBId = shipB.id();
            AABBdc aabbA = shipA.worldAABB();
            AABBdc aabbB = shipB.worldAABB();
            int seamWorldX = shipBOrigin.getX();

            LOGGER.info("[DungeonTrain][probe] shipA id={} aabb=[{}, {}, {} -> {}, {}, {}]",
                shipAId,
                String.format("%.2f", aabbA.minX()), String.format("%.2f", aabbA.minY()), String.format("%.2f", aabbA.minZ()),
                String.format("%.2f", aabbA.maxX()), String.format("%.2f", aabbA.maxY()), String.format("%.2f", aabbA.maxZ()));
            LOGGER.info("[DungeonTrain][probe] shipB id={} aabb=[{}, {}, {} -> {}, {}, {}]",
                shipBId,
                String.format("%.2f", aabbB.minX()), String.format("%.2f", aabbB.minY()), String.format("%.2f", aabbB.minZ()),
                String.format("%.2f", aabbB.maxX()), String.format("%.2f", aabbB.maxY()), String.format("%.2f", aabbB.maxZ()));
            LOGGER.info("[DungeonTrain][probe] seam world x={} — walk across this boundary to test handoff", seamWorldX);

            source.sendSuccess(() -> Component.literal(
                "Probe pair spawned: shipA=" + shipAId + " at " + shipAOrigin
                    + ", shipB=" + shipBId + " at " + shipBOrigin
                    + ", velocity=" + velocity + " m/s. "
                    + "Seam at world x=" + seamWorldX + ". Walk across and observe."
            ).withStyle(ChatFormatting.GREEN), true);
            return 1;
        } catch (Throwable t) {
            LOGGER.error("[DungeonTrain][probe] /dt debug pair failed", t);
            source.sendFailure(Component.literal(
                "pair probe failed: " + t.getClass().getSimpleName() + ": " + t.getMessage()
            ).withStyle(ChatFormatting.RED));
            return 0;
        }
    }
}
