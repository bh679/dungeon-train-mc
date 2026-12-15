package games.brennan.dungeontrain.perks.effects.warlock;

import games.brennan.dungeontrain.net.ThrowsSeenSyncPacket;
import games.brennan.dungeontrain.perks.effects.warlock.WarlockPerks.ThrowKind;
import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The record of what a player has thrown in any life: it only grows, and is never lost to a bad file. */
final class GlobalThrowsSeenTest {

    @TempDir
    Path dir;

    @Test
    @DisplayName("no file yet means nothing thrown")
    void none() throws IOException {
        assertEquals(Set.of(), GlobalThrowsSeen.read(dir.resolve("a.json")));
    }

    @Test
    @DisplayName("a write adds to what the file holds")
    void grows() throws IOException {
        Path file = dir.resolve("stats/a.json");
        assertTrue(GlobalThrowsSeen.save(file, Set.of(ThrowKind.EGG, ThrowKind.SNOWBALL)));
        assertTrue(GlobalThrowsSeen.save(file, Set.of(ThrowKind.WIND_CHARGE)));
        assertEquals(Set.of(ThrowKind.EGG, ThrowKind.SNOWBALL, ThrowKind.WIND_CHARGE), GlobalThrowsSeen.read(file));
    }

    @Test
    @DisplayName("a file that doesn't parse is kept aside")
    void unreadable() throws IOException {
        Path file = dir.resolve("a.json");
        Files.writeString(file, "not json");
        assertTrue(GlobalThrowsSeen.save(file, Set.of(ThrowKind.EGG)));
        assertEquals(Set.of(ThrowKind.EGG), GlobalThrowsSeen.read(file));
        try (var files = Files.list(dir)) {
            assertEquals(1, files.filter(p -> p.getFileName().toString().contains(".unreadable-")).count());
        }
    }

    @Test
    @DisplayName("a name from a newer version is skipped, not an error")
    void unknownName() throws IOException {
        Path file = dir.resolve("a.json");
        Files.writeString(file, "{\"throws\":[\"egg\",\"anvil\"]}");
        assertEquals(Set.of(ThrowKind.EGG), GlobalThrowsSeen.read(file));
    }

    @Test
    @DisplayName("a perks test world keeps its own record")
    void testWorldApart() {
        java.util.UUID id = new java.util.UUID(0, 1);
        assertEquals(id + "-throws.json", GlobalThrowsSeen.fileName(id, false));
        assertEquals(id + "-throws.perktest.json", GlobalThrowsSeen.fileName(id, true));
    }

    @Test
    @DisplayName("the packet carries every combination")
    void packet() {
        for (Set<ThrowKind> seen : java.util.List.of(Set.<ThrowKind>of(), Set.of(ThrowKind.FIRE_CHARGE), Set.of(ThrowKind.values()))) {
            FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
            ThrowsSeenSyncPacket.STREAM_CODEC.encode(buf, new ThrowsSeenSyncPacket(seen));
            assertEquals(seen, ThrowsSeenSyncPacket.STREAM_CODEC.decode(buf).seen());
        }
    }
}
