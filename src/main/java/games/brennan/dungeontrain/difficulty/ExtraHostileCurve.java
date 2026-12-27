package games.brennan.dungeontrain.difficulty;

import net.minecraft.util.RandomSource;

/**
 * How strong the extra mob in a room without hostiles is ({@code train/ExtraHostileSpawner}): the spawn level its
 * gear and buffs are rolled at, always behind the room's own level, by a gap that widens down the train.
 *
 * <p>Brennan's numbers (2026-12-27): levels 1 to 11 are a table; from there a power curve through 2.5 at level 10
 * and 350 at level 500 (46 at 100, 110 at 200). Past 500 the 70% reached there holds, because the curve would
 * overtake the room itself near level 1900.</p>
 */
public final class ExtraHostileCurve {

    /** {@link #spawnLevel} of a room that gets no extra mob at all. */
    public static final int NONE = -1;

    /**
     * Twice the spawn level at room levels 1 to 11. An odd value is a 50:50 roll between the two levels around it,
     * so level 3's 1 is half slimes (0) and half level 1.
     */
    private static final int[] EARLY_DOUBLED = {0, 0, 1, 2, 3, 3, 4, 4, 5, 5, 5};

    private static final double ANCHOR_ROOM_LEVEL = 10.0;
    private static final double ANCHOR_SPAWN_LEVEL = 2.5;
    static final int CURVE_END_ROOM_LEVEL = 500;
    private static final double CURVE_END_SPAWN_LEVEL = 350.0;

    private static final double EXPONENT = Math.log(CURVE_END_SPAWN_LEVEL / ANCHOR_SPAWN_LEVEL)
            / Math.log(CURVE_END_ROOM_LEVEL / ANCHOR_ROOM_LEVEL);
    private static final double SHARE_PAST_END = CURVE_END_SPAWN_LEVEL / CURVE_END_ROOM_LEVEL;

    private ExtraHostileCurve() {}

    /** The extra mob's level in a room at {@code roomLevel}: 0 is a slime, {@link #NONE} below level 1. */
    public static int spawnLevel(int roomLevel, RandomSource rng) {
        if (roomLevel < 1) return NONE;
        if (roomLevel <= EARLY_DOUBLED.length) {
            int doubled = EARLY_DOUBLED[roomLevel - 1];
            return doubled % 2 == 0 ? doubled / 2 : doubled / 2 + rng.nextInt(2);
        }
        if (roomLevel > CURVE_END_ROOM_LEVEL) return (int) Math.round(roomLevel * SHARE_PAST_END);
        return (int) Math.round(ANCHOR_SPAWN_LEVEL * Math.pow(roomLevel / ANCHOR_ROOM_LEVEL, EXPONENT));
    }
}
