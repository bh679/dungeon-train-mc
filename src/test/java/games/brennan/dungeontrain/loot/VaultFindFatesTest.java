package games.brennan.dungeontrain.loot;

import games.brennan.dungeontrain.loot.VaultFindReportQueue.Report;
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

    private static Report loss(UUID claim, UUID who, String name) {
        return new Report(UUID.randomUUID(), "minecraft:mace", claim, VaultFindEvent.BURNED, who, name, 1_000L);
    }

    @Test
    void theCauseDecidesTheFate() {
        assertEquals(VaultFindEvent.BURNED, VaultFindFates.onDamage(true));
        assertEquals(VaultFindEvent.DESTROYED, VaultFindFates.onDamage(false));
        assertEquals(VaultFindEvent.LOST, VaultFindFates.onGone(true, false));
        assertEquals(VaultFindEvent.LOST, VaultFindFates.onGone(false, true));
        assertNull(VaultFindFates.onGone(false, false));      // picked up, or cleared away: not lost
    }

    @Test
    void aReportIsSentUntilTheRelayAnswersIt() {
        assertTrue(VaultFindReports.settles(200));
        assertTrue(VaultFindReports.settles(400));
        for (int retry : new int[] {0, 404, 408, 429, 500, 503}) assertFalse(VaultFindReports.settles(retry));
        assertTrue(VaultFindReports.due(5L, null));
        assertFalse(VaultFindReports.due(5L, 4L));
        assertTrue(VaultFindReports.due(4L + VaultFindReports.RETRY_MS, 4L));
    }

    @Test
    void waitingReportsSurviveASaveWithOrWithoutAPlayer() {
        VaultFindReportQueue queue = VaultFindReportQueue.empty();
        Report known = loss(CLAIM, ADA, "Ada");
        Report unknown = loss(CLAIM, null, "");
        Report old = loss(null, ADA, "Ada");
        queue.add(known);
        queue.add(unknown);
        queue.add(old);
        VaultFindReportQueue back = VaultFindReportQueue.load(queue.save(new CompoundTag(), null));
        assertEquals(List.of(known, unknown, old), back.waiting());
        back.remove(unknown.id());
        assertEquals(List.of(known, old), back.waiting());
    }

    @Test
    void theOldestReportGoesWhenTheQueueIsFull() {
        VaultFindReportQueue queue = VaultFindReportQueue.empty();
        Report first = loss(CLAIM, ADA, "Ada");
        queue.add(first);
        for (int i = 0; i < VaultFindReportQueue.MAX_WAITING; i++) queue.add(loss(CLAIM, ADA, "Ada"));
        assertEquals(VaultFindReportQueue.MAX_WAITING, queue.waiting().size());
        assertFalse(queue.waiting().contains(first));
    }
}
