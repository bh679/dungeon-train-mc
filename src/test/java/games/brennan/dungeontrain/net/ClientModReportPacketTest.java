package games.brennan.dungeontrain.net;

import games.brennan.dungeontrain.cheat.ModFileFingerprint;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What the server keeps from a client's mod report: only entries that are well formed. */
class ClientModReportPacketTest {

    private static final String SHA = "0123456789abcdef0123456789abcdef01234567";

    private static ClientModReportPacket part(List<ClientModReportPacket.Mod> mods, List<ClientModReportPacket.File> files) {
        return new ClientModReportPacket(true, true, true, mods, files);
    }

    @Test
    @DisplayName("Mod ids are lowercased and bad ones are dropped")
    void modIdsCleaned() {
        Map<String, String> mods = new LinkedHashMap<>();
        ClientModReportPacket.collect(part(List.of(
            new ClientModReportPacket.Mod("JEI", "1.0"),
            new ClientModReportPacket.Mod("bad id!", "1.0"),
            new ClientModReportPacket.Mod("", "1.0")), List.of()), mods, new ArrayList<>());
        assertEquals(Map.of("jei", "1.0"), mods);
    }

    @Test
    @DisplayName("A file without a real hash is dropped, and a bad carrier hash reads as none")
    void filesCleaned() {
        List<ModFileFingerprint> files = new ArrayList<>();
        ClientModReportPacket.collect(part(List.of(), List.of(
            new ClientModReportPacket.File("a.jar", 5, SHA, "nope", List.of("JEI", "bad id!")),
            new ClientModReportPacket.File("b.jar", 5, "zz", "", List.of("jei")))), new LinkedHashMap<>(), files);
        assertEquals(1, files.size());
        assertEquals("a.jar", files.get(0).fileName());
        assertEquals(List.of("jei"), files.get(0).modIds());
        assertNull(files.get(0).carrierSha1());
    }

    @Test
    @DisplayName("Parts add up to one report")
    void partsAccumulate() {
        Map<String, String> mods = new LinkedHashMap<>();
        List<ModFileFingerprint> files = new ArrayList<>();
        ClientModReportPacket.collect(part(List.of(new ClientModReportPacket.Mod("a", "1")), List.of()), mods, files);
        ClientModReportPacket.collect(part(List.of(new ClientModReportPacket.Mod("b", "1")),
            List.of(new ClientModReportPacket.File("a.jar", 5, SHA, "", List.of("a")))), mods, files);
        assertTrue(mods.containsKey("a") && mods.containsKey("b"));
        assertEquals(1, files.size());
    }
}
