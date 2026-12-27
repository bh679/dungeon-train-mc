package games.brennan.dungeontrain.net.handshake;

import games.brennan.dungeontrain.net.handshake.VersionVerdict.Outcome;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Who gets in, and who is told to update. Only an equal protocol version ever gets in. */
final class VersionVerdictTest {

    private static Outcome outcome(String joiner, String joinerProtocol, String host, String hostProtocol) {
        return VersionVerdict.of(joiner, joinerProtocol, host, hostProtocol).outcome();
    }

    @Test
    void sameProtocolGetsIn() {
        assertEquals(Outcome.MATCH, outcome("0.2792.0", "abc", "0.2792.0", "abc"));
    }

    /** Releases that changed no packet may play together: the auto-release ticks are all like this. */
    @Test
    void differentReleasesWithTheSameProtocolGetIn() {
        assertTrue(VersionVerdict.of("0.2789.0", "abc", "0.2792.0", "abc").matches());
    }

    @Test
    void olderJoinerIsToldToUpdate() {
        assertEquals(Outcome.JOINER_BEHIND, outcome("0.2780.0", "old", "0.2792.0", "new"));
    }

    @Test
    void newerJoinerIsToldTheHostIsBehind() {
        assertEquals(Outcome.JOINER_AHEAD, outcome("0.2795.0", "new", "0.2792.0", "old"));
    }

    @Test
    void versionsCompareAsNumbersNotText() {
        assertEquals(Outcome.JOINER_BEHIND, outcome("0.999.0", "a", "0.2792.0", "b"));
        assertEquals(Outcome.JOINER_AHEAD, outcome("1.0.0", "a", "0.2792.0", "b"));
        assertEquals(Outcome.JOINER_BEHIND, outcome("0.2792", "a", "0.2792.1", "b"));
    }

    @Test
    void sameNumberDifferentPacketsIsADifferentBuild() {
        assertEquals(Outcome.SAME_VERSION_DIFFERENT_BUILD, outcome("0.2792.0", "a", "0.2792.0", "b"));
        assertEquals(Outcome.SAME_VERSION_DIFFERENT_BUILD, outcome("0.2792.0-dev", "a", "0.2792.0", "b"));
    }

    /** Nothing that fails to parse may ever read as a match, or point the update the wrong way. */
    @Test
    void oddInputNeverMatchesAndNeverPicksASide() {
        assertEquals(Outcome.SAME_VERSION_DIFFERENT_BUILD, outcome("banana", "a", "0.2792.0", "b"));
        assertEquals(Outcome.SAME_VERSION_DIFFERENT_BUILD, outcome(null, null, "0.2792.0", "b"));
        assertFalse(VersionVerdict.of("0.2792.0", "", "0.2792.0", "").matches());
        assertFalse(VersionVerdict.of("0.2792.0", null, "0.2792.0", null).matches());
    }

    @Test
    void versionsFromTheOtherSideAreCleanedBeforeTheyAreShown() {
        VersionVerdict verdict = VersionVerdict.of("0.1\n§kEVIL <click>", "a", "0.2792.0", "b");
        assertEquals("unknown", verdict.joinerVersion());
        assertEquals("0.2792.0", verdict.hostVersion());
    }

    @Test
    void differingNamesAreChangedAddedAndRemovedFiles() {
        Map<String, String> mine = Map.of("net/A", "1", "net/B", "2", "net/OnlyMine", "3");
        Map<String, String> theirs = Map.of("net/A", "1", "net/B", "9", "net/OnlyTheirs", "4");
        assertEquals(List.of("net/B", "net/OnlyMine", "net/OnlyTheirs"), VersionVerdict.differing(mine, theirs));
        assertEquals(List.of(), VersionVerdict.differing(mine, mine));
    }

    @Test
    void namesForTheLogAreCleaned() {
        assertEquals(List.of("net/CometPacket"),
            VersionVerdict.cleanNames(List.of("net/CometPacket", "bad name\n[ERROR] fake log line", "")));
    }
}
