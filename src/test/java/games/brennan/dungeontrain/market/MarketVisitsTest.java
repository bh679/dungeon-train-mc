package games.brennan.dungeontrain.market;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.player.Player;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MarketVisitsTest {

    private static CompoundTag visit(String id) {
        CompoundTag t = new CompoundTag();
        t.putString("visitId", id);
        return t;
    }

    // ---- the visit tag ----

    @Test
    void theVisitIsKeptWhereItSurvivesDeath() {
        CompoundTag root = new CompoundTag();
        MarketVisits.writeTag(root, visit("v1"));
        assertFalse(root.contains(MarketVisits.TAG));
        assertEquals("v1", root.getCompound(Player.PERSISTED_NBT_TAG).getCompound(MarketVisits.TAG).getString("visitId"));
        assertEquals("v1", MarketVisits.readTag(root).getString("visitId"));
    }

    @Test
    void aVisitSavedAtTheRootMovesOver() {
        CompoundTag root = new CompoundTag();
        root.put(MarketVisits.TAG, visit("old"));
        CompoundTag read = MarketVisits.readTag(root);
        assertNotNull(read);
        assertEquals("old", read.getString("visitId"));
        assertFalse(root.contains(MarketVisits.TAG));
        assertTrue(root.getCompound(Player.PERSISTED_NBT_TAG).contains(MarketVisits.TAG));
    }

    @Test
    void theNewerCopyWinsOverAnOldRootOne() {
        CompoundTag root = new CompoundTag();
        MarketVisits.writeTag(root, visit("new"));
        root.put(MarketVisits.TAG, visit("old"));
        assertEquals("new", MarketVisits.readTag(root).getString("visitId"));
        assertFalse(root.contains(MarketVisits.TAG));
    }

    @Test
    void removingClearsBothPlaces() {
        CompoundTag root = new CompoundTag();
        MarketVisits.writeTag(root, visit("v"));
        root.put(MarketVisits.TAG, visit("old"));
        MarketVisits.removeTag(root);
        assertNull(MarketVisits.readTag(root));
    }

    @Test
    void otherPersistedDataIsLeftAlone() {
        CompoundTag root = new CompoundTag();
        CompoundTag persisted = new CompoundTag();
        persisted.putFloat("dungeontrain_sprint_fly_boost", 2f);
        root.put(Player.PERSISTED_NBT_TAG, persisted);
        MarketVisits.writeTag(root, visit("v"));
        MarketVisits.removeTag(root);
        assertEquals(2f, root.getCompound(Player.PERSISTED_NBT_TAG).getFloat("dungeontrain_sprint_fly_boost"));
    }

    // ---- what became of traders ----

    private static final long RUN = 7L;
    private static final UUID CARRIAGE = UUID.randomUUID();

    @Test
    void aDespawnedTraderIsGone() {
        MarketVisits.Fates f = new MarketVisits.Fates();
        UUID t = UUID.randomUUID();
        f.markGone(t);
        assertTrue(f.isGone(t, RUN, (s, id) -> true));
        assertFalse(f.isGone(UUID.randomUUID(), RUN, (s, id) -> true));
    }

    @Test
    void aSweptTraderIsNotGoneWhileTheirSnapshotHoldsThem() {
        MarketVisits.Fates f = new MarketVisits.Fates();
        UUID t = UUID.randomUUID();
        f.markSwept(t, new MarketVisits.Fates.Swept("minecraft:overworld", CARRIAGE, RUN));
        assertFalse(f.isGone(t, RUN, (s, id) -> true));
        assertTrue(f.isGone(t, RUN, (s, id) -> false));
    }

    @Test
    void aTraderSweptInAnEarlierRunIsGone() {
        MarketVisits.Fates f = new MarketVisits.Fates();
        UUID t = UUID.randomUUID();
        f.markSwept(t, new MarketVisits.Fates.Swept("minecraft:overworld", CARRIAGE, RUN));
        assertTrue(f.isGone(t, RUN + 1, (s, id) -> true));
    }

    @Test
    void aSweepFromAnUnknownCarriageWaitsForARestart() {
        MarketVisits.Fates f = new MarketVisits.Fates();
        UUID t = UUID.randomUUID();
        f.markSwept(t, new MarketVisits.Fates.Swept("minecraft:overworld", null, RUN));
        assertFalse(f.isGone(t, RUN, (s, id) -> false));
        assertTrue(f.isGone(t, RUN + 1, (s, id) -> false));
    }

    @Test
    void aTraderBackInTheWorldIsNotGone() {
        MarketVisits.Fates f = new MarketVisits.Fates();
        UUID swept = UUID.randomUUID();
        UUID gone = UUID.randomUUID();
        f.markSwept(swept, new MarketVisits.Fates.Swept("minecraft:overworld", CARRIAGE, RUN));
        f.markGone(gone);
        assertTrue(f.joined(swept));
        assertTrue(f.joined(gone));
        assertFalse(f.joined(gone));
        assertFalse(f.isGone(swept, RUN + 1, (s, id) -> false));
        assertFalse(f.isGone(gone, RUN, (s, id) -> false));
    }

    @Test
    void theRecordKeepsTheNewest() {
        MarketVisits.Fates f = new MarketVisits.Fates();
        UUID first = UUID.randomUUID();
        f.markGone(first);
        for (int i = 0; i < MarketVisits.MAX_TRADERS; i++) f.markGone(UUID.randomUUID());
        assertEquals(MarketVisits.MAX_TRADERS, f.goneCount());
        assertFalse(f.isGone(first, RUN, (s, id) -> true));
    }

    @Test
    void theRecordSurvivesASave() {
        MarketVisits.Fates f = new MarketVisits.Fates();
        UUID gone = UUID.randomUUID();
        UUID swept = UUID.randomUUID();
        f.markGone(gone);
        f.markSwept(swept, new MarketVisits.Fates.Swept("minecraft:the_nether", CARRIAGE, RUN));
        MarketVisits.Fates back = MarketVisits.Fates.load(f.save());
        assertTrue(back.isGone(gone, RUN, (s, id) -> true));
        assertFalse(back.isGone(swept, RUN, (s, id) -> true));
        assertTrue(back.isGone(swept, RUN + 1, (s, id) -> true));
        assertEquals(1, back.sweptCount());
    }
}
