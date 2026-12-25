package games.brennan.dungeontrain.portal.tribute;

import games.brennan.dungeontrain.net.relay.RoomRestoreClient;
import games.brennan.dungeontrain.portal.tribute.TributeRoomRestore.Refusal;
import net.minecraft.core.Vec3i;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.TagParser;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Putting a kept room back: what is refused, what is kept, and that nothing is lost on the way. */
final class TributeRoomRestoreTest {

    private static final UUID OWNER = UUID.fromString("7b7774bd-61fc-44b5-9b8b-3f38ce70a443");
    private static final String ID = "7b7774bd61fc44b59b8b3f38ce70a443";
    private static final Vec3i SIZE = new Vec3i(9, 7, 9);
    private static final String HASH = "ab".repeat(32);
    private static final byte[] PNG = {1, 2, 3};
    private static final long NOW = 1_797_000_000_000L;

    @TempDir
    Path dir;

    /** Room files in a temp folder; each step can be made to fail. */
    private final class Disk implements TributeRoomRestore.Disk {
        TributeRoomBlob there;
        boolean keeps = true, writes = true, pictures = true;
        final List<String> done = new ArrayList<>();
        boolean ready = true;

        @Override
        public boolean ready(String owner, String key) {
            return ready;
        }

        @Override
        public TributeRoomBlob load(String owner, String key) {
            return there;
        }

        @Override
        public boolean putAside(String owner, String key, long nowMs) {
            done.add("aside");
            return keeps;
        }

        @Override
        public boolean save(TributeRoomBlob room) {
            done.add("save");
            if (writes) there = room;
            return writes;
        }

        @Override
        public boolean keepPicture(String hash, byte[] png) {
            done.add("picture");
            return pictures;
        }
    }

    private static CompoundTag snapshot(int l, int diamonds) throws Exception {
        return TagParser.parseTag("{v:2,l:" + l + ",h:7,w:9,cells:[{p:[0,0,0],s:{Name:\"minecraft:chest\"},b:{id:\"minecraft:chest\",Items:[{Slot:0b,"
            + "id:\"minecraft:diamond\",count:" + diamonds + "}]}}],ents:[]}");
    }

    private static TributeRoomBlob blob(String owner, String key, int diamonds, int revision) throws Exception {
        return new TributeRoomBlob(owner, "AshSeven", snapshot(9, diamonds), revision, 5L, key);
    }

    private static byte[] file(TributeRoomBlob room) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        NbtIo.writeCompressed(room.encode(), out);
        return out.toByteArray();
    }

    private static String sha(byte[] b) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(b));
    }

    private static TributeRoomRestore.Files files(byte[] room) throws Exception {
        return new TributeRoomRestore.Files(room, sha(room), Map.of(HASH, PNG), Map.of(HASH, sha(PNG)));
    }

    private static Refusal refusal(byte[] room) throws Exception {
        return TributeRoomRestore.check(files(room), OWNER, "hard", SIZE).refusal();
    }

    @Test
    @DisplayName("only the signed file, of this player's room on this difficulty, in today's size")
    void refusals() throws Exception {
        byte[] good = file(blob(ID, "hard", 64, 3));
        assertNull(refusal(good));
        assertNull(refusal(file(blob(ID, "", 64, 3))), "a room from before difficulties were told apart");
        assertEquals(Refusal.BAD_FILE, refusal(new byte[] {1, 2, 3}));
        assertEquals(Refusal.WRONG_PLAYER, refusal(file(blob("1".repeat(32), "hard", 64, 3))));
        assertEquals(Refusal.WRONG_KEY, refusal(file(blob(ID, "freeplay", 64, 3))));
        assertEquals(Refusal.WRONG_SIZE, refusal(file(new TributeRoomBlob(ID, "", snapshot(11, 1), 3, 5L, "hard"))));
        assertEquals(Refusal.SHA_MISMATCH, TributeRoomRestore.check(
            new TributeRoomRestore.Files(good, "0".repeat(64), Map.of(), Map.of()), OWNER, "hard", SIZE).refusal());
        assertEquals(Refusal.SHA_MISMATCH, TributeRoomRestore.check(
            new TributeRoomRestore.Files(good, sha(good), Map.of(HASH, new byte[] {9}), Map.of(HASH, sha(PNG))), OWNER, "hard", SIZE).refusal());
        assertEquals(Refusal.SHA_MISMATCH, TributeRoomRestore.check(
            new TributeRoomRestore.Files(good, sha(good), Map.of(), Map.of(HASH, sha(PNG))), OWNER, "hard", SIZE).refusal(), "a photo's picture missing");
    }

    @Test
    @DisplayName("the old room is kept before the new one is written, less what they already have")
    void puts() throws Exception {
        Disk disk = new Disk();
        disk.there = blob(ID, "hard", 1, 9);
        TributeRoomBlob room = blob(ID, "hard", 64, 3);
        TributeRoomRestore.Outcome got = TributeRoomRestore.apply(disk, files(file(room)), room, "hard", null,
            List.of(TagParser.parseTag("{Items:[{id:\"minecraft:diamond\",count:60}]}")), NOW);
        assertNull(got.refusal());
        assertEquals(60, got.leftOut());
        assertEquals(List.of("picture", "aside", "save"), disk.done);
        assertEquals(snapshot(9, 4), disk.there.snapshot());
        assertEquals(10, disk.there.revision(), "a newer save than either, so an older delta never lands on it");
        assertEquals(NOW, disk.there.savedAtMs());
        assertEquals("hard", disk.there.difficulty());
    }

    @Test
    @DisplayName("nothing replaces a room that could not be kept")
    void failures() throws Exception {
        TributeRoomBlob room = blob(ID, "hard", 64, 3);
        TributeRoomBlob before = blob(ID, "hard", 1, 9);
        Disk disk = new Disk();
        disk.there = before;
        disk.ready = false;
        assertEquals(Refusal.WRITE_FAILED, TributeRoomRestore.apply(disk, files(file(room)), room, "hard", null, List.of(), NOW).refusal());
        assertTrue(disk.done.isEmpty(), "a room of theirs still waits to be saved: nothing is touched");
        disk.ready = true;
        disk.pictures = false;
        assertEquals(Refusal.PICTURES_FAILED, TributeRoomRestore.apply(disk, files(file(room)), room, "hard", null, List.of(), NOW).refusal());
        disk.pictures = true;
        disk.keeps = false;
        assertEquals(Refusal.NOT_KEPT, TributeRoomRestore.apply(disk, files(file(room)), room, "hard", null, List.of(), NOW).refusal());
        assertFalse(disk.done.contains("save"));
        disk.keeps = true;
        disk.writes = false;
        assertEquals(Refusal.WRITE_FAILED, TributeRoomRestore.apply(disk, files(file(room)), room, "hard", null, List.of(), NOW).refusal());
        assertEquals(before, disk.there);
    }

    @Test
    @DisplayName("an edit takes nothing out of the room, whatever they hold")
    void edits() throws Exception {
        Disk disk = new Disk();
        disk.there = blob(ID, "hard", 64, 9);
        TributeRoomBlob edit = blob(ID, "hard", 63, 9);
        TributeRoomRestore.Outcome got = TributeRoomRestore.apply(disk, files(file(edit)), edit, "hard", new RoomRestoreClient.Base(9, 5L),
            List.of(TagParser.parseTag("{Items:[{id:\"minecraft:diamond\",count:60}]}")), NOW);
        assertNull(got.refusal());
        assertEquals(0, got.leftOut());
        assertEquals(List.of("picture", "aside", "save"), disk.done);
        assertEquals(snapshot(9, 63), disk.there.snapshot());
        assertEquals(10, disk.there.revision());
    }

    @Test
    @DisplayName("an edit of any save but the one here changes nothing")
    void editOfAnotherSave() throws Exception {
        TributeRoomBlob edit = blob(ID, "hard", 63, 9);
        for (RoomRestoreClient.Base base : List.of(new RoomRestoreClient.Base(8, 5L), new RoomRestoreClient.Base(10, 5L), new RoomRestoreClient.Base(9, 6L))) {
            Disk disk = new Disk();
            TributeRoomBlob before = blob(ID, "hard", 64, 9);
            disk.there = before;
            assertEquals(Refusal.CHANGED, TributeRoomRestore.apply(disk, files(file(edit)), edit, "hard", base, List.of(), NOW).refusal());
            assertEquals(List.of(), disk.done);
            assertEquals(before, disk.there);
        }
        Disk none = new Disk();
        assertEquals(Refusal.CHANGED, TributeRoomRestore.apply(none, files(file(edit)), edit, "hard", new RoomRestoreClient.Base(9, 5L), List.of(), NOW).refusal(), "no room here");
        assertEquals(List.of(), none.done);
        assertEquals("changed", Refusal.CHANGED.code());
    }

    @Test
    @DisplayName("the later last-death recap stays with the room")
    void recap() throws Exception {
        TributeRoomBlob copy = blob(ID, "hard", 1, 3).withReport(new byte[] {1}, "old", 100L);
        TributeRoomBlob there = blob(ID, "hard", 1, 4).withReport(new byte[] {2}, "new", 200L);
        assertEquals("new", TributeRoomRestore.restored(copy, there, copy.snapshot(), "hard", NOW).reportMessage());
        assertEquals("old", TributeRoomRestore.restored(copy, blob(ID, "hard", 1, 4), copy.snapshot(), "hard", NOW).reportMessage());
        assertEquals("old", TributeRoomRestore.restored(copy, null, copy.snapshot(), "hard", NOW).reportMessage());
    }

    @Test
    @DisplayName("a replaced room is kept byte for byte, readable or not, and never twice under one name")
    void putAside() throws Exception {
        assertTrue(TributeRoomStore.putAside(dir, ID, "hard", NOW), "no room yet: nothing to keep");
        assertFalse(Files.exists(dir.resolve(TributeRoomStore.REPLACED_DIR)));
        byte[] broken = {4, 5, 6};
        Files.write(dir.resolve(ID + ".hard.nbt"), broken);
        assertTrue(TributeRoomStore.putAside(dir, ID, "hard", NOW));
        assertArrayEquals(broken, Files.readAllBytes(dir.resolve("replaced").resolve(ID + ".hard." + NOW + ".nbt")));
        assertFalse(TributeRoomStore.putAside(dir, ID, "hard", NOW), "an earlier one is never written over");
        assertTrue(Files.exists(dir.resolve(ID + ".hard.nbt")));

        byte[] old = file(blob(ID, "easy", 7, 2));
        Files.write(dir.resolve(ID + ".nbt"), old);
        assertTrue(TributeRoomStore.putAside(dir, ID, "easy", NOW));
        assertArrayEquals(old, Files.readAllBytes(dir.resolve("replaced").resolve(ID + ".easy." + NOW + ".nbt")));
        assertTrue(TributeRoomStore.putAside(dir, ID, "normal", NOW));
        assertFalse(Files.exists(dir.resolve("replaced").resolve(ID + ".normal." + NOW + ".nbt")), "another difficulty's room");
    }
}
