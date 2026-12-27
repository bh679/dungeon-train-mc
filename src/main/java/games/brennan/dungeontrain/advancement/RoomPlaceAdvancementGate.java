package games.brennan.dungeontrain.advancement;

import games.brennan.dungeontrain.portal.PortalTwinSpace;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;

import javax.annotation.Nullable;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Vanilla's "you found this place" advancements are not earned inside a dimensional carriage's room.
 * Consulted by {@code mixin/PlayerAdvancementsRoomPlaceGateMixin} at the head of
 * {@code PlayerAdvancements.award}.
 *
 * <p>A room answers vanilla's place checks for somewhere the player has never been, in two ways:</p>
 * <ul>
 *   <li><b>Structures.</b> A structure that straddles the bedrock has its blocks clipped there but keeps
 *       its start ({@code StructureBasementMixin}), so its piece boxes still cover the rooms below.
 *       Trial chambers, sited at an absolute low Y, do this most.</li>
 *   <li><b>Biomes.</b> A room sampled from a chunk is painted with that chunk's biomes
 *       ({@code PortalChunkDimension}), and any other room has the biome of the world it stands in.</li>
 * </ul>
 *
 * <p>Only the advancements in {@link #PLACE_ADVANCEMENTS} are judged: what a player <em>does</em> in a room
 * (kills, crafts, vaults) counts as it does anywhere. Nothing is lost for good, because these checks run
 * again whenever the player stands in the real place. A refusal is not logged: the location criterion
 * fires every second.</p>
 */
public final class RoomPlaceAdvancementGate {

    /** Every vanilla advancement whose criteria ask which biome or structure the player is in. */
    static final Set<ResourceLocation> PLACE_ADVANCEMENTS = Stream.of(
        "adventure/adventuring_time",
        "adventure/minecraft_trials_edition",
        "adventure/play_jukebox_in_meadows",
        "story/follow_ender_eye",
        "nether/find_fortress",
        "nether/find_bastion",
        "nether/explore_nether",
        "end/find_end_city"
    ).map(ResourceLocation::withDefaultNamespace).collect(Collectors.toUnmodifiableSet());

    private RoomPlaceAdvancementGate() {}

    /** Should this grant be refused? {@code player} is null before the tracker owner is attached. */
    public static boolean refuses(@Nullable ServerPlayer player, ResourceLocation advancementId) {
        if (player == null) return false;
        return refuses(advancementId, AdvancementProfiles.isReplaying(), () -> isInRoom(player));
    }

    /**
     * Pure form of {@link #refuses(ServerPlayer, ResourceLocation)}. {@code inRoom} is only asked for a
     * place advancement that is really being earned, not restored by a login or profile replay.
     */
    static boolean refuses(ResourceLocation advancementId, boolean replaying, BooleanSupplier inRoom) {
        return PLACE_ADVANCEMENTS.contains(advancementId) && !replaying && inRoom.getAsBoolean();
    }

    private static boolean isInRoom(ServerPlayer player) {
        return player.level().dimension() == Level.OVERWORLD
            && PortalTwinSpace.isInside(player.serverLevel(), player.getBlockX(), player.getY());
    }
}
