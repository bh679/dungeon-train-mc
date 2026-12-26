package games.brennan.dungeontrain.portal.tribute;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * A visit whose key changes (Free Play, another difficulty) is recorded where an earlier visit's room may be
 * waiting to be saved. That room is moved out of the way and waits again once the visit's own record is gone.
 */
class TributeVisitMakeWayTest {

    private static final UUID PLAYER = UUID.fromString("00000000-0000-0000-0000-0000000000aa");
    private static final UUID OTHER = UUID.fromString("00000000-0000-0000-0000-0000000000bb");
    private static final String FREE_PLAY = TributeRoomKeys.FREE_PLAY;

    @TempDir
    Path dir;
    private TributeVisitRecordStore records;

    @BeforeEach
    void setUp() {
        records = new TributeVisitRecordStore(dir);
    }

    private static TributeVisitRecord visit(String key) {
        TributeVisitRecord.Visit at = new TributeVisitRecord.Visit("world", "", "minecraft:overworld", 1, 2, 3, 0);
        return TributeVisitRecord.of(PLAYER, key, "slot", at, new CompoundTag(), new ListTag(), new ListTag(),
            new ListTag(), new ListTag(), new CompoundTag());
    }

    private static TributeVisitRecord room(UUID player, String key, String what) {
        CompoundTag room = new CompoundTag();
        room.putString("what", what);
        return TributeVisitRecord.roomOnly(player, key, room);
    }

    private String waiting(String key) {
        return records.read(PLAYER, key).filter(TributeVisitRecord::roomOnly).map(r -> r.room().getString("what")).orElse("none");
    }

    private List<String> files() throws IOException {
        try (Stream<Path> files = Files.list(dir)) {
            return files.map(f -> f.getFileName().toString().substring(37)).sorted().toList();
        }
    }

    @Test
    @DisplayName("a visit that turns Free Play leaves the Free Play room waiting as it was")
    void turnedFreePlay() throws IOException {
        records.write(room(PLAYER, FREE_PLAY, "diamond"));
        TributeVisitRecord hard = visit("hard");
        TributeVisitRecord freePlay = visit(FREE_PLAY);
        assertTrue(TributeVisitCheckpoints.record(records, null, hard));
        assertEquals("diamond", waiting(FREE_PLAY), "nothing changed yet");
        assertTrue(TributeVisitCheckpoints.record(records, hard, freePlay));
        assertEquals(List.of("freeplay.nbt", "freeplay.waiting"), files(), "the visit's own record is the one put back after a crash");
        assertEquals(freePlay.id(), records.read(PLAYER, FREE_PLAY).orElseThrow().id());

        TributeVisitCheckpoints.settle(records, PLAYER, freePlay, null);
        assertEquals("diamond", waiting(FREE_PLAY));
        assertEquals(List.of(FREE_PLAY), records.roomOnlyKeys(PLAYER), "the next login writes it");
        assertEquals(List.of("freeplay.nbt"), files());
    }

    @Test
    @DisplayName("later records of the same visit replace the one before, and move nothing")
    void sameKey() throws IOException {
        TributeVisitRecord first = visit("hard");
        TributeVisitRecord second = visit("hard");
        TributeVisitCheckpoints.record(records, null, first);
        TributeVisitCheckpoints.record(records, first, second);
        assertEquals(second.id(), records.read(PLAYER, "hard").orElseThrow().id());
        assertEquals(List.of("hard.nbt"), files());
    }

    @Test
    @DisplayName("a visit stood again after a crash replaces its own record")
    void stoodAgain() throws IOException {
        records.write(visit("hard"));
        TributeVisitRecord again = visit("hard");
        assertTrue(TributeVisitCheckpoints.record(records, null, again));
        assertEquals(again.id(), records.read(PLAYER, "hard").orElseThrow().id());
        assertEquals(List.of("hard.nbt"), files(), "what was carried is never kept a second time");
    }

    @Test
    @DisplayName("a crash before the visit's record is written: the room is brought back")
    void crashBetween() throws IOException {
        records.write(room(PLAYER, FREE_PLAY, "diamond"));
        records.makeWay(visit(FREE_PLAY));
        assertEquals(List.of("freeplay.waiting"), files());
        records.bringBack(PLAYER);
        assertEquals("diamond", waiting(FREE_PLAY));
    }

    @Test
    @DisplayName("a crash mid-visit: the visit's record is not touched, and the room waits until that is put back")
    void crashAfter() throws IOException {
        records.write(room(PLAYER, FREE_PLAY, "diamond"));
        TributeVisitRecord freePlay = visit(FREE_PLAY);
        TributeVisitCheckpoints.record(records, visit("hard"), freePlay);
        records.bringBack(PLAYER);
        assertEquals(freePlay.id(), records.read(PLAYER, FREE_PLAY).orElseThrow().id());
        assertEquals(List.of("freeplay.nbt", "freeplay.waiting"), files());
        assertTrue(records.markRestored(freePlay));
        records.bringBack(PLAYER);
        assertEquals("diamond", waiting(FREE_PLAY));
    }

    @Test
    @DisplayName("the visit's own room fails to save under the key it began with: both rooms wait")
    void bothWait() throws IOException {
        records.write(room(PLAYER, FREE_PLAY, "diamond"));
        TributeVisitRecord freePlay = visit(FREE_PLAY);
        TributeVisitCheckpoints.record(records, visit("hard"), freePlay);
        TributeRoomBlob base = new TributeRoomBlob(TributeRoomStore.dashless(PLAYER), "Sam", new CompoundTag(), 1, 10L, "hard");
        TributeVisitCheckpoints.settle(records, PLAYER, freePlay, TributeVisitSave.of(false, base, base));
        assertEquals(List.of(FREE_PLAY, "hard"), records.roomOnlyKeys(PLAYER));
        assertEquals("diamond", waiting(FREE_PLAY));
        assertEquals(List.of("freeplay.nbt", "hard.nbt"), files());
    }

    @Test
    @DisplayName("two rooms to move out of the way under one key: the later waits, the older is kept aside")
    void twoWaiting() throws IOException {
        records.write(room(PLAYER, FREE_PLAY, "older"));
        records.makeWay(visit(FREE_PLAY));
        records.write(room(PLAYER, FREE_PLAY, "later"));
        records.makeWay(visit(FREE_PLAY));
        assertEquals(2, files().size());
        assertTrue(files().stream().anyMatch(n -> n.endsWith(".unused")));
        records.bringBack(PLAYER);
        assertEquals("later", waiting(FREE_PLAY));
    }

    @Test
    @DisplayName("another player's room is left where it is")
    void otherPlayer() {
        records.write(room(OTHER, FREE_PLAY, "theirs"));
        records.makeWay(TributeVisitRecord.roomOnly(OTHER, FREE_PLAY, new CompoundTag()));
        records.bringBack(PLAYER);
        assertFalse(records.has(OTHER, FREE_PLAY));
        records.bringBack(OTHER);
        assertTrue(records.has(OTHER, FREE_PLAY));
    }
}
