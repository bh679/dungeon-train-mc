package games.brennan.dungeontrain.client.join;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AcceptedServersTest {

    @Test
    void whatIsSavedReadsBack(@TempDir Path dir) {
        Path file = dir.resolve("nested").resolve(AcceptedServers.FILE_NAME);
        assertTrue(AcceptedServers.read(file).isEmpty(), "no file yet");
        AcceptedServers.write(file, AcceptedServers.with(AcceptedServers.read(file), "server-a"));
        AcceptedServers.write(file, AcceptedServers.with(AcceptedServers.read(file), "server-b"));
        assertEquals(List.of("server-a", "server-b"), List.copyOf(AcceptedServers.read(file)));
    }

    @Test
    void aDamagedFileReadsAsNothingAccepted(@TempDir Path dir) throws IOException {
        Path file = dir.resolve(AcceptedServers.FILE_NAME);
        for (String bad : new String[] {"", "{", "[]", "{\"accepted\": 5}", "{\"other\": []}"}) {
            Files.writeString(file, bad);
            assertTrue(AcceptedServers.read(file).isEmpty(), bad);
        }
    }

    @Test
    void addingNeverChangesTheSetItWasGiven() {
        Set<String> before = new LinkedHashSet<>(List.of("a"));
        Set<String> after = AcceptedServers.with(before, "b");
        assertEquals(Set.of("a"), before);
        assertEquals(List.of("a", "b"), List.copyOf(after));
        assertEquals(List.of("b", "a"), List.copyOf(AcceptedServers.with(after, "a")), "re-accepted moves last");
    }

    @Test
    void theOldestAreDroppedPastTheCap() {
        Set<String> servers = new LinkedHashSet<>();
        for (int i = 0; i < AcceptedServers.MAX_SERVERS + 5; i++) servers = AcceptedServers.with(servers, "s" + i);
        assertEquals(AcceptedServers.MAX_SERVERS, servers.size());
        assertFalse(servers.contains("s0"));
        assertTrue(servers.contains("s" + (AcceptedServers.MAX_SERVERS + 4)));
    }
}
