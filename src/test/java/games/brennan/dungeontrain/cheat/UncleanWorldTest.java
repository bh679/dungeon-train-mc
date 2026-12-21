package games.brennan.dungeontrain.cheat;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtIo;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Telling a world that never finished saving from one that did, by its own files. */
class UncleanWorldTest {

    private static final UUID PLAYER = new UUID(1, 2);

    @TempDir
    Path world;

    private Path data() {
        return world.resolve(UncleanWorld.DATA_DIR);
    }

    private CompoundTag open(long nowMs, boolean hadBadge) {
        return UncleanWorld.open(data(), nowMs, () -> hadBadge);
    }

    @Test
    void aWorldThatStopsProperlyIsNeverFlagged() {
        for (int i = 0; i < 3; i++) {
            assertNull(open(1, false));
            UncleanWorld.close(data());
        }
        assertFalse(UncleanWorld.wasReopened(world));
    }

    @Test
    void aWorldThatNeverStoppedIsFlaggedOnceReopened() {
        assertNull(open(1, false));
        assertFalse(UncleanWorld.wasReopened(world), "only just crashed: a crash rest from it is still a clean run");
        assertNotNull(open(2, false));
        assertTrue(UncleanWorld.wasReopened(world));
    }

    @Test
    void itStaysFlaggedAfterAProperStopAndKeepsTheFirstTime() {
        open(1, false);
        open(2, false);
        UncleanWorld.close(data());
        assertEquals(2, open(3, false).getLong("since"));
        assertEquals(2, open(4, false).getLong("since"), "quitting again doesn't start the list over");
    }

    @Test
    void theSalvageCardFlagsAWorldFromAnOlderVersion() {
        UncleanWorld.markUnfinished(world);
        assertNotNull(open(5, false));
    }

    @Test
    void aBrokenRecordStillCounts() throws Exception {
        Files.createDirectories(data());
        Files.writeString(data().resolve(UncleanWorld.RECORD), "not nbt");
        assertNotNull(open(6, false));
    }

    @Test
    void aFreePlayRunIsRememberedFromTheFirstReopening() {
        open(1, true);
        assertTrue(open(2, true).getBoolean("wasFreePlay"));
        assertTrue(open(3, false).getBoolean("wasFreePlay"), "for good, whatever changes later");
        assertTrue(UncleanWorld.wasFreePlayRun(world, PLAYER));
    }

    @Test
    void aRankedRunStaysRankedHoweverOftenItIsReopened() {
        open(1, false);
        for (int i = 2; i < 5; i++) assertFalse(open(i, false).getBoolean("wasFreePlay"));
        assertFalse(UncleanWorld.wasFreePlayRun(world, PLAYER));
    }

    @Test
    void aRunThatTurnedFreePlayAfterAReopeningIsRememberedAtTheNext() throws Exception {
        open(1, false);
        open(2, false);
        wearBadge();
        assertTrue(UncleanWorld.wasFreePlayRun(world, PLAYER), "a crash rest sees it straight away");
        assertTrue(open(3, true).getBoolean("wasFreePlay"));
    }

    @Test
    void anOlderVersionsBadgeIsNotBelievedUntilTheWorldStopsProperly() throws Exception {
        CompoundTag old = new CompoundTag();
        old.putLong("since", 1);
        Files.createDirectories(data());
        NbtIo.writeCompressed(old, data().resolve(UncleanWorld.RECORD));
        UncleanWorld.markUnfinished(world);
        wearBadge();
        assertFalse(UncleanWorld.wasFreePlayRun(world, PLAYER), "that version put it on every reopened world");
        assertFalse(open(2, true).getBoolean("wasFreePlay"));
        assertFalse(open(3, true).getBoolean("wasFreePlay"), "crashed before the badge could come off");
        UncleanWorld.close(data());
        assertTrue(UncleanWorld.wasFreePlayRun(world, PLAYER), "saved by this version, so it means something");
    }

    @Test
    void onlyWhatHappenedOnTheOlderVersionCountsAsHeld() throws Exception {
        CompoundTag old = new CompoundTag();
        old.putLong("since", 100);
        Files.createDirectories(data());
        NbtIo.writeCompressed(old, data().resolve(UncleanWorld.RECORD));
        open(200, false);
        UncleanWorld.close(data());
        CompoundTag now = open(300, false);
        assertFalse(UncleanWorld.wasHeld(now, 99), "before it was reopened: a Ranked run's");
        assertTrue(UncleanWorld.wasHeld(now, 150));
        assertFalse(UncleanWorld.wasHeld(now, 200), "since the update it is Ranked again");
        assertFalse(UncleanWorld.wasHeld(null, 150));
    }

    @Test
    void aWorldFirstReopenedOnThisVersionWasNeverHeld() {
        open(100, false);
        CompoundTag now = open(200, false);
        assertFalse(UncleanWorld.wasHeld(now, 250));
    }

    @Test
    void anOlderVersionsFreePlayRunStaysFreePlay() throws Exception {
        CompoundTag old = new CompoundTag();
        old.putLong("since", 1);
        old.putBoolean("wasFreePlay", true);
        Files.createDirectories(data());
        NbtIo.writeCompressed(old, data().resolve(UncleanWorld.RECORD));
        assertTrue(open(2, false).getBoolean("wasFreePlay"));
        assertTrue(UncleanWorld.wasFreePlayRun(world, PLAYER));
    }

    @Test
    void aBrokenRecordDoesNotReadTheBadgeAgain() throws Exception {
        Files.createDirectories(data());
        Files.writeString(data().resolve(UncleanWorld.RECORD), "not nbt");
        assertFalse(open(1, true).getBoolean("wasFreePlay"));
    }

    @Test
    void beforeAnyReopeningTheBadgeAnswers() throws Exception {
        assertFalse(UncleanWorld.wasFreePlayRun(world, PLAYER));
        wearBadge();
        assertTrue(UncleanWorld.wasFreePlayRun(world, PLAYER));
    }

    private void wearBadge() throws Exception {
        CompoundTag effect = new CompoundTag();
        effect.putString("id", "dungeontrain:free_play");
        ListTag effects = new ListTag();
        effects.add(effect);
        CompoundTag player = new CompoundTag();
        player.put("active_effects", effects);
        Path dir = Files.createDirectories(world.resolve("playerdata"));
        NbtIo.writeCompressed(player, dir.resolve(PLAYER + ".dat"));
    }
}
