package games.brennan.dungeontrain.cheat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Which unverified files the in-session re-check reads again. Pure: no engine, no server. */
class UnverifiedFileRecheckTest {

    private static ModFileFingerprint file(String name, long size) {
        return new ModFileFingerprint(name, size, "0".repeat(40), 0, List.of(name.replace(".jar", "")));
    }

    private static Function<ModFileFingerprint, UnapprovedModIntegrity.Tier> tiers(
            Map<String, UnapprovedModIntegrity.Tier> byName) {
        return f -> byName.getOrDefault(f.fileName(), UnapprovedModIntegrity.Tier.VERIFIED);
    }

    @Test
    @DisplayName("Only plausible files are read again: verified, unknown and suspect ones are left alone")
    void onlyPlausible() {
        var files = List.of(file("betterend.jar", 97_673_952), file("ok.jar", 10), file("odd.jar", 20),
            file("cheat.jar", 30));
        var tier = tiers(Map.of(
            "betterend.jar", UnapprovedModIntegrity.Tier.PLAUSIBLE,
            "odd.jar", UnapprovedModIntegrity.Tier.UNKNOWN,
            "cheat.jar", UnapprovedModIntegrity.Tier.SUSPECT));

        assertEquals(List.of("betterend.jar"), UnverifiedFileRecheck.pick(files, tier, Long.MAX_VALUE));
    }

    @Test
    @DisplayName("A round reads the smallest candidates first and stops at its byte budget")
    void byteBudget() {
        var files = List.of(file("c.jar", 300), file("a.jar", 100), file("b.jar", 200));
        var tier = tiers(Map.of(
            "a.jar", UnapprovedModIntegrity.Tier.PLAUSIBLE,
            "b.jar", UnapprovedModIntegrity.Tier.PLAUSIBLE,
            "c.jar", UnapprovedModIntegrity.Tier.PLAUSIBLE));

        assertEquals(List.of("a.jar", "b.jar"), UnverifiedFileRecheck.pick(files, tier, 350));
    }

    @Test
    @DisplayName("Nothing unverified means nothing to read again")
    void nothingToDo() {
        assertEquals(List.of(), UnverifiedFileRecheck.pick(List.of(file("ok.jar", 10)), tiers(Map.of()), Long.MAX_VALUE));
    }
}
