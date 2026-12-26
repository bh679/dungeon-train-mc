package games.brennan.dungeontrain.net.relay;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import games.brennan.dungeontrain.builder.relay.BuilderProfileCap;
import games.brennan.dungeontrain.builder.relay.ReviewTally;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * Pins the {@code cap} half of the {@code /carriages/mine} reply: the owner's own profile cap, which
 * the upload guard measures against. A relay that predates the field must read as the old default,
 * never as zero — a zero cap would refuse every save as "full".
 */
final class SharedCarriageMineParseTest {

    private static JsonObject json(String s) {
        return JsonParser.parseString(s).getAsJsonObject();
    }

    @Test
    @DisplayName("a reported per-player cap is kept")
    void reportedCap() {
        SharedCarriageClient.Mine mine = SharedCarriageClient.parseMine(json(
                "{\"ok\":true,\"count\":1,\"cap\":2000,\"carriages\":[{\"id\":7,\"visibility\":\"profile\"}]}"));
        assertNotNull(mine);
        assertEquals(2000, mine.cap());
        assertEquals(1, mine.builds().size());
        assertEquals(1, BuilderProfileCap.used(mine.builds()));
    }

    @Test
    @DisplayName("an older relay with no cap falls back to the default")
    void missingCap() {
        SharedCarriageClient.Mine mine = SharedCarriageClient.parseMine(json(
                "{\"ok\":true,\"count\":0,\"carriages\":[]}"));
        assertNotNull(mine);
        assertEquals(BuilderProfileCap.DEFAULT_PROFILE_BUILDS, mine.cap());
    }

    @Test
    @DisplayName("a zero, negative or non-numeric cap falls back to the default")
    void unusableCap() {
        for (String cap : new String[] {"0", "-5", "\"lots\"", "null"}) {
            SharedCarriageClient.Mine mine = SharedCarriageClient.parseMine(json(
                    "{\"ok\":true,\"cap\":" + cap + ",\"carriages\":[]}"));
            assertNotNull(mine, cap);
            assertEquals(BuilderProfileCap.DEFAULT_PROFILE_BUILDS, mine.cap(), cap);
        }
    }

    @Test
    @DisplayName("a row's review verdict and the reviewer's comment are read; a relay without them reads as empty")
    void reviewComment() {
        SharedCarriageClient.Mine mine = SharedCarriageClient.parseMine(json(
                "{\"ok\":true,\"cap\":10,\"carriages\":[{\"id\":7,\"review\":\"feedback\","
                + "\"reviewComment\":\"More light.\"},{\"id\":8,\"review\":\"accepted\",\"reviewComment\":null},{\"id\":9}]}"));
        assertNotNull(mine);
        assertEquals("feedback", mine.builds().get(0).review());
        assertEquals("More light.", mine.builds().get(0).reviewComment());
        assertEquals("", mine.builds().get(1).reviewComment(), "null is nothing said");
        assertEquals("", mine.builds().get(2).reviewComment(), "an older relay sends no field");
    }

    @Test
    @DisplayName("a row's review votes and comments are read; a relay without them reads as none")
    void reviewTally() {
        SharedCarriageClient.Mine mine = SharedCarriageClient.parseMine(json(
                "{\"ok\":true,\"cap\":10,\"carriages\":[{\"id\":7,\"reviewUp\":4,\"reviewDown\":1,\"reviewStars\":2,"
                + "\"reviewComments\":[{\"name\":\"Alex\",\"text\":\"Nice \u00a7cdoors\",\"ts\":5},{\"name\":\"Sam\"},3]},"
                + "{\"id\":8,\"reviewUp\":null,\"reviewComments\":\"none\"},{\"id\":9}]}"));
        assertNotNull(mine);
        ReviewTally tally = mine.builds().get(0).reviews();
        assertEquals(4, tally.up());
        assertEquals(1, tally.down());
        assertEquals(2, tally.stars());
        assertEquals(List.of(new ReviewTally.Comment("Alex", "Nice cdoors", 5L)), tally.comments(),
                "formatting codes are taken out, and a comment with no words is no comment");
        assertEquals(ReviewTally.EMPTY, mine.builds().get(1).reviews());
        assertEquals(ReviewTally.EMPTY, mine.builds().get(2).reviews());
    }

    @Test
    @DisplayName("no carriages array is an unusable reply, not an empty profile")
    void unusableReply() {
        assertNull(SharedCarriageClient.parseMine(json("{\"ok\":true}")));
        assertNull(SharedCarriageClient.parseMine(null));
    }

    @Test
    @DisplayName("a row's dims and stored blob length are read; a relay without them reads as zero")
    void sizeFields() {
        SharedCarriageClient.Mine mine = SharedCarriageClient.parseMine(json(
                "{\"ok\":true,\"cap\":10,\"carriages\":[{\"id\":7,\"dims\":{\"l\":64,\"h\":64,\"w\":64},"
                + "\"blocksChars\":543128},{\"id\":8}]}"));
        assertNotNull(mine);
        SharedCarriageClient.ProfileBuild big = mine.builds().get(0);
        assertEquals(64, big.l());
        assertEquals(64, big.w());
        assertEquals(543_128L, big.blocksChars());
        assertEquals(0L, mine.builds().get(1).blocksChars());
        assertEquals(0, mine.builds().get(1).l());
    }
}
