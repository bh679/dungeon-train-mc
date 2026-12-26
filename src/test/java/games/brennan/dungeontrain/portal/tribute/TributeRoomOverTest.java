package games.brennan.dungeontrain.portal.tribute;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What counts as over the top of a tribute room on the train ({@link TributeRoomRegistry#isOver}). */
class TributeRoomOverTest {

    private static final int BEDROCK = 0;
    private static final BoundingBox ROOM = new BoundingBox(10, -60, 20, 20, -50, 32);

    @Test
    void startsOnTheRowAboveTheTopOne() {
        assertFalse(TributeRoomRegistry.isOver(ROOM, new BlockPos(15, -50, 25), BEDROCK), "the top row is saved");
        assertTrue(TributeRoomRegistry.isOver(ROOM, new BlockPos(15, -49, 25), BEDROCK));
        assertTrue(TributeRoomRegistry.isOver(ROOM, new BlockPos(15, -1, 25), BEDROCK));
    }

    @Test
    void neverReachesTheWorldAboveTheBedrock() {
        assertFalse(TributeRoomRegistry.isOver(ROOM, new BlockPos(15, 0, 25), BEDROCK));
        assertFalse(TributeRoomRegistry.isOver(ROOM, new BlockPos(15, 70, 25), BEDROCK));
    }

    @Test
    void onlyStraightAboveTheRoom() {
        assertTrue(TributeRoomRegistry.isOver(ROOM, new BlockPos(10, -49, 20), BEDROCK));
        assertTrue(TributeRoomRegistry.isOver(ROOM, new BlockPos(20, -49, 32), BEDROCK));
        assertFalse(TributeRoomRegistry.isOver(ROOM, new BlockPos(9, -49, 25), BEDROCK));
        assertFalse(TributeRoomRegistry.isOver(ROOM, new BlockPos(15, -49, 33), BEDROCK));
    }

    @Test
    void aRoomInTheAtticHasNoBedrockOverIt() {
        BoundingBox attic = new BoundingBox(10, 200, 20, 20, 210, 32);
        assertTrue(TributeRoomRegistry.isOver(attic, new BlockPos(15, 211, 25), BEDROCK));
        assertFalse(TributeRoomRegistry.isOver(attic, new BlockPos(15, 199, 25), BEDROCK));
    }
}
