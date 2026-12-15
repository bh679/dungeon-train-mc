package games.brennan.dungeontrain.tribute;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import org.junit.jupiter.api.Test;

import java.util.function.Predicate;

import static org.junit.jupiter.api.Assertions.*;

class TributeRoomHoppersTest {

    private static final BoundingBox ROOM = new BoundingBox(0, 0, 0, 9, 5, 9);
    private static final Predicate<BlockPos> IN_ROOM = ROOM::isInside;

    @Test
    void hopperInsideALiveRoomIsFrozen() {
        assertTrue(TributeRoomHoppers.frozen(IN_ROOM, new BlockPos(4, 1, 4), Direction.DOWN));
    }

    @Test
    void hopperBelowTheRoomCannotPullFromIt() {
        assertTrue(TributeRoomHoppers.frozen(IN_ROOM, new BlockPos(4, -1, 4), Direction.DOWN));
    }

    @Test
    void hopperBesideTheRoomCannotPushIntoIt() {
        assertTrue(TributeRoomHoppers.frozen(IN_ROOM, new BlockPos(10, 2, 4), Direction.WEST));
        assertFalse(TributeRoomHoppers.frozen(IN_ROOM, new BlockPos(10, 2, 4), Direction.EAST));
    }

    @Test
    void hopperAwayFromAnyRoomWorks() {
        assertFalse(TributeRoomHoppers.frozen(IN_ROOM, new BlockPos(40, 2, 40), Direction.DOWN));
        assertFalse(TributeRoomHoppers.frozen(p -> false, new BlockPos(4, 1, 4), Direction.DOWN));
    }

    @Test
    void onlyTheHopperUnderTheVisitedEnderChestIsFast() {
        BlockPos enderChest = new BlockPos(5, 5, 11);
        assertTrue(TributeRoomHoppers.fast(enderChest::equals, enderChest.below()));
        assertFalse(TributeRoomHoppers.fast(enderChest::equals, enderChest.below(2)));
        assertFalse(TributeRoomHoppers.fast(enderChest::equals, enderChest.above()));
        assertFalse(TributeRoomHoppers.fast(enderChest::equals, enderChest.north()));
        assertFalse(TributeRoomHoppers.fast(p -> false, enderChest.below()));
    }

    @Test
    void fastIsTwiceVanillaSpeed() {
        assertEquals(4, TributeRoomHoppers.FAST_COOLDOWN_TICKS);
    }
}
