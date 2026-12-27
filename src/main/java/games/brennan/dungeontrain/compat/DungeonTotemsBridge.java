package games.brennan.dungeontrain.compat;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontotems.api.DungeonTotemsApi;
import games.brennan.dungeontrain.event.PlayerJoinEvents;
import games.brennan.dungeontrain.net.DungeonTrainNet;
import games.brennan.dungeontrain.net.SpawnDeckHoldPacket;
import games.brennan.dungeontrain.portal.PortalCarriageSelection;
import games.brennan.dungeontrain.portal.PortalRoomRescue;
import games.brennan.dungeontrain.wind.TrainExposure;
import games.brennan.dungeontrain.world.DungeonTrainWorldData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.ModList;
import org.slf4j.Logger;

import java.util.Optional;

/**
 * Lands a Void Totem's save back on the train. Dungeon Totems asks {@link DungeonTotemsApi}'s rescue
 * target where to put a player falling out of the world, and teleports them there itself.
 *
 * <p>The spot is the front pad nearest the player's X, found by
 * {@link PlayerJoinEvents#findNearestFrontPadTarget} skipping portal groups, exactly as {@code /dtp}
 * lands a player ({@code DtpPlacementService#placeOnDeck}). Off a front pad the train carries you onto
 * the group's own carriages rather than into the gap behind it.</p>
 *
 * <p>Dungeon Totems does the teleport, {@code stopRiding} and the fall-distance reset. What it cannot
 * know is that the deck is a Sable sub-level the client may not have yet, so on a hit this also sends
 * the {@link SpawnDeckHoldPacket} and the short harmless window every other deck placement gives
 * ({@link PortalRoomRescue#holdHarmless}). The callback runs just before that teleport.</p>
 *
 * <p>No settled train in the player's dimension (culled, or a world with none) answers empty, and
 * Dungeon Totems falls back to the player's last safe ground.</p>
 *
 * <p>The hard reference to {@code DungeonTotemsApi} lives only in {@link #install()}; the caller
 * ({@code DungeonTrain.commonSetup}) gates on {@code ModList.isLoaded} and catches {@link Throwable}.</p>
 *
 * <p>{@link #shelteredFromPhantoms} tells Dungeon Totems when a rider is under cover from a Totem of Insomnia's
 * phantoms (Dungeon Totems 0.32.0+): inside a carriage, by the wind's own carriage test
 * ({@link TrainExposure#classifyCover}). The world's sky check can't see a carriage roof, since a carriage is a
 * Sable sub-level, so without this the phantoms would swoop at a rider through the roof. Out on a roof, a flatbed
 * or a coupling pad they swoop; anywhere else Dungeon Totems' own test (sky above the eyes) decides, so a tunnel
 * still shelters you.</p>
 *
 * <p>{@link #vowOfPeace} puts the Pacifism curse on a player through {@code DungeonTotemsApi#curseAsSaved}
 * (Dungeon Totems 0.31.0+); its hard reference lives in {@link Hard}, behind the same guard.</p>
 */
public final class DungeonTotemsBridge {

    private static final Logger LOGGER = LogUtils.getLogger();

    private DungeonTotemsBridge() {}

    /**
     * Puts Dungeon Totems' Vow of Peace on {@code player} for {@code ticks}, as a Pacifism save leaves
     * it: hurting anything drops them to half a heart rather than killing them. False, and nothing
     * happens, when Dungeon Totems is absent or too old to have the API.
     */
    public static boolean vowOfPeace(ServerPlayer player, int ticks) {
        if (ticks <= 0 || !ModList.get().isLoaded("dungeontotems")) return false;
        try {
            return Hard.curseAsSaved(player, "pacifism", ticks);
        } catch (Throwable t) {
            LOGGER.warn("Dungeon Totems Vow of Peace failed for {}", player.getScoreboardName(), t);
            return false;
        }
    }

    private static final class Hard {
        static boolean curseAsSaved(ServerPlayer player, String curse, int ticks) {
            return DungeonTotemsApi.curseAsSaved(player, curse, ticks);
        }
    }

    public static void install() {
        DungeonTotemsApi.setRescueTarget(DungeonTotemsBridge::deckSpot);
        DungeonTotemsApi.setPhantomShelter(DungeonTotemsBridge::shelteredFromPhantoms);
    }

    /** Inside a carriage counts as under cover; otherwise Dungeon Totems' sky test. */
    private static boolean shelteredFromPhantoms(LivingEntity entity) {
        TrainExposure.Result cover = TrainExposure.classifyCover(TrainExposure.subLevelUnder(entity.level(), entity), entity);
        return cover == TrainExposure.Result.UNDER_COVER || DungeonTotemsApi.defaultSheltered(entity);
    }

    private static Optional<Vec3> deckSpot(ServerPlayer player) {
        ServerLevel level = player.serverLevel();
        DungeonTrainWorldData data = DungeonTrainWorldData.get(player.server.overworld());
        PlayerJoinEvents.FlatbedTarget deck = PlayerJoinEvents.findNearestFrontPadTarget(
            level, data, player.getX(), pIdx -> PortalCarriageSelection.isPortalGroup(level, pIdx));
        if (deck == null) return Optional.empty();

        DungeonTrainNet.sendTo(player, new SpawnDeckHoldPacket(
            data.getTrainY() + 1.0, SpawnDeckHoldPacket.DEFAULT_HOLD_TICKS));
        PortalRoomRescue.holdHarmless(player, player.server.overworld().getGameTime());
        return Optional.of(new Vec3(deck.x(), deck.y(), deck.z()));
    }
}
