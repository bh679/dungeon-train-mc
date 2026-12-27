package games.brennan.dungeontrain.client.modcheck;

import games.brennan.dungeontrain.net.ClientModReportPacket;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A mod report is cut into parts that each fit a client-to-server payload, losing nothing. */
class ClientModReporterTest {

    private static List<ClientModReportPacket.Mod> mods(int n) {
        List<ClientModReportPacket.Mod> out = new ArrayList<>();
        for (int i = 0; i < n; i++) out.add(new ClientModReportPacket.Mod("mod" + i, "1"));
        return out;
    }

    private static List<ClientModReportPacket.File> files(int n) {
        List<ClientModReportPacket.File> out = new ArrayList<>();
        for (int i = 0; i < n; i++) out.add(new ClientModReportPacket.File("f" + i + ".jar", 1, "a".repeat(40), "", List.of("mod" + i)));
        return out;
    }

    @Test
    @DisplayName("An empty report is still one closing part")
    void emptyReport() {
        List<ClientModReportPacket> parts = ClientModReporter.parts(true, List.of(), List.of());
        assertEquals(1, parts.size());
        assertTrue(parts.get(0).first() && parts.get(0).last());
    }

    @Test
    @DisplayName("A large modpack is split, every entry sent once, first and last marked")
    void largeReportSplits() {
        List<ClientModReportPacket> parts = ClientModReporter.parts(true, mods(400), files(250));
        int modCount = 0;
        int fileCount = 0;
        for (int i = 0; i < parts.size(); i++) {
            ClientModReportPacket p = parts.get(i);
            assertTrue(p.mods().size() <= ClientModReportPacket.MAX_MODS_PER_PART);
            assertTrue(p.files().size() <= ClientModReportPacket.MAX_FILES_PER_PART);
            assertEquals(i == 0, p.first());
            assertEquals(i == parts.size() - 1, p.last());
            modCount += p.mods().size();
            fileCount += p.files().size();
        }
        assertEquals(400, modCount);
        assertEquals(250, fileCount);
        assertFalse(parts.size() > 16);
    }
}
