package games.brennan.dungeontrain.client;

import games.brennan.dungeontrain.client.snapshot.NapRideSnapshots;
import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.client.builder.BuilderWorldCheck;
import games.brennan.dungeontrain.client.crash.CrashRunTracker;
import games.brennan.dungeontrain.config.ClientDisplayConfig;
import games.brennan.dungeontrain.config.DungeonTrainCommonConfig;
import games.brennan.dungeontrain.config.DungeonTrainConfig;
import games.brennan.dungeontrain.net.DeathStatsPacket;
import games.brennan.dungeontrain.player.PendingInventory;
import games.brennan.dungeontrain.ship.TrainSubLevelDrain;
import games.brennan.dungeontrain.client.tributeroom.TributeArrivalScreen;
import games.brennan.dungeontrain.client.worldgen.PendingStartingDimension;
import games.brennan.dungeontrain.client.worldgen.PendingWorldPreset;
import games.brennan.dungeontrain.world.DungeonTrainWorldData;
import games.brennan.dungeontrain.world.StartingDimension;
import games.brennan.dungeontrain.nap.NapGuests;
import games.brennan.dungeontrain.nap.party.NextPartyRun;
import games.brennan.dungeontrain.player.restart.PartyLives;
import games.brennan.dungeontrain.player.SharedRun;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.gui.screens.DeathScreen;
import net.minecraft.client.gui.screens.GenericMessageScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.worldselection.WorldOpenFlows;
import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.GameRules;
import games.brennan.dungeontrain.player.ImmediateRespawnMode;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.levelgen.WorldDimensions;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPreset;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.level.storage.LevelStorageSource;
import net.minecraft.world.level.storage.WorldData;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.network.registration.NetworkRegistry;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;

/**
 * Replaces the vanilla {@link DeathScreen} with {@link NarrativeDeathScreen} (by way of the
 * short {@link DeathMomentScreen}) —
 * the paginated "the Dungeon Train asks" recap — on Dungeon Train worlds. In
 * singleplayer, dying ends the run: the narrative screen offers "Board anew" (a
 * fresh world) and "Leave the line" (the title screen), with no respawn-in-place,
 * so hardcore worlds get the same treatment. When the {@code doImmediateRespawn}
 * game rule is on there is no screen to press a button on, so
 * {@link InstantRespawnReboard} takes the player straight to their tribute room, or,
 * where there are none, fires the same fresh-world reboard automatically —
 * except for a deliberately abandoned run, which it routes back to this screen.
 *
 * <p>This class also owns the world-transition plumbing the narrative screen
 * calls: {@link #launchWorld} creates a fresh save (carrying forward the current
 * world's vanilla + Dungeon Train settings via {@code PendingWorldChoices} and
 * {@link CarriedRules}; the new save always starts in the Overworld), and
 * {@link #goToTitleScreen} exits
 * to the title. Both run the Sable sub-level pre-drain so the integrated server
 * tears down cleanly (see {@link #preDrainTrainSubLevels}).</p>
 *
 * <p><b>LAN / dedicated servers get the screen too</b>, so a multiplayer player
 * sees the same recap, survey, ride photos and donation page a singleplayer one
 * does. What changes there is the run-ending control: a world we don't own can't
 * be recreated, so "Board anew" becomes vanilla's Respawn (see
 * {@code NarrativeDeathScreen.remote()}), and the delete-on-reboard toggle is
 * hidden. The swap is gated on the server actually running Dungeon Train — a
 * server without it never sends {@link DeathStatsPacket}, and a recap with no
 * run behind it is worse than the vanilla screen.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID, value = Dist.CLIENT)
public final class DeathScreenLayoutHandler {

    private static final Logger LOGGER = LogUtils.getLogger();

    /**
     * Name prefix stamped on every auto-generated run world. Doubles as part of
     * the safety gate for reboard deletion (see {@link #deletableLevelId}).
     */
    private static final String WORLD_NAME_PREFIX = "Dungeon Train ";

    private static final ResourceKey<WorldPreset> DT_OVERWORLD = preset("dungeon_train");
    private static final ResourceKey<WorldPreset> DT_OVERWORLD_COMPAT = preset("dungeon_train_compat");
    private static final ResourceKey<WorldPreset> DT_NETHER = preset("dungeon_train_nether");
    private static final ResourceKey<WorldPreset> DT_END = preset("dungeon_train_end");

    private DeathScreenLayoutHandler() {}

    /**
     * Swap the vanilla death screen for the narrative one as it opens. The new
     * screen is not a {@link DeathScreen}, so the re-fired {@code Opening} event
     * for it is a no-op — no recursion.
     */
    @SubscribeEvent
    public static void onScreenOpening(ScreenEvent.Opening event) {
        if (!(event.getNewScreen() instanceof DeathScreen)) return;
        if (!dungeonTrainWorld()) return;
        // Train Builder worlds keep the vanilla death screen. The narrative screen is about a
        // run — what you did, how far you got, boarding anew — and a build sandbox has no run
        // to narrate. This one guard covers everything downstream of the swap: the narrative
        // pages, the survey, mod recommendations, the support card, and reboard.
        if (BuilderWorldCheck.isBuilderWorld()) return;
        // Vanilla re-opens the death screen whenever a screen closes to nothing while the player is
        // dead. This death's scene has played: carry on to what follows it, never start it again.
        if (DeathMomentScreen.playedFor(Minecraft.getInstance().player)) {
            event.setNewScreen(DeathMomentScreen.resume());
            return;
        }
        // The run is over. Forget the crash-recovery record now rather than at logout, so a crash
        // while sitting on this screen doesn't offer to reload a world the player is dead in.
        CrashRunTracker.runEnded();
        // A brief death moment over the live world first; it readies the recap's photos off the
        // frame of death and then opens NarrativeDeathScreen itself — before vanilla removes the
        // dead player at death tick 20, which takes the train with it.
        event.setNewScreen(new DeathMomentScreen());
    }

    /**
     * Whether this death happened on a world Dungeon Train is running. Always true in
     * singleplayer (our own integrated server); on a remote server it asks whether the
     * connection negotiated DT's own channel, which is the client-side way to know the
     * server has the mod. Without that check a DT client joining any other server would
     * be handed a run recap the server never sent stats for.
     */
    static boolean dungeonTrainWorld() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.getSingleplayerServer() != null) return true;
        ClientPacketListener connection = mc.getConnection();
        return connection != null
                && NetworkRegistry.hasChannel(connection, DeathStatsPacket.TYPE.id());
    }

    public static void launchWorld(Screen lastScreen, boolean sameSeed) {
        launchWorld(lastScreen, sameSeed, false);
    }

    public static void launchWorld(Screen lastScreen, boolean sameSeed, boolean forceSurvival) {
        launchWorld(lastScreen, sameSeed, forceSurvival, true);
    }

    /**
     * @param ask whether the custom-content question may be put to the player. False for the
     *            automatic reboard ({@code InstantRespawnReboard}), which fires with nobody at a
     *            menu: there is no screen to return to if they back out, and the reboard cannot
     *            re-fire once scheduled. That path reuses the last answer instead.
     */
    public static void launchWorld(Screen lastScreen, boolean sameSeed, boolean forceSurvival,
                                   boolean ask) {
        if (!ask) {
            CustomContentGate.answerFromMemory();
            launchWorldNow(lastScreen, sameSeed, forceSurvival);
            return;
        }
        // Reboard is one of the two moments a run starts, so it is one of the two moments the
        // custom-content question gets asked — before the next world exists, while "run without my
        // changes" is still an answer that can be honoured. Nothing to ask → falls straight through.
        if (CustomContentGate.askFirst(lastScreen, () -> launchWorldNow(lastScreen, sameSeed, forceSurvival))) {
            return;
        }
        launchWorldNow(lastScreen, sameSeed, forceSurvival);
    }

    /**
     * The party starts again together ({@code player/restart/PartyRestart}): the guests have left and look for
     * {@code runId}. What could be asked was asked before they went, so nothing stops it here.
     */
    public static void launchPartyWorld(UUID runId, int port) {
        CustomContentGate.answerFromMemory();
        NextPartyRun.set(runId, port);
        launchWorldNow(new TitleScreen(), false, true, true);
    }

    /** The host was warned that friends are still alive here and closes the world on them for a new one. */
    public static void launchWorldClosingShared(Screen lastScreen, boolean sameSeed) {
        if (CustomContentGate.askFirst(lastScreen, () -> launchWorldNow(lastScreen, sameSeed, false, true))) return;
        launchWorldNow(lastScreen, sameSeed, false, true);
    }

    /**
     * Is the world this client is in the local player's to end: their own integrated server, with nobody
     * else on it ({@link SharedRun#endsWorld})? False on a remote server, and for a host while a guest is
     * on, who dies and respawns as the guest does. Every "new run" control asks this.
     */
    public static boolean ownsWorld() {
        Minecraft mc = Minecraft.getInstance();
        return SharedRun.endsWorld(mc.getSingleplayerServer(), mc.getGameProfile());
    }

    private static void launchWorldNow(Screen lastScreen, boolean sameSeed, boolean forceSurvival) {
        launchWorldNow(lastScreen, sameSeed, forceSurvival, false);
    }

    /** @param closesShared go ahead although others may be on this world: they, or the host, have been asked */
    private static void launchWorldNow(Screen lastScreen, boolean sameSeed, boolean forceSurvival, boolean closesShared) {
        Minecraft mc = Minecraft.getInstance();
        MinecraftServer server = mc.getSingleplayerServer();
        if (server == null) {
            LOGGER.warn("DeathScreenLayout: launchWorld called with no singleplayer server");
            return;
        }
        if (!closesShared && !ownsWorld()) {
            // The last line of defence: the callers already offer a host with guests a respawn instead.
            // A new world here would close the one the guests are playing in.
            LOGGER.warn("DeathScreenLayout: launchWorld refused, other players are on this world");
            if (mc.player != null && mc.player.isDeadOrDying()) {
                mc.player.respawn();
                mc.setScreen(null);
            }
            return;
        }

        WorldData worldData = server.getWorldData();

        StartingDimension startingDim = StartingDimension.OVERWORLD;
        ServerLevel overworld = server.overworld();
        if (overworld != null) {
            try {
                DungeonTrainWorldData dt = DungeonTrainWorldData.get(overworld);
                // "Board anew" from a perks test world boards another one; from any other world, not.
                games.brennan.dungeontrain.trainperks.PendingPerksTest.set(dt != null && dt.isPerksTest());
                if (dt != null && dt.dims() != null) {
                    PendingWorldChoices.set(
                            dt.getTrainY(),
                            dt.startsWithTrain(),
                            dt.dims(),
                            DungeonTrainConfig.getGenerationMode(),
                            DungeonTrainConfig.getGroupSize());
                }
            } catch (Exception e) {
                LOGGER.warn("DeathScreenLayout: failed to read DungeonTrainWorldData; new world will use mod defaults.", e);
            }
        }
        // Pin the starting dimension so WorldLifecycleEvents commits the
        // correct value into the new world's DungeonTrainWorldData on
        // ServerStartedEvent.
        PendingStartingDimension.set(startingDim);

        // The dying world's save is not worth keeping by default (new world per run): skip its
        // chunk save and delete the folder after teardown. Double-gated: the client toggle (trash
        // chip on the death screen) AND the auto-generated name prefix; a renamed or hand-made
        // world is never auto-deleted.
        String oldLevelId = deletableLevelId(server);
        // When the old world is being discarded the vanilla "Saving world" label would be a lie:
        // show one of the discard messages instead (picked at random per reboard).
        Component message = oldLevelId != null
                ? randomDiscardMessage() : Component.translatable("menu.savingLevel");

        // The server thread's part, queued in the order it must run and never waited for here:
        // the leaving message draws while it runs (see LeavingRunScreen).
        CompletableFuture<CarriedRules> carried = captureCarriedRules(server);
        CompletableFuture<Void> ready = serverWork(server, oldLevelId != null, true);
        LeavingRunScreen.open(message, CompletableFuture.allOf(carried, ready),
                () -> finishLaunch(worldData, sameSeed, forceSurvival, startingDim, oldLevelId, message,
                        carried.getNow(CarriedRules.NONE)),
                lastScreen instanceof TributeArrivalScreen);
    }

    /**
     * The second half of a reboard, once the server's part is done: tear the integrated server
     * down, delete the old save when it is being discarded, create the next world.
     */
    private static void finishLaunch(WorldData worldData, boolean sameSeed, boolean forceSurvival,
                                     StartingDimension startingDim, String oldLevelId, Component message,
                                     CarriedRules carried) {
        Minecraft mc = Minecraft.getInstance();
        LevelSettings cur = worldData.getLevelSettings();
        WorldOptions curOpts = worldData.worldGenOptions();

        String name = WORLD_NAME_PREFIX + System.currentTimeMillis();
        GameRules gameRules = new GameRules();
        if (carried.keepInventory()) {
            gameRules.getRule(GameRules.RULE_KEEPINVENTORY).set(true, null);
        }
        carried.immediateRespawn().applyTo(gameRules, null);
        GameType gameType = forceSurvival ? GameType.SURVIVAL : cur.gameType();
        // The next run starts on the difficulty the player last chose (Options > General, or the
        // difficulty prompt's "Save for next run" / "Restart now"), not the dying world's — that is
        // how a difficulty change saved for the next run takes effect. Hardcore stays pinned to Hard.
        // Never chosen (an install from before the setting) → keep the dying world's and remember it.
        Difficulty difficulty = cur.difficulty();
        if (!cur.hardcore()) {
            Difficulty remembered = ClientDisplayConfig.getNewRunDifficultyOrNull();
            if (remembered != null) {
                difficulty = remembered;
            } else {
                ClientDisplayConfig.setNewRunDifficulty(difficulty);
            }
        }
        LevelSettings settings = new LevelSettings(
                name,
                gameType,
                cur.hardcore(),
                difficulty,
                cur.allowCommands(),
                gameRules,
                worldData.getDataConfiguration());

        long seed = sameSeed ? curOpts.seed() : WorldOptions.randomSeed();
        WorldOptions options = new WorldOptions(
                seed,
                curOpts.generateStructures(),
                curOpts.generateBonusChest());

        ResourceKey<WorldPreset> targetPreset = presetFor(startingDim);
        PendingWorldPreset.set(targetPreset);
        Function<RegistryAccess, WorldDimensions> dims = registryAccess -> {
            Registry<WorldPreset> presets = registryAccess.registryOrThrow(Registries.WORLD_PRESET);
            Optional<Holder.Reference<WorldPreset>> dt = presets.getHolder(targetPreset);
            if (dt.isPresent()) {
                return dt.get().value().createWorldDimensions();
            }
            LOGGER.warn("DeathScreenLayout: preset {} missing; falling back to NORMAL.", targetPreset.location());
            return WorldPresets.createNormalWorldDimensions(registryAccess);
        };

        LOGGER.info("DeathScreenLayout: launching {} world (seed={}, dim={}, preset={})",
                sameSeed ? "same-seed" : "fresh-seed", seed, startingDim, targetPreset.location());

        // Tear down the running integrated server before loading the new world —
        // mirror the vanilla "Save and Quit to Title" sequence so the
        // IntegratedServer tick loop ends before createFreshLevel starts.
        if (mc.level != null) {
            mc.level.disconnect();
        }
        mc.disconnect(new GenericMessageScreen(message));

        // disconnect() has fully halted the integrated server and released its
        // session lock, so the old save folder can be deleted before the new
        // world spins up. A failed delete only logs — never blocks the reboard.
        if (oldLevelId != null) {
            RunWorldCleanup.deleteWorld(mc, oldLevelId);
        }

        WorldOpenFlows flows = mc.createWorldOpenFlows();
        flows.createFreshLevel(name, settings, options, dims, new TitleScreen());
    }

    /**
     * Queue the server thread's share of every leave, in the order it must run: the no-save flag
     * (when the world is being discarded), then the Sable train drain. The drain goes last and
     * before the disconnect, so {@code ChunkMap.hasWork()} cannot spin vanilla's
     * {@code stopServer()} wait loop on the "freshly-created world, immediate disconnect" path.
     * Nothing here waits: the caller hands the future to {@link LeavingRunScreen}.
     */
    private static CompletableFuture<Void> serverWork(MinecraftServer server, boolean discardWorld) {
        return serverWork(server, discardWorld, false);
    }

    /**
     * @param newRun a new run is about to start, or a finished run is being left (the next one is a new
     *               run): with perks on, the owner's Ender Chest is wiped first
     *               ({@link games.brennan.dungeontrain.player.LoseAllOnDeath#wipeEnderChest}), while
     *               EnderChestPersistence still holds them, so it saves the empty chest into this profile.
     */
    private static CompletableFuture<Void> serverWork(MinecraftServer server, boolean discardWorld, boolean newRun) {
        List<LeaveSteps.Step> steps = new ArrayList<>();
        if (newRun) {
            steps.add(new LeaveSteps.Step("ender chest wipe", () -> wipeOwnersEnderChest(server)));
        }
        if (discardWorld) {
            steps.add(new LeaveSteps.Step("no-save flag", () -> suppressLevelSaving(server)));
        }
        steps.add(new LeaveSteps.Step("train drain", () -> preDrainTrainSubLevels(server)));
        return LeaveSteps.queue(server, steps);
    }

    /** The new run starts with an empty Ender Chest where perks are on. Server thread. */
    private static void wipeOwnersEnderChest(MinecraftServer server) {
        if (server.getSingleplayerProfile() == null) return;
        net.minecraft.server.level.ServerPlayer owner =
                server.getPlayerList().getPlayer(server.getSingleplayerProfile().getId());
        if (owner != null) games.brennan.dungeontrain.player.LoseAllOnDeath.wipeEnderChest(owner);
    }

    /**
     * The save-folder name of the current singleplayer world if — and only if —
     * it is safe to auto-delete on reboard: the client toggle is on AND the
     * folder carries one of the auto-generated {@code "<prefix><millis>"} names
     * ({@link RunWorldCleanup#isAutoGeneratedWorldName}). Returns {@code null} when the world must
     * be kept (toggle off, renamed/hand-made world, or the folder name couldn't
     * be read), in which case the normal save path runs.
     */
    private static String deletableLevelId(MinecraftServer server) {
        if (!ClientDisplayConfig.isDeleteWorldOnReboard()) return null;
        try {
            String levelId = server.getWorldPath(LevelResource.ROOT)
                    .normalize().getFileName().toString();
            if (!RunWorldCleanup.isAutoGeneratedWorldName(levelId)) {
                LOGGER.info("DeathScreenLayout: world '{}' is not an auto-generated Dungeon Train save; keeping it.", levelId);
                return null;
            }
            // Other players' saved gear lives in this folder (a guest who is on, or one who has left):
            // it is not the host's alone to throw away. The same rule a nap follows (NapGuests).
            java.util.UUID owner = Minecraft.getInstance().getGameProfile().getId();
            // A party that died and left together leaves nobody's gear behind, unless someone who was away
            // has a run to come back to.
            if (NextPartyRun.pending()) {
                if (!SharedRun.othersHere(server) && !unfinishedRunsIn(server, owner)) return levelId;
                LOGGER.info("DeathScreenLayout: world '{}' still holds someone's run; keeping it.", levelId);
                return null;
            }
            if (SharedRun.othersHere(server) || NapGuests.othersSaved(server, owner)) {
                LOGGER.info("DeathScreenLayout: world '{}' holds other players; keeping it.", levelId);
                return null;
            }
            return levelId;
        } catch (Exception e) {
            LOGGER.warn("DeathScreenLayout: could not resolve current save folder; world will be kept.", e);
            return null;
        }
    }

    /** Whether anyone but the owner has a life in this world. Read on the server thread; no answer counts as yes. */
    private static boolean unfinishedRunsIn(MinecraftServer server, UUID owner) {
        try {
            return !server.submit(() -> PartyLives.others(server, owner)).get(5, java.util.concurrent.TimeUnit.SECONDS).isEmpty();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return true;
        } catch (java.util.concurrent.ExecutionException | java.util.concurrent.TimeoutException e) {
            LOGGER.warn("DeathScreenLayout: could not tell whose runs are in this world; keeping it.", e);
            return true;
        }
    }

    /**
     * Flip {@code noSave} on every {@link ServerLevel} (call on the server thread) so
     * the imminent shutdown skips the chunk save — pure teardown cost saved on a
     * world whose folder is deleted right after. Metadata (level.dat, playerdata)
     * still writes; harmless, the whole folder goes next. Best-effort: if the leave goes ahead
     * before this ran, the world simply saves normally before deletion.
     */
    private static void suppressLevelSaving(MinecraftServer server) {
        for (ServerLevel level : server.getAllLevels()) {
            level.noSave = true;
        }
    }

    /**
     * Number of discard-message flavour variants: the base
     * {@code gui.dungeontrain.death.discarding_world} key plus {@code _2}…{@code _11}.
     */
    private static final int DISCARD_MESSAGE_VARIANTS = 11;

    /**
     * Chinese clients draw from a larger pool: {@code _12}…{@code _21} are classical
     * sayings (impermanence / journeys / letting go) present ONLY in the zh_cn and
     * zh_tw lang files, so the pool is gated on the selected language — other
     * languages would render raw keys.
     */
    private static final int DISCARD_MESSAGE_VARIANTS_ZH = 21;

    /** One random discard flavour line from the selected language's pool. */
    private static Component randomDiscardMessage() {
        String lang = Minecraft.getInstance().getLanguageManager().getSelected();
        int pool = lang != null && lang.startsWith("zh")
                ? DISCARD_MESSAGE_VARIANTS_ZH : DISCARD_MESSAGE_VARIANTS;
        int pick = java.util.concurrent.ThreadLocalRandom.current().nextInt(pool) + 1;
        String key = "gui.dungeontrain.death.discarding_world" + (pick == 1 ? "" : "_" + pick);
        return Component.translatable(key);
    }

    /**
     * The dying world's game rules that the next run world inherits. A run chain is
     * one continuous game as far as the player is concerned, so a rule they set on
     * one world must not be quietly dropped by the reboard.
     *
     * @param keepInventory   {@code keepInventory} — paired with the inventory snapshot
     *                        {@link #captureCarriedRules} takes.
     * @param immediateRespawn the Immediate Respawn choice — without carrying this, the first
     *                        automatic reboard would turn the player's own setting off.
     */
    private record CarriedRules(boolean keepInventory, ImmediateRespawnMode immediateRespawn) {
        static final CarriedRules NONE = new CarriedRules(false, ImmediateRespawnMode.OFF);
    }

    /**
     * Read the current world's carried game rules and, when {@code keepInventory} is
     * on, snapshot the local player's inventory + experience into
     * {@link PendingInventory} so {@link games.brennan.dungeontrain.event.KeepInventoryCarryEvents}
     * can re-apply it on the next world's first login. Completes with the rule values so the
     * caller can mirror them onto the new world's {@link GameRules}; never waited for on the
     * render thread.
     */
    private static CompletableFuture<CarriedRules> captureCarriedRules(MinecraftServer server) {
        UUID localId = Minecraft.getInstance().player != null
                ? Minecraft.getInstance().player.getUUID() : null;
        CompletableFuture<CarriedRules> result = new CompletableFuture<>();
        server.execute(() -> {
            try {
                GameRules rules = server.getGameRules();
                boolean keep = rules.getBoolean(GameRules.RULE_KEEPINVENTORY);
                ImmediateRespawnMode immediateRespawn = ImmediateRespawnMode.of(rules);
                // Only a party going on together carries its guests' things (PartyRestart put them there).
                if (!NextPartyRun.pending()) PendingInventory.clear();
                if (keep && localId != null) {
                    ServerPlayer player = server.getPlayerList().getPlayer(localId);
                    if (player != null) {
                        PendingInventory.capture(player);
                    } else {
                        LOGGER.warn("DeathScreenLayout: keepInventory on but server player {} not found; carrying nothing", localId);
                        PendingInventory.clear();
                    }
                } else {
                    PendingInventory.clear();
                }
                result.complete(new CarriedRules(keep, immediateRespawn));
            } catch (Throwable t) {
                LOGGER.warn("DeathScreenLayout: game-rule capture failed; new world will use defaults", t);
                PendingInventory.clear();
                result.complete(CarriedRules.NONE);
            }
        });
        return result;
    }

    /**
     * Delete the train's Sable sub-levels and let Sable drop them ({@link TrainSubLevelDrain}),
     * before the client disconnects. Call on the server thread. A failure only logs
     * ({@link LeaveSteps}), since the server's own stopping listener drains again.
     */
    private static void preDrainTrainSubLevels(MinecraftServer server) {
        for (ServerLevel level : server.getAllLevels()) {
            TrainSubLevelDrain.Result r = TrainSubLevelDrain.drain(level);
            if (r.deleted() > 0 || r.ticks() > 0) {
                LOGGER.info("DeathScreenLayout: pre-drained {} train sub-levels in {} ({} ticks, {} ms{})",
                        r.deleted(), level.dimension().location(), r.ticks(), r.elapsedMs(),
                        r.drained() ? "" : ", cap reached");
            }
        }
    }

    /**
     * Exit to the title screen directly, without vanilla's "Are you sure you
     * want to give up?" ConfirmScreen. In singleplayer this still tears down the
     * integrated server with the Sable sub-level pre-drain — otherwise the chunk
     * map's stopServer wait loop spins forever (see {@link #preDrainTrainSubLevels}).
     */
    public static void goToTitleScreen() {
        leave(false, false);
    }

    /**
     * Leave a run that is over although the player is alive: a tribute room visit, where they stand
     * after the death that ended it. The world goes the way a dead run's does from the death screen
     * (deleted when {@link #deletableLevelId} allows), so it can never be reopened and played on.
     *
     * @param quitGame end in {@link Minecraft#stop()} instead of the title screen
     */
    public static void leaveFinishedRun(boolean quitGame) {
        leave(true, quitGame);
    }

    /**
     * The one exit: drop any pending carry-over, discard the world when the run is over, drain Sable's
     * sub-levels, tear the integrated server down, then the title screen or {@link Minecraft#stop()}.
     *
     * @param runOver treat the run as finished whether or not the local player is dead
     */
    private static void leave(boolean runOver, boolean quitGame) {
        // Not a "next world" transition: drop any snapshot a prior (failed/abandoned) launchWorld
        // may have left so it can't leak into the next world the player loads from the title screen.
        PendingInventory.clear();
        Minecraft mc = Minecraft.getInstance();
        MinecraftServer server = mc.getSingleplayerServer();
        String deadLevelId = runOver ? finishedRunLevelId(server) : deadRunLevelId(mc, server);
        if (server == null) {
            // A remote server: nothing of ours to wait for.
            finishLeave(null, null, quitGame);
            return;
        }
        Component message = deadLevelId != null
                ? randomDiscardMessage() : Component.translatable("menu.savingLevel");
        // A finished run (dead, or in its tribute room) is left for good: what comes next is a new run,
        // so the Ender Chest goes now, as it does on Board anew. A live run being saved and quit keeps it.
        // Not with other players on: there the host's death ended no run (they respawn, as a guest does),
        // so quitting while dead costs them what it costs a guest who disconnects dead: nothing.
        boolean finished = ownsWorld() && (runOver || (mc.player != null && mc.player.isDeadOrDying()));
        LeavingRunScreen.open(message, serverWork(server, deadLevelId != null, finished),
                () -> finishLeave(deadLevelId, message, quitGame),
                mc.screen instanceof TributeArrivalScreen);
    }

    /**
     * The second half of {@link #leave}: disconnect, delete a discarded world, then the title screen
     * or {@link Minecraft#stop()}.
     *
     * @param message the leaving message already on screen; null on a remote server
     */
    private static void finishLeave(String deadLevelId, Component message, boolean quitGame) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level != null) {
            mc.level.disconnect();
        }
        if (message == null) {
            mc.disconnect();
        } else {
            mc.disconnect(new GenericMessageScreen(message));
        }
        if (deadLevelId != null) {
            RunWorldCleanup.deleteWorld(mc, deadLevelId);
        }
        if (quitGame) {
            mc.stop();
        } else {
            mc.setScreen(new TitleScreen());
        }
    }

    /**
     * Leave a run the player napped out of ({@code nap/NapService}): the nap is already on disk, so
     * the world goes the way a finished run's does (no chunk save, folder deleted) and the title
     * screen comes up. Deleted whatever the reboard toggle says, since a nap and its world must
     * never both exist; {@code levelId} must still be an auto-generated name and the current world.
     *
     * <p>With {@code quitGame} (the farewell's Shift-held "Quit Game") it ends in {@link Minecraft#stop()}
     * instead of the title screen. A delete that fails on a locked file and is still retrying when the
     * game stops is picked up by the next title screen's nap sweep.</p>
     */
    public static void leaveNappedRun(String levelId, boolean quitGame) {
        PendingInventory.clear();
        // Before the world leave clears the gallery: the life's ride photos wait for its wake.
        NapRideSnapshots.stash(levelId);
        Minecraft mc = Minecraft.getInstance();
        MinecraftServer server = mc.getSingleplayerServer();
        String current = server == null ? null : currentLevelId(server);
        boolean delete = levelId.equals(current) && RunWorldCleanup.isAutoGeneratedWorldName(levelId);
        Runnable finish = () -> finishNappedLeave(levelId, current, delete, quitGame);
        if (server == null) {
            finish.run();
            return;
        }
        LeavingRunScreen.open(Component.translatable("menu.savingLevel"), serverWork(server, delete), finish, false);
    }

    /** The second half of {@link #leaveNappedRun}, once the server's part is done. */
    private static void finishNappedLeave(String levelId, String current, boolean delete, boolean quitGame) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level != null) {
            mc.level.disconnect();
        }
        mc.disconnect(new GenericMessageScreen(Component.translatable("menu.savingLevel")));
        if (delete) {
            RunWorldCleanup.deleteWorldWithRetry(mc, levelId);
        } else {
            // A different save is open than the one napped. A nap is only ever saved for an auto-generated
            // world (NapService#levelIdOf), so the title screen's napped-world sweep still finds that world
            // by its nap file and deletes it; a hand-named world is never napped, so never deleted.
            LOGGER.warn("DeathScreenLayout: napped world '{}' is not the current auto-generated save ({}); leaving it to the sweep.",
                    levelId, current);
        }
        if (quitGame) {
            mc.stop();
        } else {
            mc.setScreen(new TitleScreen());
        }
    }

    private static String currentLevelId(MinecraftServer server) {
        try {
            return server.getWorldPath(LevelResource.ROOT).normalize().getFileName().toString();
        } catch (Exception e) {
            LOGGER.warn("DeathScreenLayout: could not resolve current save folder.", e);
            return null;
        }
    }

    /**
     * Save the current world and quit Minecraft to the desktop. Mirrors
     * {@link #goToTitleScreen()} — same Sable sub-level pre-drain + integrated-server
     * teardown so shutdown doesn't hang on the chunk-map wait loop — but ends in
     * {@link Minecraft#stop()} instead of returning to the title screen. Called by
     * the pause menu's Shift-revealed "Quit Game" button. After {@code disconnect}
     * the level and integrated server are gone, so {@code stop()} runs the same
     * orderly shutdown as the title-screen Quit button.
     */
    public static void quitToDesktop() {
        leave(false, true);
    }

    /**
     * The save folder to delete when the player leaves from the death screen: the run is over
     * (the local player is dead) and the world passes the same gate as reboard deletion
     * ({@link #deletableLevelId}). Null when alive — the pause menu's Shift pair also routes
     * through {@link #goToTitleScreen} / {@link #quitToDesktop}, and a live run is kept.
     */
    private static String deadRunLevelId(Minecraft mc, MinecraftServer server) {
        if (mc.player == null || !mc.player.isDeadOrDying()) return null;
        return finishedRunLevelId(server);
    }

    /** {@link #deadRunLevelId} without the death check, for a run that ended while the player lives on. */
    private static String finishedRunLevelId(MinecraftServer server) {
        if (server == null || BuilderWorldCheck.isBuilderWorld()) return null;
        return deletableLevelId(server);
    }

    private static ResourceKey<WorldPreset> presetFor(StartingDimension dim) {
        return switch (dim) {
            case NETHER -> DT_NETHER;
            case END -> DT_END;
            case OVERWORLD -> DungeonTrainCommonConfig.getDefaultCompatibleTerrain()
                    ? DT_OVERWORLD_COMPAT : DT_OVERWORLD;
        };
    }

    private static ResourceKey<WorldPreset> preset(String path) {
        return ResourceKey.create(Registries.WORLD_PRESET,
                ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, path));
    }
}
