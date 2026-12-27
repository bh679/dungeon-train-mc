package games.brennan.dungeontrain.event;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.client.PendingWorldChoices;
import games.brennan.dungeontrain.client.worldgen.PendingStartingDimension;
import games.brennan.dungeontrain.client.worldgen.PendingWorldPreset;
import games.brennan.dungeontrain.config.DungeonTrainConfig;
import games.brennan.dungeontrain.editor.CarriageTemplateStore;
import games.brennan.dungeontrain.editor.PillarTemplateStore;
import games.brennan.dungeontrain.editor.TrackTemplateStore;
import games.brennan.dungeontrain.train.CarriageDims;
import games.brennan.dungeontrain.train.CarriageGenerationMode;
import games.brennan.dungeontrain.world.DungeonTrainWorldData;
import games.brennan.dungeontrain.world.StartingDimension;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import org.slf4j.Logger;

import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Bridges client-side world-creation choices into server-side per-world
 * persistence, and handles session cleanup that would otherwise pollute a
 * subsequent world.
 *
 * On the overworld's {@link LevelEvent.Load} for the integrated server: if the
 * player just made choices on the world-creation sub-screen, commit them into
 * {@link DungeonTrainWorldData} for the overworld and clear the holder. This
 * fires inside {@code MinecraftServer.createLevels} — before spawn-region chunk
 * generation in {@code prepareLevels} — so the very first chunks already bake
 * with the chosen trainY/dims rather than defaults (the old
 * {@code ServerStartedEvent} hook lost that race).
 *
 * On {@link ServerStoppedEvent}: invalidate the global template cache in
 * {@link CarriageTemplateStore} so the next world's carriage size check runs
 * against a fresh disk read rather than a template cached from the previous
 * world's dims. This mirrors the split between mod-scoped state (cached here)
 * and world-scoped state (per-world SavedData).
 *
 * Holder lifecycle: set when the user clicks Done on the sub-screen; consumed
 * here. Stale values can persist across cancelled world creations within a
 * single Minecraft session — that's intentional: re-opening the sub-screen
 * pre-fills with the previous choice so the user can review and change. JVM
 * exit clears the static field.
 *
 * Dist-gated to CLIENT — the entire class is never loaded on a dedicated
 * server. Dedicated servers fall through to the SavedData defaults sourced
 * from {@code DungeonTrainConfig}.
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID, value = Dist.CLIENT)
public final class WorldLifecycleEvents {

    private static final Logger LOGGER = LogUtils.getLogger();

    private WorldLifecycleEvents() {}

    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onOverworldLoad(LevelEvent.Load event) {
        // Load also fires for ClientLevel and every server dimension — commit only
        // once, on the server-side overworld (HIGH so NetherBandContextEvents' LOW
        // publish on the same event sees the committed choices).
        if (!(event.getLevel() instanceof ServerLevel overworld)) return;
        if (!overworld.dimension().equals(net.minecraft.world.level.Level.OVERWORLD)) return;
        boolean newWorld = isNewWorld(overworld);
        DungeonTrainWorldData data = DungeonTrainWorldData.get(overworld);

        // The preset is recorded only for the world it was published for. A value left over from a
        // cancelled Create World screen must not stamp whichever existing world is opened next, so
        // it is taken (and so cleared) on every load but written only into a brand-new world.
        Boolean dungeonTrainPreset = PendingWorldPreset.take();
        if (newWorld && dungeonTrainPreset != null) {
            data.recordDungeonTrainPreset(dungeonTrainPreset);
        }

        // A perks test world (the title screen's tester-only button): taken on every load so a
        // stale value can't reach an existing save, written only into a brand-new world.
        boolean perksTest = games.brennan.dungeontrain.trainperks.PendingPerksTest.take();
        if (newWorld && perksTest) {
            games.brennan.dungeonperks.perks.PerksGate.markTestWorld(overworld);
        }

        // A visit to the tribute room from the main menu: taken and written by the same rule.
        boolean menuVisit = games.brennan.dungeontrain.portal.tribute.PendingMenuVisit.take();
        if (newWorld && menuVisit) {
            games.brennan.dungeontrain.portal.tribute.TributeMenuVisit.arm();
        }

        // Starting dimension is published unconditionally by the World-Type
        // mixin (defaults to OVERWORLD), so it must be committed even when the
        // user did not open the Dungeon Train Options sub-screen — otherwise a
        // user who picks "Dungeon Train (Nether)" without opening the sub-
        // screen would still spawn in the overworld.
        StartingDimension startingDimension = PendingStartingDimension.get();
        data.setStartingDimension(startingDimension);
        PendingStartingDimension.clear();

        boolean hasSubScreenChoices = PendingWorldChoices.isPresent();
        if (hasSubScreenChoices) {
            int trainY = PendingWorldChoices.trainY();
            boolean startsWithTrain = PendingWorldChoices.startsWithTrain();
            CarriageDims dims = PendingWorldChoices.dims();
            CarriageGenerationMode generationMode = PendingWorldChoices.generationMode();
            int groupSize = PendingWorldChoices.groupSize();

            data.apply(trainY, startsWithTrain, dims);
            // Generation seed: installed by DungeonTrainWorldData.get() above,
            // derived deterministically from the level seed — no per-session
            // entropy, so same-seed worlds reproduce the same band layout.

            // Mode + groupSize are runtime-editable via the settings screen,
            // so they live in the per-save Forge TOML rather than SavedData.
            DungeonTrainConfig.setGenerationMode(generationMode);
            DungeonTrainConfig.setGroupSize(groupSize);
            // Sanctioned: chosen on the Create World screen before anyone joined. Accept it so the
            // mid-run config check doesn't permanently taint the creator for their own world choice.
            games.brennan.dungeontrain.cheat.DtConfigIntegrity.rebaseline();

            PendingWorldChoices.clear();

            LOGGER.info(
                "[DungeonTrain] Committed world-creation choices: trainY={} startsWithTrain={} dims={}x{}x{} mode={} groupSize={} startingDimension={}",
                trainY, startsWithTrain, dims.length(), dims.width(), dims.height(), generationMode, groupSize, startingDimension);
        } else {
            LOGGER.info("[DungeonTrain] Committed startingDimension={} (sub-screen not opened)", startingDimension);
        }

        overworld.getDataStorage().save();
    }

    /**
     * A world nobody has played or saved yet: no game time has passed and DT's per-world data has
     * never been written. Must be asked before {@link DungeonTrainWorldData#get} is saved below.
     */
    private static boolean isNewWorld(ServerLevel overworld) {
        Path worldData = overworld.getServer().getWorldPath(LevelResource.ROOT)
                .resolve("data").resolve(DungeonTrainWorldData.NAME + ".dat");
        return overworld.getGameTime() == 0L && !Files.exists(worldData);
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        CarriageTemplateStore.clearCache();
        games.brennan.dungeontrain.train.CarriagePlacer.clearHalfFlatbedCache();
        games.brennan.dungeontrain.train.Trains.clearRegistry();
        // With the registry, not on its own: a train id is regenerated per world, so a surviving
        // stopped-tick count would be subtracted from a fresh train's elapsed ticks and start it
        // life somewhere behind where it belongs.
        games.brennan.dungeontrain.train.TrainMotionFreeze.clear();
        games.brennan.dungeontrain.train.TransitionFlatbeds.clearRuntime();
        games.brennan.dungeontrain.train.TrainCarriageAppender.clearSettleTracker();
        // With the registry, for the same reason: a singleplayer world switch reuses the JVM, so
        // world A's held sub-level ids would otherwise answer isHeld for world B.
        games.brennan.dungeontrain.ship.sable.SableHoldingIndex.clear();
        // The shipyard cache holds each ServerLevel strongly and the driver map holds one provider
        // per group ever spawned; neither may outlive the world it describes.
        games.brennan.dungeontrain.ship.Shipyards.clear();
        games.brennan.dungeontrain.ship.ResidentCarriageBoxes.clear();
        games.brennan.dungeontrain.ship.sable.SableManagedShip.clearDrivers();
        games.brennan.dungeontrain.event.CarriageGroupGapTicker.resetWarnings();
        PillarTemplateStore.clearCache();
        TrackTemplateStore.clearCache();
        games.brennan.dungeontrain.track.variant.TrackVariantStore.clearCache();
        games.brennan.dungeontrain.track.variant.TrackVariantBlocks.clearCache();
        games.brennan.dungeontrain.portal.PortalCorridorContents.clear();
        games.brennan.dungeontrain.portal.PortalCarriageSelection.clearCorridorKinds();
        LOGGER.debug("[DungeonTrain] Cleared carriage-, half-flatbed-, pillar-, track-template and portal-corridor-contents caches and Trains registry on server stop.");
    }
}
