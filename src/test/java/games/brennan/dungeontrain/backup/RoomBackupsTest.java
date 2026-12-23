package games.brennan.dungeontrain.backup;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import games.brennan.dungeontrain.portal.tribute.TributeRoomBlob;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtIo;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class RoomBackupsTest {

    private static final UUID OWNER = UUID.fromString("7b7774bd-61fc-44b5-9b8b-3f38ce70a443");
    private static final String ID = "7b7774bd61fc44b59b8b3f38ce70a443";
    private static final String OTHER = "11111111111111111111111111111111";
    private static final String HASH = "ab".repeat(32);
    private static final Duration WAIT = Duration.ofSeconds(5);

    @TempDir
    Path dir;
    private Path rooms;
    private final List<JsonObject> sent = new CopyOnWriteArrayList<>();
    private final AtomicInteger status = new AtomicInteger(200);
    private String relay = "http://relay/a";
    private RoomBackups backups;

    @BeforeEach
    void setUp() throws IOException {
        rooms = Files.createDirectories(dir.resolve("tribute-rooms"));
        backups = make();
    }

    /** A game just opened on this folder. */
    private RoomBackups make() {
        return make(Runnable::run, Runnable::run);
    }

    private RoomBackups make(Executor roomIo, Executor worker) {
        return new RoomBackups(() -> rooms, roomIo, worker, new RoomBackupLedger(() -> dir.resolve(RoomBackupLedger.FILE)),
            () -> relay, hash -> Optional.ofNullable(Map.of(HASH, new byte[] {1, 2, 3}).get(hash)),
            body -> {
                sent.add(JsonParser.parseString(body).getAsJsonObject());
                return status.get();
            }, () -> dir.resolve("spool"), body -> body);
    }

    private void settle(RoomBackups b) {
        b.spool().awaitStores(WAIT);
        b.spool().awaitSends(WAIT);
    }

    private void join(RoomBackups b) {
        b.consent(OWNER, "AshSeven", false, true);
        settle(b);
    }

    private static CompoundTag stack(String id, int count) {
        CompoundTag t = new CompoundTag();
        t.putString("id", id);
        t.putInt("count", count);
        return t;
    }

    /** A room of one chest holding a box of {@code count} diamonds, and a photo per id in {@code photos}. */
    private byte[] room(String fileName, String difficulty, int count, String... photos) throws IOException {
        CompoundTag box = stack("minecraft:shulker_box", 1);
        ListTag inBox = new ListTag();
        CompoundTag slot = new CompoundTag();
        slot.put("item", stack("minecraft:diamond", count));
        inBox.add(slot);
        CompoundTag components = new CompoundTag();
        components.put("minecraft:container", inBox);
        box.put("components", components);
        ListTag items = new ListTag();
        items.add(box);
        for (String id : photos) {
            CompoundTag frame = new CompoundTag();
            frame.putString("id", id);
            CompoundTag c = new CompoundTag();
            c.put("exposure:photograph_frame", frame);
            CompoundTag photo = stack("exposure:photograph", 1);
            photo.put("components", c);
            items.add(photo);
        }
        CompoundTag be = new CompoundTag();
        be.putString("id", "minecraft:chest");
        be.put("Items", items);
        CompoundTag cell = new CompoundTag();
        cell.put("be", be);
        ListTag cells = new ListTag();
        cells.add(cell);
        CompoundTag air = new CompoundTag();
        air.putString("Name", "minecraft:air");
        CompoundTag empty = new CompoundTag();
        empty.put("s", air);
        cells.add(empty);
        CompoundTag snapshot = new CompoundTag();
        snapshot.put("cells", cells);
        Path file = rooms.resolve(fileName);
        NbtIo.writeCompressed(new TributeRoomBlob(ID, "AshSeven", snapshot, 7, 1234L, difficulty).encode(), file);
        return Files.readAllBytes(file);
    }

    @Test
    @DisplayName("rooms already on the computer go up at the join, whole, with no visit")
    void existingRoomsAtJoin() throws IOException {
        byte[] hard = room(ID + ".hard.nbt", "hard", 64);
        room(ID + ".freeplay.nbt", "freeplay", 1);
        room(ID + ".nbt", "easy", 1);
        room(ID + ".perktest.nbt", "perktest", 1);
        room(OTHER + ".hard.nbt", "hard", 1);
        Files.writeString(rooms.resolve(ID + ".hard.nbt.tmp"), "half written");
        join(backups);
        assertEquals(List.of("easy", "freeplay", "hard"), sent.stream().map(o -> o.get("key").getAsString()).sorted().toList());
        JsonObject o = sent.stream().filter(s -> s.get("key").getAsString().equals("hard")).findFirst().orElseThrow();
        assertArrayEquals(hard, Base64.getDecoder().decode(o.get("blob").getAsString()));
        assertEquals(ID, o.get("uuid").getAsString());
        assertEquals("AshSeven", o.get("name").getAsString());
        assertEquals("ok", o.get("state").getAsString());
        assertEquals(65, o.get("items").getAsInt());
        assertEquals(1, o.get("blocks").getAsInt());
        assertEquals(7, o.get("rev").getAsInt());
        assertEquals(1234L, o.get("savedAt").getAsLong());
        assertFalse(o.get("dedicated").getAsBoolean());
        assertEquals(1, sent.stream().map(s -> s.get("place").getAsString()).distinct().count());
    }

    @Test
    @DisplayName("a room the relay has is not sent again until it changes, even after a restart; another relay has none")
    void onlyWhatIsNew() throws IOException {
        room(ID + ".hard.nbt", "hard", 1);
        join(backups);
        join(make());
        assertEquals(1, sent.size());
        room(ID + ".hard.nbt", "hard", 2);
        join(make());
        assertEquals(2, sent.size());
        relay = "http://relay/b";
        join(make());
        assertEquals(3, sent.size());
        assertEquals(1, sent.stream().map(s -> s.get("place").getAsString()).distinct().count());
        assertFalse(Files.readString(dir.resolve(RoomBackupLedger.FILE)).contains("http"), "the relay's address stays out of the file");
    }

    @Test
    @DisplayName("without internet features nothing is read or sent, and a no stops what is waiting")
    void consent() throws IOException {
        room(ID + ".hard.nbt", "hard", 1);
        backups.consent(OWNER, "AshSeven", false, false);
        backups.saved(ID + ".hard.nbt");
        backups.left(OWNER);
        backups.stopped(WAIT);
        settle(backups);
        assertTrue(sent.isEmpty());
        assertFalse(Files.exists(dir.resolve("spool")));

        status.set(-1);
        join(backups);
        int tries = sent.size();
        status.set(200);
        backups.consent(OWNER, "AshSeven", false, false);
        backups.retry();
        settle(backups);
        assertEquals(tries, sent.size());
        RoomBackups reopened = make();
        reopened.retry();
        settle(reopened);
        assertEquals(tries, sent.size(), "nobody has answered in this session yet");
        join(reopened);
        assertTrue(sent.size() > tries);
        assertEquals(0, reopened.spool().drainNow());
    }

    @Test
    @DisplayName("a saved room waits for the countdown, and goes at once when its owner leaves or the server stops")
    void whenSaved() throws IOException {
        join(backups);
        room(ID + ".hard.nbt", "hard", 1);
        backups.saved(ID + ".hard.nbt");
        backups.tick(System.currentTimeMillis());
        settle(backups);
        assertTrue(sent.isEmpty());
        backups.tick(System.currentTimeMillis() + BackupDebounce.QUIET_MS + 1000);
        settle(backups);
        assertEquals(1, sent.size());

        room(ID + ".hard.nbt", "hard", 2);
        backups.saved(ID + ".hard.nbt");
        backups.left(OWNER);
        settle(backups);
        assertEquals(2, sent.size());

        room(ID + ".hard.nbt", "hard", 3);
        backups.saved(ID + ".hard.nbt");
        backups.stopped(WAIT);
        settle(backups);
        assertEquals(3, sent.size());
        assertEquals(4, sent.get(2).get("items").getAsInt());
    }

    @Test
    @DisplayName("backup work that hangs never holds up the room files' thread, and a stop still waits for all of it")
    void ownThread() throws Exception {
        ExecutorService io = Executors.newSingleThreadExecutor();
        ExecutorService worker = Executors.newSingleThreadExecutor();
        try {
            RoomBackups b = make(io, worker);
            join(b);
            CountDownLatch stuck = new CountDownLatch(1);
            worker.execute(() -> {
                try {
                    stuck.await();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            });
            room(ID + ".hard.nbt", "hard", 1);
            b.saved(ID + ".hard.nbt");
            b.left(OWNER);
            io.submit(() -> {}).get(5, TimeUnit.SECONDS);
            assertTrue(sent.isEmpty());
            stuck.countDown();
            // A join and a save right before the stop: both are in it.
            room(ID + ".easy.nbt", "easy", 1);
            b.consent(OWNER, "AshSeven", false, true);
            room(ID + ".normal.nbt", "normal", 1);
            b.saved(ID + ".normal.nbt");
            b.stopped(WAIT);
            settle(b);
            assertEquals(List.of("easy", "hard", "normal"), sent.stream().map(o -> o.get("key").getAsString()).sorted().distinct().toList());
        } finally {
            io.shutdownNow();
            worker.shutdownNow();
        }
    }

    @Test
    @DisplayName("an unreachable relay keeps the newest copy waiting; it goes when the relay is back")
    void offline() throws IOException {
        status.set(-1);
        room(ID + ".hard.nbt", "hard", 1);
        join(backups);
        room(ID + ".hard.nbt", "hard", 2);
        join(backups);
        status.set(200);
        sent.clear();
        backups.retry();
        settle(backups);
        assertEquals(1, sent.size());
        assertEquals(3, sent.get(0).get("items").getAsInt());
        join(backups);
        assertEquals(1, sent.size());
    }

    @Test
    @DisplayName("a refused room is not marked as saved: it is tried again at the next join")
    void refused() throws IOException {
        status.set(400);
        room(ID + ".hard.nbt", "hard", 1);
        join(backups);
        status.set(200);
        join(backups);
        assertEquals(2, sent.size());
    }

    @Test
    @DisplayName("a file that doesn't read is sent as it is, and says so")
    void unreadable() throws IOException {
        Files.writeString(rooms.resolve(ID + ".hard.nbt"), "not a room");
        Files.writeString(rooms.resolve(ID + ".nbt"), "nor this");
        join(backups);
        assertEquals(List.of("hard", RoomBackupUpload.NO_KEY), sent.stream().map(o -> o.get("key").getAsString()).sorted().toList());
        for (JsonObject o : sent) {
            assertEquals("unreadable", o.get("state").getAsString());
            assertFalse(o.has("items"));
        }
    }

    @Test
    @DisplayName("a room over the limit sends its size and nothing else, once")
    void tooLarge() throws IOException {
        byte[] big = new byte[RoomBackupUpload.MAX_BYTES + 1];
        Files.write(rooms.resolve(ID + ".hard.nbt"), big);
        join(backups);
        join(backups);
        assertEquals(1, sent.size());
        assertEquals("too_large", sent.get(0).get("state").getAsString());
        assertEquals(big.length, sent.get(0).get("bytes").getAsInt());
        assertNull(sent.get(0).get("blob"));
        assertTrue(Files.exists(rooms.resolve(ID + ".hard.nbt")));
    }

    @Test
    @DisplayName("the pictures of its photos go along; one that is gone or was never kept is counted")
    void pictures() throws IOException {
        room(ID + ".hard.nbt", "hard", 1, "dt_album_" + HASH, "dt_album_" + "cd".repeat(32), "AshSeven_12345");
        join(backups);
        JsonObject o = sent.get(0);
        assertEquals("AQID", o.getAsJsonObject("pictures").get(HASH).getAsString());
        assertEquals(1, o.getAsJsonObject("pictures").size());
        assertEquals(2, o.get("picturesMissing").getAsInt());
    }

    @Test
    @DisplayName("only live room files count")
    void fileNames() {
        assertEquals(OWNER, RoomBackups.ownerOf(ID + ".hard.nbt"));
        assertEquals(OWNER, RoomBackups.ownerOf(ID + ".nbt"));
        assertNull(RoomBackups.keyOf(ID + ".nbt"));
        assertEquals("freeplay", RoomBackups.keyOf(ID + ".freeplay.nbt"));
        for (String no : List.of(ID + ".perktest.nbt", ID + ".hard.nbt.tmp", "x.nbt", ID + ".Hard.nbt", ".nbt")) {
            assertNull(RoomBackups.ownerOf(no), no);
        }
    }
}
