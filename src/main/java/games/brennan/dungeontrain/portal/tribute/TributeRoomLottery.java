package games.brennan.dungeontrain.portal.tribute;

import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Random;

/**
 * Whose room a pair that rolled {@value TributeRooms#TEMPLATE} stands: a seeded draw among the rooms this
 * server has saved, so the same pair in the same world answers the same owner every time it is
 * stamped, and a relocation never swaps the room out from under somebody.
 *
 * <p>Pure: the candidates go in sorted by the caller, the pick comes out.</p>
 *
 * <p>Whether a pair stands a stranger's room instead ({@link FoundTributeRooms}) is rolled first ({@link #isStranger}).</p>
 */
public final class TributeRoomLottery {

    /** Strangers' rooms count as this many beside one for each room saved here: 3 in 4 for a player on their own. */
    static final int STRANGER_SHARES = 3;

    private TributeRoomLottery() {}

    /** Whether {@code pairKey} stands a stranger's room, on a computer holding {@code localRooms} rooms to draw from. */
    public static boolean isStranger(long worldSeed, int pairKey, int localRooms) {
        long seed = worldSeed ^ (pairKey * 0x9E3779B97F4A7C15L) ^ 0x53545247L;
        return new Random(seed).nextInt(localRooms + STRANGER_SHARES) < STRANGER_SHARES;
    }

    /** The owner (dashless uuid) for {@code pairKey}, or null when there is nobody to draw. */
    @Nullable
    public static String pick(long worldSeed, int pairKey, List<String> owners) {
        if (owners.isEmpty()) return null;
        long seed = worldSeed ^ (pairKey * 0x9E3779B97F4A7C15L) ^ 0x484F4D45L;
        return owners.get(new Random(seed).nextInt(owners.size()));
    }
}
