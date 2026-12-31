package games.brennan.dungeontrain.train.chatplant;

import games.brennan.dungeontrain.chat.ChatSpawn;
import games.brennan.dungeontrain.train.CarriageDims;
import games.brennan.dungeontrain.train.chatplant.ChatPlantQueue.Standing;
import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class ChatPlantQueueTest {

    private static final UUID TRAIN = new UUID(0, 1);

    @Test
    @DisplayName("one plant per sender until theirs is passed; others are not held up")
    void onePerSender() {
        ChatPlantQueue queue = new ChatPlantQueue();
        assertTrue(queue.offer("a", "A", ChatSpawn.ROSE));
        assertFalse(queue.offer("a", "A", ChatSpawn.TULIP), "still waiting");
        assertTrue(queue.offer("b", "B", ChatSpawn.TULIP));
        assertFalse(queue.offer(" ", "", ChatSpawn.TULIP), "nobody");

        queue.planted(queue.waiting().getFirst(), new Standing(TRAIN, 6, 1, BlockPos.ZERO, false));
        assertEquals("b", queue.waiting().getFirst().sender());
        assertFalse(queue.offer("a", "A", ChatSpawn.TULIP), "standing");
        queue.release(s -> s.passedBy(TRAIN, 3, 100));
        assertFalse(queue.offer("a", "A", ChatSpawn.TULIP), "still ahead");
        queue.release(s -> s.passedBy(TRAIN, 9, 0));
        assertTrue(queue.offer("a", "A", ChatSpawn.TULIP), "passed");
    }

    @Test
    @DisplayName("passed: by group, by position in the same group, either way along the train, or on another train")
    void passed() {
        Standing forward = new Standing(TRAIN, 6, 1, new BlockPos(20, 1, 3), false);
        assertFalse(forward.passedBy(TRAIN, 6, 20.5));
        assertTrue(forward.passedBy(TRAIN, 6, 22));
        assertTrue(forward.passedBy(TRAIN, 9, 0));
        Standing back = new Standing(TRAIN, -6, -1, new BlockPos(20, 1, 3), false);
        assertFalse(back.passedBy(TRAIN, -3, 0));
        assertFalse(back.passedBy(TRAIN, -6, 25));
        assertTrue(back.passedBy(TRAIN, -6, 18));
        assertTrue(back.passedBy(TRAIN, -9, 40));
        assertTrue(forward.passedBy(new UUID(0, 2), 0, 0));
    }

    @Test
    @DisplayName("no more than the limit at once")
    void limit() {
        ChatPlantQueue queue = new ChatPlantQueue();
        for (int i = 0; i < ChatPlantQueue.MAX; i++) assertTrue(queue.offer("s" + i, "", ChatSpawn.ROSE));
        assertFalse(queue.offer("late", "", ChatSpawn.ROSE));
    }

    @Test
    @DisplayName("soil is looked for in five carriages, counted from the nearest one, both ways")
    void reach() {
        assertTrue(ChatPlantGrower.inReach(6, 10, 1));
        assertFalse(ChatPlantGrower.inReach(6, 11, 1));
        assertTrue(ChatPlantGrower.inReach(-4, -8, -1));
        assertFalse(ChatPlantGrower.inReach(-4, -9, -1));
    }

    @Test
    @DisplayName("one snowman for a whole chat every five minutes")
    void snowman() {
        assertTrue(ChatPlantGrower.snowmanDue(null, 0));
        assertFalse(ChatPlantGrower.snowmanDue(100, 100 + 5 * 60 * 20 - 1));
        assertTrue(ChatPlantGrower.snowmanDue(100, 100 + 5 * 60 * 20));
        assertEquals(0, ChatPlantGrower.snowmanTicksLeft(null, 50));
        assertEquals(5000, ChatPlantGrower.snowmanTicksLeft(100, 1100));
        assertEquals(0, ChatPlantGrower.snowmanTicksLeft(100, 99999));
    }

    @Test
    @DisplayName("a pot stands by a side wall, never in the way through or at a door")
    void pots() {
        CarriageDims dims = CarriageDims.DEFAULT;
        assertTrue(PlantSpots.isPotCell(dims, 4, 1));
        assertTrue(PlantSpots.isPotCell(dims, 4, dims.width() - 2));
        assertFalse(PlantSpots.isPotCell(dims, 4, dims.width() / 2));
        assertFalse(PlantSpots.isPotCell(dims, 1, 1));
        assertFalse(PlantSpots.isPotCell(dims, dims.length() - 2, 1));
        assertFalse(PlantSpots.isPotCell(dims, -1, 1));
    }
}
