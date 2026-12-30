package games.brennan.dungeontrain.chest;

import games.brennan.dungeontrain.RepoPaths;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Items a hopper moved from the Ender Chest to the Tribute Chest wait in memory. So everything that puts the
 * Ender Chest or a visit's record on disk, or ends a visit, writes the Tribute Chest first: the other way round,
 * a crash in between leaves the items in no file.
 */
final class ChestWritesFlushTest {

    private static final String FLUSH = "TributeChests.flush";

    /** The body of the method declared by {@code signature}, up to its closing brace. */
    private static String body(String file, String signature) throws IOException {
        String source = Files.readString(RepoPaths.root().resolve("src/main/java/games/brennan/dungeontrain").resolve(file));
        int at = source.indexOf(signature);
        assertTrue(at >= 0, file + " no longer has " + signature);
        return source.substring(at, source.indexOf("\n    }", at));
    }

    private static void flushesBefore(String file, String signature, String write) throws IOException {
        String body = body(file, signature);
        int flush = body.indexOf(FLUSH), then = body.indexOf(write);
        assertTrue(then >= 0, signature + " no longer calls " + write);
        assertTrue(flush >= 0 && flush < then, signature + " must call " + FLUSH + " before " + write);
    }

    @Test
    @DisplayName("every Ender Chest write writes the Tribute Chest first")
    void enderChest() throws IOException {
        flushesBefore("chest/ChestWrites.java", "public static void checkpoint(", "EnderChestStore.checkpoint(");
        flushesBefore("chest/ChestWrites.java", "public static void aboutToSave(", "ChestFileRecord.ahead(");
        flushesBefore("chest/ChestWrites.java", "public static void swap(", "write(player");
    }

    @Test
    @DisplayName("so do a visit's record, its end, and the rooms saved as the server stops")
    void visit() throws IOException {
        flushesBefore("portal/tribute/TributeVisitCheckpoints.java", "public static boolean write(", "record(TributeVisitRecordStore.DEFAULT");
        String service = "portal/tribute/TributeRoomVisitService.java";
        flushesBefore(service, "CompletableFuture<TributeVisitSave> end(", "TributeVisitCheckpoints.finished(");
        flushesBefore(service, "CompletableFuture<TributeVisitSave> end(", "TributeVisitChest.checkpoint(");
        flushesBefore(service, "public static void saveAll(", "captureAndSave(");
    }

    @Test
    @DisplayName("a visit's record goes only once the Ender Chest is on disk too")
    void ended() throws IOException {
        String body = body("portal/tribute/TributeRoomVisitService.java", "CompletableFuture<TributeVisitSave> end(");
        int chest = body.indexOf("TributeVisitChest.checkpoint(");
        assertTrue(chest >= 0 && chest < body.indexOf("TributeVisitCheckpoints.finished("));
    }

    @Test
    @DisplayName("and nothing held is forgotten as the server stops")
    void stopped() throws IOException {
        String body = body("tribute/TributeChests.java", "public static void onServerStopped(");
        assertTrue(body.indexOf("flushAll()") >= 0 && body.indexOf("flushAll()") < body.indexOf("clearCache()"));
    }
}
