package games.brennan.dungeontrain.loot;

import games.brennan.dungeontrain.loot.VaultFindFateQueue.Loss;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** How a number 1 find ended, and the wait for the relay to hear of it. */
class VaultFindFatesTest {

    private static final UUID CLAIM = UUID.randomUUID();
    private static final UUID ADA = UUID.randomUUID();

    private static Loss loss(UUID claim, UUID who, String name) {
        return new Loss(UUID.randomUUID(), "minecraft:mace", claim, VaultFindFate.BURNED, who, name, 1_000L);
    }

    @Test
    void theCauseDecidesTheFate() {
        assertEquals(VaultFindFate.BURNED, VaultFindFates.onDamage(true));
        assertEquals(VaultFindFate.DESTROYED, VaultFindFates.onDamage(false));
        assertEquals(VaultFindFate.LOST, VaultFindFates.onGone(true, false));
        assertEquals(VaultFindFate.LOST, VaultFindFates.onGone(false, true));
        assertNull(VaultFindFates.onGone(false, false));      // picked up, or cleared away: not lost
    }

    @Test
    void aFateKeepsItsNameAsACodeAndAnUnknownOneIsStillGone() {
        for (VaultFindFate f : VaultFindFate.values()) {
            assertEquals(f.code(), VaultFindFate.codeOf(f.wire()));
            assertEquals(f.wire(), VaultFindFate.wireOf(f.code()));
        }
        assertEquals(VaultFindFate.NONE, VaultFindFate.codeOf(""));
        assertEquals("", VaultFindFate.wireOf(VaultFindFate.NONE));
        assertEquals("", VaultFindFate.wireOf(99));
        assertEquals(VaultFindFate.DESTROYED.code(), VaultFindFate.codeOf("eaten"));
    }

    @Test
    void aReportIsSentUntilTheRelayAnswersIt() {
        assertTrue(VaultFindFates.settles(200));
        assertTrue(VaultFindFates.settles(400));
        for (int retry : new int[] {0, 404, 408, 429, 500, 503}) assertFalse(VaultFindFates.settles(retry));
        assertTrue(VaultFindFates.due(5L, null));
        assertFalse(VaultFindFates.due(5L, 4L));
        assertTrue(VaultFindFates.due(4L + VaultFindFates.RETRY_MS, 4L));
    }

    @Test
    void waitingLossesSurviveASaveWithOrWithoutAPlayer() {
        VaultFindFateQueue queue = VaultFindFateQueue.empty();
        Loss known = loss(CLAIM, ADA, "Ada");
        Loss unknown = loss(CLAIM, null, "");
        Loss old = loss(null, ADA, "Ada");
        queue.add(known);
        queue.add(unknown);
        queue.add(old);
        VaultFindFateQueue back = VaultFindFateQueue.load(queue.save(new CompoundTag(), null));
        assertEquals(List.of(known, unknown, old), back.waiting());
        back.remove(unknown.id());
        assertEquals(List.of(known, old), back.waiting());
    }

    @Test
    void theOldestLossGoesWhenTheQueueIsFull() {
        VaultFindFateQueue queue = VaultFindFateQueue.empty();
        Loss first = loss(CLAIM, ADA, "Ada");
        queue.add(first);
        for (int i = 0; i < VaultFindFateQueue.MAX_WAITING; i++) queue.add(loss(CLAIM, ADA, "Ada"));
        assertEquals(VaultFindFateQueue.MAX_WAITING, queue.waiting().size());
        assertFalse(queue.waiting().contains(first));
    }
}
