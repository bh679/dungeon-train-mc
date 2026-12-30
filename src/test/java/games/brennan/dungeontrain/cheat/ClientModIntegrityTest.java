package games.brennan.dungeontrain.cheat;

import games.brennan.dungeontrain.cheat.ClientModIntegrity.Report;
import games.brennan.dungeontrain.cheat.ClientModIntegrity.Verdict;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** How a guest's reported mods are judged, and what is kept for the run. Pure: no server, no relay. */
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

    @Test
    @DisplayName("Everyone real is judged except the host of their own world")
    void whoIsJudged() {
        assertTrue(ClientModIntegrity.judges(false, false));   // a guest, LAN or dedicated
        assertFalse(ClientModIntegrity.judges(false, true));   // the host of an integrated server
        assertFalse(ClientModIntegrity.judges(true, false));   // a fake player
    }

    @Test
    @DisplayName("A list without the game itself in it is not a report")
    void implausibleReport() {
        assertTrue(ClientModIntegrity.plausible(new Report(true, mods("minecraft", "neoforge", "dungeontrain", "jei"), List.of())));
        assertFalse(ClientModIntegrity.plausible(new Report(true, Map.of(), List.of())));
        assertFalse(ClientModIntegrity.plausible(new Report(true, mods("minecraft", "neoforge"), List.of())));
    }

    @Test
    @DisplayName("A finished scan that names no file is not a finished scan")
    void scannedWithNoFiles() {
        assertFalse(ClientModIntegrity.normalised(new Report(true, mods("jei"), List.of())).scanned());
        Report withFile = new Report(true, mods("jei"),
            List.of(new ModFileFingerprint("jei.jar", 10, GOOD, 0, List.of("jei"))));
        assertSame(withFile, ClientModIntegrity.normalised(withFile));
    }

    @Test
    @DisplayName("Only what costs is kept: the cheat mod, not the approved ones beside it")
    void latchKeepsOffendersOnly() {
        Function<Report, Verdict> judge = ClientModIntegrityTest::judge;
        ModCheckLatch latch = ModCheckLatch.EMPTY.plus(
            new Report(true, mods("dungeontrain", "jei", "xray", "minimapplus"), List.of()), judge, false, false);
        assertEquals(Set.of("xray"), latch.mods().keySet());
        ModCheckLatch enforced = ModCheckLatch.EMPTY.plus(
            new Report(true, mods("dungeontrain", "jei", "xray", "minimapplus"), List.of()), judge, true, false);
        assertEquals(Set.of("xray", "minimapplus"), enforced.mods().keySet());
    }

    @Test
    @DisplayName("Files are kept only while file hashes are enforced")
    void latchKeepsFilesUnderHashEnforcement() {
        Function<Report, Verdict> judge = ClientModIntegrityTest::judge;
        Report report = new Report(true, mods("jei"),
            List.of(new ModFileFingerprint("jei.jar", 10, BAD, 0, List.of("jei")),
                new ModFileFingerprint("ok.jar", 10, GOOD, 0, List.of("jei"))));
        assertSame(ModCheckLatch.EMPTY, ModCheckLatch.EMPTY.plus(report, judge, true, false));
        ModCheckLatch latch = ModCheckLatch.EMPTY.plus(report, judge, true, true);
        assertEquals(1, latch.files().size());
        assertEquals(BAD, latch.files().get(0).sha1());
    }

    @Test
    @DisplayName("Rejoining without the mod still costs the run")
    void cleanRejoinStillCosts() {
        Function<Report, Verdict> judge = ClientModIntegrityTest::judge;
        ModCheckLatch latch = ModCheckLatch.EMPTY.plus(
            new Report(true, mods("dungeontrain", "xray"), List.of()), judge, true, true);
        Report clean = new Report(true, mods("dungeontrain", "jei"), List.of());
        assertEquals(Verdict.CLEAN, judge(clean));
        Verdict merged = judge(latch.applyTo(clean));
        assertEquals(List.of("xray v1.0"), merged.cheat());
        assertTrue(ClientModIntegrity.costs(true, true, false, merged, false, false));
        // And before any report has arrived on the next visit.
        Verdict alone = judge(latch.applyTo(null));
        assertTrue(ClientModIntegrity.costs(false, false, false, alone, false, false));
    }

    @Test
    @DisplayName("A kept mod that is approved later stops costing by itself")
    void latchFollowsTheLists() {
        Function<Report, Verdict> judge = ClientModIntegrityTest::judge;
        ModCheckLatch latch = ModCheckLatch.EMPTY.plus(
            new Report(true, mods("dungeontrain", "minimapplus"), List.of()), judge, true, false);
        assertEquals(Set.of("minimapplus"), latch.mods().keySet());
        Verdict later = ClientModIntegrity.judge(latch.applyTo(new Report(true, mods("dungeontrain"), List.of())),
            Set.of("xray"), Set.of("dungeontrain", "jei", "minimapplus"), List.of(), Set.of(), Set.of(GOOD), Set.of());
        assertEquals(Verdict.CLEAN, later);
    }

    @Test
    @DisplayName("An empty latch changes nothing, and nothing new returns the same latch")
    void latchNoOps() {
        Function<Report, Verdict> judge = ClientModIntegrityTest::judge;
        Report clean = new Report(true, mods("dungeontrain", "jei"), List.of());
        assertSame(clean, ModCheckLatch.EMPTY.applyTo(clean));
        assertSame(ModCheckLatch.EMPTY, ModCheckLatch.EMPTY.plus(clean, judge, true, true));
        ModCheckLatch latch = ModCheckLatch.EMPTY.plus(new Report(true, mods("xray"), List.of()), judge, true, true);
        assertSame(latch, latch.plus(new Report(true, mods("xray", "jei"), List.of()), judge, true, true));
    }

    @Test
    @DisplayName("What is kept is bounded")
    void latchIsCapped() {
        Map<String, String> many = new LinkedHashMap<>();
        for (int i = 0; i < ModCheckLatch.MAX * 3; i++) many.put("unknown" + i, "1.0");
        ModCheckLatch latch = ModCheckLatch.EMPTY.plus(new Report(true, many, List.of()),
            ClientModIntegrityTest::judge, true, true);
        assertEquals(ModCheckLatch.MAX, latch.mods().size());
    }

    @Test
    @DisplayName("What is kept survives a save and a load")
    void latchCodecRoundTrip() {
        ModCheckLatch latch = new ModCheckLatch(mods("xray"),
            List.of(new ModCheckLatch.File("x.jar", BAD, "", List.of("xray")),
                new ModCheckLatch.File("gen.jar", GOOD, CARRIER, List.of())));
        var json = ModCheckLatch.CODEC.encodeStart(com.mojang.serialization.JsonOps.INSTANCE, latch).getOrThrow();
        assertEquals(latch, ModCheckLatch.CODEC.parse(com.mojang.serialization.JsonOps.INSTANCE, json).getOrThrow());
        assertEquals(CARRIER, latch.files().get(1).fingerprint().carrierSha1());
    }
}
