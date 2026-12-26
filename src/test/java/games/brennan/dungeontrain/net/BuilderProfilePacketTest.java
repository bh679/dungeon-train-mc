package games.brennan.dungeontrain.net;

import games.brennan.dungeontrain.builder.relay.BuilderReviewState;
import games.brennan.dungeontrain.builder.relay.ReviewTally;
import games.brennan.dungeontrain.net.relay.SharedCarriageClient;
import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Wire-format round trips for the profile the My Builds screen draws.
 *
 * <p>Every field here is read positionally out of one flat buffer, so a field added in the writer and
 * missed in the reader does not fail — it slides every later field along by one and the screen shows a
 * stage where a review state should be. That is the failure this pins.</p>
 */
final class BuilderProfilePacketTest {

    /** Whose profile these replies are about — the owner fields ride along on every one. */
    private static final String MINE = "11111111-1111-4111-8111-111111111111";

    @Test
    @DisplayName("what reviewers voted and said survives the wire, and a build after it is still read right")
    void reviewsRoundTrip() {
        ReviewTally tally = new ReviewTally(5, 2, 1, List.of(
                new ReviewTally.Comment("Alex", "Great doors.", 1_766_700_000_000L),
                new ReviewTally.Comment("Sam", "A bit dark.", 1_766_600_000_000L)));
        BuilderProfilePacket.Entry reviewed = new BuilderProfilePacket.Entry(46, "carriage", "", "lantern_car", true,
                "approved", BuilderReviewState.SUBMITTED, "stone", 2, false, MINE, "Brennan", false,
                games.brennan.dungeontrain.builder.relay.SubmitNote.EMPTY, "", "", "", 9, 7, 7, 1234L, tally);
        BuilderProfilePacket.Entry after = new BuilderProfilePacket.Entry(47, "carriage", "", "quiet_car", true,
                "approved", BuilderReviewState.NONE, "stone", 0, false, MINE, "Brennan", false);
        BuilderProfilePacket original = new BuilderProfilePacket(BuilderProfilePacket.Status.OK,
                List.of(reviewed, after), MINE, "Brennan", true);
        BuilderProfilePacket back = roundTrip(original);
        assertEquals(original, back);
        assertEquals(tally, back.builds().get(0).reviews());
        assertTrue(back.builds().get(1).reviews().isEmpty());
        ReviewTally kid = reviewed.withoutReviewComments().reviews();
        assertEquals(new ReviewTally(5, 2, 1, List.of()), kid, "a Kid account sees votes, not words");
    }

    @Test
    @DisplayName("the author's submission answers survive the wire")
    void noteRoundTrip() {
        BuilderProfilePacket original = new BuilderProfilePacket(BuilderProfilePacket.Status.OK, List.of(
                new BuilderProfilePacket.Entry(43, "carriage", "", "trap", true,
                        "approved", BuilderReviewState.SUBMITTED, "stone", 1,
                        false, MINE, "Brennan", false,
                        new games.brennan.dungeontrain.builder.relay.SubmitNote("lever first", "two diamonds", "near the engine"))),
                MINE, "Brennan", true);
        BuilderProfilePacket back = roundTrip(original);
        assertEquals(original, back);
        assertEquals("two diamonds", back.builds().get(0).note().loot());
    }

    @Test
    @DisplayName("a build's submission state survives the wire alongside everything else")
    void entryRoundTrip() {
        BuilderProfilePacket original = new BuilderProfilePacket(BuilderProfilePacket.Status.OK, List.of(
                new BuilderProfilePacket.Entry(41, "carriage", "", "brick_cabin", true,
                        "approved", BuilderReviewState.SUBMITTED, "stone", 12,
                        true, MINE, "Brennan", false),
                new BuilderProfilePacket.Entry(42, "portal_room", "", "library", false,
                        "approved", BuilderReviewState.NONE, "", 0,
                        false, MINE, "Brennan", true)),
                MINE, "Brennan", true);
        assertEquals(original, roundTrip(original));
    }

    @Test
    @DisplayName("a status with no builds still round-trips its reason")
    void statusRoundTrip() {
        for (BuilderProfilePacket.Status status : BuilderProfilePacket.Status.values()) {
            BuilderProfilePacket original = BuilderProfilePacket.of(status, MINE, "Brennan", true);
            assertEquals(original, roundTrip(original), "the screen tells these six apart: " + status);
        }
    }

    @Test
    @DisplayName("a relay too old to send a review state is read as never-submitted, not as blank")
    void relayWithoutReview() {
        // What SharedCarriageClient.listMine produces from a row with no `review` field: the empty
        // string. It must not reach the screen, which looks up lang keys by this value.
        SharedCarriageClient.ProfileBuild row = new SharedCarriageClient.ProfileBuild(
                7, "carriage", "", "brick_cabin", "published", "builder", "stone", "approved", "",
                7, 5, 5, 3, 1L, false, MINE, "Brennan", false);
        BuilderProfilePacket packet = BuilderProfilePacket.of(List.of(row), MINE, "Brennan", true);
        assertEquals(BuilderReviewState.NONE, packet.builds().get(0).review());
        assertEquals(packet, roundTrip(packet));
    }

    @Test
    @DisplayName("the star and the build's owner survive the wire")
    void favouriteRoundTrip() {
        // Appended last in a hand-written positional codec, so a reader that stopped early would
        // silently drop them rather than fail — which is what this pins.
        SharedCarriageClient.ProfileBuild starred = new SharedCarriageClient.ProfileBuild(
                9, "carriage", "", "brick_cabin", "profile", "builder", "stone", "approved", "none",
                7, 5, 5, 0, 1L, true, "22222222-2222-4222-8222-222222222222", "Someone", false);
        BuilderProfilePacket packet = BuilderProfilePacket.of(List.of(starred), MINE, "Brennan", false);
        BuilderProfilePacket.Entry entry = packet.builds().get(0);
        assertTrue(entry.favourite());
        assertEquals("Someone", entry.ownerName());
        assertEquals(packet, roundTrip(packet));
    }

    @Test
    @DisplayName("a stock-template copy is flagged on the wire, and read as a build from an older relay")
    void templateCopyRoundTrip() {
        SharedCarriageClient.ProfileBuild copy = new SharedCarriageClient.ProfileBuild(
                10, "part", "walls", "copper", "profile", "builder", "stone", "approved", "none",
                7, 5, 5, 0, 1L, false, MINE, "Brennan", true);
        BuilderProfilePacket packet = BuilderProfilePacket.of(List.of(copy), MINE, "Brennan", true);
        assertTrue(packet.builds().get(0).templateCopy());
        assertEquals(packet, roundTrip(packet));
    }

    @Test
    @DisplayName("the reviewer's comment survives the wire beside the verdict, and is empty when unsaid")
    void reviewCommentRoundTrip() {
        BuilderProfilePacket.Entry told = new BuilderProfilePacket.Entry(44, "carriage", "", "lantern_car", true,
                "approved", BuilderReviewState.FEEDBACK, "stone", 2, false, MINE, "Brennan", false,
                games.brennan.dungeontrain.builder.relay.SubmitNote.EMPTY, "Doors should open outward.");
        BuilderProfilePacket.Entry silent = new BuilderProfilePacket.Entry(45, "carriage", "", "quiet_car", true,
                "approved", BuilderReviewState.ACCEPTED, "stone", 0, false, MINE, "Brennan", false);
        BuilderProfilePacket back = roundTrip(new BuilderProfilePacket(BuilderProfilePacket.Status.OK,
                List.of(told, silent), MINE, "Brennan", true));
        assertEquals("Doors should open outward.", back.builds().get(0).reviewComment());
        assertEquals("", back.builds().get(1).reviewComment());
        assertEquals(told, back.builds().get(0));
        assertEquals(silent.withReview(BuilderReviewState.DECLINED, "Too dark.", "", ""),
                back.builds().get(1).withReview(BuilderReviewState.DECLINED, "Too dark.", "", ""),
                "the optimistic flip changes only the verdict and the comment");
    }

    @Test
    @DisplayName("a build's dims and stored blob length ride the listing, the review flip and the wire")
    void sizeRoundTrip() {
        SharedCarriageClient.ProfileBuild room = new SharedCarriageClient.ProfileBuild(
                46, "portal_room", "", "library", "profile", "builder", "", "approved", "none",
                64, 64, 64, 0, 1L, false, MINE, "Brennan", false,
                games.brennan.dungeontrain.builder.relay.SubmitNote.EMPTY, "", "", "", 543_128L);
        BuilderProfilePacket packet = BuilderProfilePacket.of(List.of(room), MINE, "Brennan", true);
        BuilderProfilePacket.Entry entry = roundTrip(packet).builds().get(0);
        assertEquals(64, entry.l());
        assertEquals(64, entry.h());
        assertEquals(64, entry.w());
        assertEquals(543_128L, entry.blocksChars());
        assertEquals(543_128L, entry.withReview(BuilderReviewState.ACCEPTED, "", "", "").blocksChars());
        assertEquals(packet, roundTrip(packet));
    }

    private static BuilderProfilePacket roundTrip(BuilderProfilePacket packet) {
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        BuilderProfilePacket.STREAM_CODEC.encode(buf, packet);
        return BuilderProfilePacket.STREAM_CODEC.decode(buf);
    }
}
