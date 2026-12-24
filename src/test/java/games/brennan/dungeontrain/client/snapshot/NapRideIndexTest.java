package games.brennan.dungeontrain.client.snapshot;

import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NapRideIndexTest {

    private static final long DAY = 24L * 60 * 60 * 1000;

    @Test
    @DisplayName("an index round-trips its photos in order, tag and meta kept")
    void roundTrip() {
        RideSnapshot scenic = new RideSnapshot(null, ResourceLocation.parse("test:a"), SnapshotTag.SCENIC,
                new SnapshotMeta("minecraft:plains", "overworld", 3, 41, "dh", "pack"), 640, 360, 10L);
        RideSnapshot combat = new RideSnapshot(ResourceLocation.parse("test:b"), SnapshotTag.COMBAT, 480, 640, 20L);
        String json = NapRideIndex.toJson(List.of(
                NapRideIndex.Entry.of(NapRideIndex.fileName(0), scenic),
                NapRideIndex.Entry.of(NapRideIndex.fileName(1), combat)));

        List<NapRideIndex.Entry> back = NapRideIndex.fromJson(json);

        assertEquals(2, back.size());
        assertEquals("ride-0.png", back.get(0).file());
        assertEquals(SnapshotTag.SCENIC, back.get(0).snapshotTag());
        assertEquals(scenic.meta(), back.get(0).meta());
        assertEquals(SnapshotTag.COMBAT, back.get(1).snapshotTag());
        assertEquals(SnapshotMeta.EMPTY, back.get(1).meta());
        assertEquals(480, back.get(1).width());
        assertEquals(640, back.get(1).height());
    }

    @Test
    @DisplayName("unreadable, unknown-tag and path-escaping entries are dropped")
    void dropsBadEntries() {
        assertTrue(NapRideIndex.fromJson("not json").isEmpty());
        assertTrue(NapRideIndex.fromJson("{}").isEmpty());
        String json = "{\"version\":1,\"photos\":["
                + "{\"file\":\"../evil.png\",\"tag\":\"SCENIC\",\"width\":1,\"height\":1},"
                + "{\"file\":\"ride-1.png\",\"tag\":\"NO_SUCH_TAG\",\"width\":1,\"height\":1},"
                + "{\"file\":\"ride-2.png\",\"tag\":\"SCENIC\",\"width\":0,\"height\":1},"
                + "{\"file\":\"ride-3.png\",\"tag\":\"SCENIC\",\"width\":2,\"height\":2}]}";
        List<NapRideIndex.Entry> back = NapRideIndex.fromJson(json);
        assertEquals(1, back.size());
        assertEquals("ride-3.png", back.get(0).file());
    }

    @Test
    @DisplayName("a run's list is only for the world it names, and only with a photo in it")
    void isForItsOwnWorld() {
        RideSnapshot shot = new RideSnapshot(ResourceLocation.parse("test:a"), SnapshotTag.SCENIC, 640, 360, 1L);
        List<NapRideIndex.Entry> one = List.of(NapRideIndex.Entry.of("ride-1.png", shot));
        String json = NapRideIndex.toJson("World 1", one);
        assertTrue(NapRideIndex.isFor(json, "World 1"));
        assertEquals(one, NapRideIndex.fromJson(json));
        assertFalse(NapRideIndex.isFor(json, "World 2"));
        assertFalse(NapRideIndex.isFor(json, null));
        assertFalse(NapRideIndex.isFor(NapRideIndex.toJson(one), "World 1"));
        assertFalse(NapRideIndex.isFor(NapRideIndex.toJson("World 1", List.of()), "World 1"));
        assertFalse(NapRideIndex.isFor("{broken", "World 1"));
        assertFalse(NapRideIndex.isFor("", "World 1"));
    }

    @Test
    @DisplayName("only plain save-folder names are used as a folder")
    void safeFolders() {
        assertTrue(NapRideIndex.isSafeFolder("Dungeon Train Run 12"));
        assertTrue(NapRideIndex.isSafeFolder("dt-run_2026-11-29"));
        assertFalse(NapRideIndex.isSafeFolder(""));
        assertFalse(NapRideIndex.isSafeFolder(null));
        assertFalse(NapRideIndex.isSafeFolder(".."));
        assertFalse(NapRideIndex.isSafeFolder("a/b"));
        assertFalse(NapRideIndex.isSafeFolder("a\\b"));
    }

    @Test
    @DisplayName("folders past 30 days, or beyond the newest four, are pruned")
    void prune() {
        long now = 100 * DAY;
        List<NapRideIndex.Folder> folders = List.of(
                new NapRideIndex.Folder("old", now - 31 * DAY),
                new NapRideIndex.Folder("a", now - 1 * DAY),
                new NapRideIndex.Folder("b", now - 2 * DAY),
                new NapRideIndex.Folder("c", now - 3 * DAY),
                new NapRideIndex.Folder("d", now - 4 * DAY),
                new NapRideIndex.Folder("e", now - 5 * DAY));
        List<String> pruned = NapRideIndex.toPrune(folders, now);
        assertEquals(List.of("e", "old"), pruned);
        assertTrue(NapRideIndex.toPrune(List.of(new NapRideIndex.Folder("x", now)), now).isEmpty());
    }
}
