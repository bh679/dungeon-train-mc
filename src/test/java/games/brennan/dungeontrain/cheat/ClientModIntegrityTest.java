package games.brennan.dungeontrain.cheat;

import games.brennan.dungeontrain.cheat.ClientModIntegrity.Report;
import games.brennan.dungeontrain.cheat.ClientModIntegrity.Verdict;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** How a guest's reported mods are judged on a dedicated server. Pure: no server, no relay. */
class ClientModIntegrityTest {

    private static final String GOOD = "a".repeat(40);
    private static final String BAD = "b".repeat(40);
    private static final String CARRIER = "c".repeat(40);

    private static Map<String, String> mods(String... ids) {
        Map<String, String> out = new LinkedHashMap<>();
        for (String id : ids) out.put(id, "1.0");
        return out;
    }

    private static Verdict judge(Report report) {
        return ClientModIntegrity.judge(report, Set.of("xray"), Set.of("dungeontrain", "jei"), List.of("fabric-"),
            Set.of(), Set.of(GOOD), Set.of(CARRIER));
    }

    @Test
    @DisplayName("Approved mods and approved files are clean")
    void cleanReport() {
        Report report = new Report(true, mods("dungeontrain", "jei", "fabric-api"),
            List.of(new ModFileFingerprint("jei.jar", 10, GOOD, 0, List.of("jei"))));
        assertEquals(Verdict.CLEAN, judge(report));
    }

    @Test
    @DisplayName("A known cheat mod is named as one, and not twice as unapproved")
    void cheatModNamedOnce() {
        Verdict v = judge(new Report(true, mods("dungeontrain", "xray"), List.of()));
        assertEquals(List.of("xray v1.0"), v.cheat());
        assertTrue(v.unapproved().isEmpty());
    }

    @Test
    @DisplayName("A mod nobody approved is unapproved")
    void unapprovedMod() {
        Verdict v = judge(new Report(true, mods("dungeontrain", "minimapplus"), List.of()));
        assertEquals(List.of("minimapplus v1.0"), v.unapproved());
        assertTrue(v.cheat().isEmpty());
    }

    @Test
    @DisplayName("A file whose hash is not approved is unverified")
    void unknownFile() {
        Verdict v = judge(new Report(true, mods("jei"),
            List.of(new ModFileFingerprint("jei.jar", 10, BAD, 0, List.of("jei")))));
        assertEquals(List.of("jei.jar (jei)"), v.unverified());
    }

    @Test
    @DisplayName("A generated file counts when the jar it came from is approved")
    void carrierApprovedFile() {
        Verdict v = judge(new Report(true, mods("jei"),
            List.of(new ModFileFingerprint("gen.jar", 10, BAD, 0, List.of("jei"), List.of(), CARRIER, "shell.jar"))));
        assertTrue(v.unverified().isEmpty());
    }

    @Test
    @DisplayName("A report sent before the file scan finished waits out the grace time, then costs")
    void unscannedReportWaitsForGrace() {
        assertEquals(Verdict.CLEAN, judge(new Report(false, mods("jei"), List.of())));
        assertFalse(ClientModIntegrity.costs(true, false, false, Verdict.CLEAN, true, true));
        assertTrue(ClientModIntegrity.costs(true, false, true, Verdict.CLEAN, true, true));
        assertFalse(ClientModIntegrity.costs(true, false, true, Verdict.CLEAN, true, false));
    }

    @Test
    @DisplayName("A cheat mod always costs; the other two follow the relay's switches")
    void costsFollowTheSwitches() {
        Verdict cheat = new Verdict(List.of("xray v1"), List.of(), List.of());
        Verdict unapproved = new Verdict(List.of(), List.of("m v1"), List.of());
        Verdict unverified = new Verdict(List.of(), List.of(), List.of("m.jar (m)"));
        assertTrue(ClientModIntegrity.costs(true, true, false, cheat, false, false));
        assertTrue(ClientModIntegrity.costs(true, true, false, unapproved, true, false));
        assertFalse(ClientModIntegrity.costs(true, true, false, unapproved, false, true));
        assertTrue(ClientModIntegrity.costs(true, true, false, unverified, false, true));
        assertFalse(ClientModIntegrity.costs(true, true, false, unverified, true, false));
        assertFalse(ClientModIntegrity.costs(true, true, true, Verdict.CLEAN, true, true));
    }

    @Test
    @DisplayName("No report costs nothing during the grace time and everything after it")
    void silenceCostsAfterGrace() {
        assertFalse(ClientModIntegrity.costs(false, false, false, Verdict.CLEAN, true, true));
        assertTrue(ClientModIntegrity.costs(false, false, true, Verdict.CLEAN, false, false));
    }

    @Test
    @DisplayName("Grace ends 30 seconds of ticks after joining")
    void graceLength() {
        assertFalse(ClientModIntegrity.graceOver(100, 100 + ClientModIntegrity.GRACE_TICKS - 1));
        assertTrue(ClientModIntegrity.graceOver(100, 100 + ClientModIntegrity.GRACE_TICKS));
    }
}
