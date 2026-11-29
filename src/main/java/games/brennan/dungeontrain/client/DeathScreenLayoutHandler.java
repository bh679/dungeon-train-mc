package games.brennan.dungeontrain.client;

import games.brennan.dungeontrain.client.snapshot.NapRideSnapshots;
import com.mojang.logging.LogUtils;
import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.client.builder.BuilderWorldCheck;
import games.brennan.dungeontrain.client.crash.CrashRunTracker;
import games.brennan.dungeontrain.config.ClientDisplayConfig;
import games.brennan.dungeontrain.config.DungeonTrainCommonConfig;
import games.brennan.dungeontrain.config.DungeonTrainConfig;
import games.brennan.dungeontrain.net.DeathStatsPacket;
import games.brennan.dungeontrain.player.PendingInventory;
import games.brennan.dungeontrain.ship.ManagedShip;
import games.brennan.dungeontrain.ship.Shipyard;
import games.brennan.dungeontrain.client.worldgen.PendingStartingDimension;
import games.brennan.dungeontrain.client.worldgen.PendingWorldPreset;
import games.brennan.dungeontrain.ship.Shipyards;
import games.brennan.dungeontrain.train.TrainTransformProvider;
import games.brennan.dungeontrain.world.DungeonTrainWorldData;
import games.brennan.dungeontrain.world.StartingDimension;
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

import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;

/**
 * Replaces the vanilla {@link DeathScreen} with {@link NarrativeDeathScreen} (by way of the
 * short {@link DeathMomentScreen}) —
 * the paginated "the Dungeon Train asks" recap — on Dungeon Train worlds. In
 * singleplayer, dying ends the run: the narrative screen offers "Board anew" (a
 * fresh world) and "Leave the line" (the title screen), with no respawn-in-place,
 * so hardcore worlds get the same treatment. When the {@code doImmediateRespawn}
 * game rule is on there is no screen to press a button on, so
 * {@link InstantRespawnReboard} fires the same fresh-world reboard automatically —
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
    private static boolean dungeonTrainWorld() {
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

    private static void launchWorldNow(Screen lastScreen, boolean sameSeed, boolean forceSurvival) {
        Minecraft mc = Minecraft.getInstance();
        MinecraftServer server = mc.getSingleplayerServer();
        if (server == null) {
            LOGGER.warn("DeathScreenLayout: launchWorld called with no singleplayer server");
            return;
        }

        WorldData worldData = server.getWorldData();
        LevelSettings cur = worldData.getLevelSettings();
        WorldOptions curOpts = worldData.worldGenOptions();

        StartingDimension startingDim = StartingDimension.OVERWORLD;
        ServerLevel overworld = server.overworld();
        if (overworld != null) {
            try {
                DungeonTrainWorldData dt = DungeonTrainWorldData.get(overworld);
                // "Board anew" from a perks test world boards another one; from any other world, not.
                games.brennan.dungeontrain.perks.PendingPerksTest.set(dt != null && dt.isPerksTest());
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

        // When the current world has keepInventory on, snapshot the player's
        // inventory + XP (consumed on the next world's first login by
        // KeepInventoryCarryEvents). Both carried rules come back in one read.
        CarriedRules carried = captureCarriedRules(server);

        String name = WORLD_NAME_PREFIX + System.currentTimeMillis();
        GameRules gameRules = new GameRules();
        if (carried.keepInventory()) {
            gameRules.getRule(GameRules.RULE_KEEPINVENTORY).set(true, null);
        }
        if (carried.immediateRespawn()) {
            gameRules.getRule(GameRules.RULE_DO_IMMEDIATE_RESPAWN).set(true, null);
        }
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

        // Dungeon Train is a new-world-per-run game, so by default the dying
        // world's save is not worth keeping: skip its chunk save and delete the
        // folder after teardown. Double-gated — the client toggle (trash chip on
        // the death screen) AND the auto-generated name prefix; a renamed or
        // hand-made world is never auto-deleted.
        String oldLevelId = deletableLevelId(server);
        if (oldLevelId != null) {
            suppressLevelSaving(server);
        }

        // Pre-drain Sable sub-levels on the server thread before disconnect, so
        // ChunkMap.hasWork() doesn't spin vanilla's stopServer() wait loop
        // forever on the "freshly-created world → immediate disconnect" path.
        preDrainTrainSubLevels(server);

        // Tear down the running integrated server before loading the new world —
        // mirror the vanilla "Save and Quit to Title" sequence so the
        // IntegratedServer tick loop ends before createFreshLevel starts.
        if (mc.level != null) {
            mc.level.disconnect();
        }
        // When the old world is being discarded the vanilla "Saving world" label
        // would be a lie — show one of the discard messages instead (picked at
        // random per reboard, same flavour-variant pattern as the death screen's
        // survey intros).
        mc.disconnect(new GenericMessageScreen(
                oldLevelId != null ? randomDiscardMessage() : Component.translatable("menu.savingLevel")));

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
            return levelId;
        } catch (Exception e) {
            LOGGER.warn("DeathScreenLayout: could not resolve current save folder; world will be kept.", e);
            return null;
        }
    }

    /**
     * Flip {@code noSave} on every {@link ServerLevel} (on the server thread) so
     * the imminent shutdown skips the chunk save — pure teardown cost saved on a
     * world whose folder is deleted right after. Metadata (level.dat, playerdata)
     * still writes; harmless, the whole folder goes next. Best-effort: on timeout
     * the world simply saves normally before deletion.
     */
    private static void suppressLevelSaving(MinecraftServer server) {
        CompletableFuture<Void> done = new CompletableFuture<>();
        server.execute(() -> {
            try {
                for (ServerLevel level : server.getAllLevels()) {
                    level.noSave = true;
                }
            } finally {
                done.complete(null);
            }
        });
        try {
            done.get(10, TimeUnit.SECONDS);
        } catch (Exception e) {
            LOGGER.warn("DeathScreenLayout: noSave flag wait timed out; old world will save before deletion", e);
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
     * @param immediateRespawn {@code doImmediateRespawn} — without carrying this, the first
     *                        automatic reboard would turn the player's own setting off.
     */
    private record CarriedRules(boolean keepInventory, boolean immediateRespawn) {
        static final CarriedRules NONE = new CarriedRules(false, false);
    }

    /**
     * Read the current world's carried game rules and, when {@code keepInventory} is
     * on, snapshot the local player's inventory + experience into
     * {@link PendingInventory} so {@link games.brennan.dungeontrain.event.KeepInventoryCarryEvents}
     * can re-apply it on the next world's first login. Returns the rule values so the
     * caller can mirror them onto the new world's {@link GameRules}.
     */
    private static CarriedRules captureCarriedRules(MinecraftServer server) {
        UUID localId = Minecraft.getInstance().player != null
                ? Minecraft.getInstance().player.getUUID() : null;
        CompletableFuture<CarriedRules> result = new CompletableFuture<>();
        server.execute(() -> {
            try {
                GameRules rules = server.getGameRules();
                boolean keep = rules.getBoolean(GameRules.RULE_KEEPINVENTORY);
                boolean immediateRespawn = rules.getBoolean(GameRules.RULE_DO_IMMEDIATE_RESPAWN);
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
        try {
            return result.get(10, TimeUnit.SECONDS);
        } catch (Exception e) {
            LOGGER.warn("DeathScreenLayout: game-rule capture wait timed out or errored", e);
            return CarriedRules.NONE;
        }
    }

    private static void preDrainTrainSubLevels(MinecraftServer server) {
        CompletableFuture<Void> done = new CompletableFuture<>();
        server.execute(() -> {
            try {
                for (ServerLevel level : server.getAllLevels()) {
                    Shipyard shipyard = Shipyards.of(level);
                    int deleted = 0;
                    for (ManagedShip ship : shipyard.findAll()) {
                        if (ship.getKinematicDriver() instanceof TrainTransformProvider) {
                            shipyard.delete(ship);
                            deleted++;
                        }
                    }
                    ServerSubLevelContainer container = SubLevelContainer.getContainer(level);
                    if (container != null && deleted > 0) {
                        long deadline = System.nanoTime() + 1_000_000_000L; // 1 s
                        int ticks = 0;
                        while (System.nanoTime() < deadline) {
                            container.tick();
                            ticks++;
                            Thread.yield();
                        }
                        LOGGER.info("DeathScreenLayout: pre-drained {} train sub-levels in {} ({} ticks, ~1s wall)",
                                deleted, level.dimension().location(), ticks);
                    }
                }
            } catch (Throwable t) {
                LOGGER.warn("DeathScreenLayout: pre-drain failed; falling back to vanilla shutdown path", t);
            } finally {
                done.complete(null);
            }
        });
        try {
            done.get(10, TimeUnit.SECONDS);
        } catch (Exception e) {
            LOGGER.warn("DeathScreenLayout: pre-drain wait timed out or errored", e);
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
        if (deadLevelId != null) {
            suppressLevelSaving(server);
        }
        if (server != null) {
            preDrainTrainSubLevels(server);
        }
        if (mc.level != null) {
            mc.level.disconnect();
        }
        if (deadLevelId != null) {
            mc.disconnect(new GenericMessageScreen(randomDiscardMessage()));
            RunWorldCleanup.deleteWorld(mc, deadLevelId);
        } else {
            disconnectWithSaveNotice(mc, server != null);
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
        if (delete) {
            suppressLevelSaving(server);
        }
        if (server != null) {
            preDrainTrainSubLevels(server);
        }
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

    /**
     * Leave the current level. "Saving level" is only true of an integrated server; on a remote
     * server (the pause menu's Shift pair works there too) the plain disconnect screen is shown.
     */
    private static void disconnectWithSaveNotice(Minecraft mc, boolean integratedServer) {
        if (integratedServer) {
            mc.disconnect(new GenericMessageScreen(Component.translatable("menu.savingLevel")));
        } else {
            mc.disconnect();
        }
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
