package games.brennan.dungeontrain.nap.party;

import games.brennan.dungeontrain.nap.HostileBandBeds;
import games.brennan.dungeontrain.nap.NapEligibility;
import games.brennan.dungeontrain.player.spectate.DeadSpectators;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Whether each player's run can be saved where they stand: at a bed, Respawn Anchor or Respawn Obelisk they
 * used, until they walk off; or on solid ground with nothing hostile near. Server thread only.
 */
final class PartyReadiness {

    /** This far from the spot they used, they have walked off. */
    private static final double SPOT_RANGE_SQ = 4.0 * 4.0;
    /** A hop is not falling: this many ticks off the ground count as in the air. */
    private static final int AIR_TICKS = 10;
    /** On the ground within this many ticks (5 seconds) of the save: saved, though in the air as it happens. */
    static final int LATE_JUMP_TICKS = 100;

    private static final Map<UUID, BlockPos> SPOTS = new HashMap<>();
    private static final Map<UUID, Integer> OFF_GROUND = new HashMap<>();

    private PartyReadiness() {}

    /** {@code player} used the working bed, anchor or obelisk at {@code spot}. */
    static void used(ServerPlayer player, BlockPos spot) {
        SPOTS.put(player.getUUID(), spot.immutable());
    }

    /** The spot {@code player} rests at now, else where they stand: where their run is saved. */
    static BlockPos spotOf(ServerPlayer player) {
        return atSpot(player) ? SPOTS.getOrDefault(player.getUUID(), player.blockPosition()) : player.blockPosition();
    }

    static PartyRow.State of(ServerPlayer player) {
        if (!DeadSpectators.isLiving(player)) return PartyRow.State.DEAD;
        if (atSpot(player)) return PartyRow.State.AT_SPOT;
        if (NapEligibility.hostilesNearby(player, player.blockPosition())) return PartyRow.State.MOBS;
        return OFF_GROUND.getOrDefault(player.getUUID(), 0) >= AIR_TICKS ? PartyRow.State.IN_AIR : PartyRow.State.SAFE;
    }

    /**
     * Whether {@code player}, not ready as the save goes ahead, is saved all the same: only being in the air
     * stands against them, and not for long.
     */
    static boolean savedAtTheEnd(ServerPlayer player) {
        return savedAtTheEnd(of(player), OFF_GROUND.getOrDefault(player.getUUID(), 0));
    }

    /** Pure, for tests. */
    static boolean savedAtTheEnd(PartyRow.State state, int ticksOffGround) {
        return state.ready() || (state == PartyRow.State.IN_AIR && ticksOffGround < LATE_JUMP_TICKS);
    }

    /** Which of the three works where {@code player} is. */
    static PartyRow.Place placeOf(ServerPlayer player) {
        BlockPos pos = player.blockPosition();
        if (HostileBandBeds.anchorWorks(player.serverLevel(), pos)) return PartyRow.Place.ANCHOR;
        if (HostileBandBeds.obeliskWorks(player.serverLevel(), pos)) return PartyRow.Place.OBELISK;
        return PartyRow.Place.BED;
    }

    private static boolean atSpot(ServerPlayer player) {
        if (player.isSleeping()) return true;
        BlockPos spot = SPOTS.get(player.getUUID());
        if (spot == null) return false;
        if (NapEligibility.spotWorks(player.serverLevel(), spot)) {
            Vec3 there = NapEligibility.worldSpot(player.serverLevel(), spot);
            if (there != null && there.distanceToSqr(player.position()) <= SPOT_RANGE_SQ) return true;
        }
        SPOTS.remove(player.getUUID());
        return false;
    }

    /** Once a tick for every player, whether or not anyone is saving. */
    static void track(ServerPlayer player) {
        boolean ground = player.onGround() || player.isSleeping() || player.isInWater()
            || (player.getVehicle() != null && player.getVehicle().onGround());
        if (ground) OFF_GROUND.remove(player.getUUID());
        else OFF_GROUND.merge(player.getUUID(), 1, Integer::sum);
    }

    static void forget(UUID player) {
        SPOTS.remove(player);
        OFF_GROUND.remove(player);
    }

    static void clear() {
        SPOTS.clear();
        OFF_GROUND.clear();
    }
}
