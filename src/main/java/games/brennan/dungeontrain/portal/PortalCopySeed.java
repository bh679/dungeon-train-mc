package games.brennan.dungeontrain.portal;

import java.util.Objects;

/**
 * The seed index one copy of a repeating room rolls its blocks, mobs and loot from.
 *
 * <p>This used to be {@code Objects.hash(base, x, z)}, which is {@code 31 * (31 * … + x) + z}: one
 * step along and 31 steps back sideways cancel out, so the copies at {@code (0, 0)} and
 * {@code (1, -31)} were the same room block for block and chest for chest. Neighbouring carriages
 * overlapped the same way.</p>
 *
 * <p>Here the tile is packed into 32 bits and put through steps that can each be undone, so two
 * tiles of one room (the arrival room aside) can only share an index when they are 65,536 apart on
 * an axis. It stays a pure function of <i>where</i>: a copy stamped again rolls what it rolled before.</p>
 */
public final class PortalCopySeed {

    private static final int TILE_BITS = 16;
    private static final int TILE_MASK = (1 << TILE_BITS) - 1;

    private PortalCopySeed() {}

    /**
     * The index the copy at {@code tile} rolls from, {@code base} being its room's own index. The
     * arrival room keeps the value it always had, so existing worlds do not see it change.
     */
    public static int indexFor(int base, PortalRoomTiling.Tile tile) {
        if (PortalRoomTiling.Tile.BASE.equals(tile)) return Objects.hash(base, 0, 0);
        int packed = ((tile.x() & TILE_MASK) << TILE_BITS) | (tile.z() & TILE_MASK);
        return scramble(scramble(base) ^ packed);
    }

    /** MurmurHash3's 32-bit finaliser: every input gives a different output. */
    private static int scramble(int value) {
        int h = value;
        h ^= h >>> 16;
        h *= 0x85ebca6b;
        h ^= h >>> 13;
        h *= 0xc2b2ae35;
        h ^= h >>> 16;
        return h;
    }
}
