package games.brennan.dungeontrain.net;

import games.brennan.dungeontrain.client.review.ReviewClientState;
import games.brennan.dungeontrain.editor.review.ReviewAnchor;
import games.brennan.dungeontrain.editor.review.ReviewPhase;
import games.brennan.dungeontrain.editor.review.ReviewRow;
import games.brennan.dungeontrain.editor.review.ReviewStatus;
import games.brennan.dungeontrain.editor.review.ReviewVote;
import io.netty.buffer.Unpooled;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Wire round trips for Review Builds: read positionally, so a slipped field would show as the wrong one. */
final class ReviewPacketsTest {

    private static final ReviewRow FULL = new ReviewRow(41, "track", "tunnel_section", "brick_arch", "Alex", "stone",
        10, 14, 13, 1_766_700_000_000L, 5, 2, 1, ReviewVote.SUPER, true, "Lovely arch.", "pending", false);
    private static final ReviewRow PLAIN = new ReviewRow(42, "carriage", "", "cabin", "Sam", "",
        9, 7, 7, 0L, 0, 0, 0, ReviewVote.NONE, false, "", "", true);

    private static ReviewStatePacket state(ReviewPhase phase) {
        return new ReviewStatePacket(phase, 41, List.of(FULL, PLAIN), 1, true, List.of(
            new ReviewAnchor(ReviewAnchor.Spot.ENTRANCE, new BlockPos(100, -58, 641), Direction.WEST),
            new ReviewAnchor(ReviewAnchor.Spot.EXIT, new BlockPos(-120, -58, 641), Direction.EAST),
            new ReviewAnchor(ReviewAnchor.Spot.SEE_BUILD, new BlockPos(90, 151, -160), Direction.WEST)),
            ReviewStatus.VOTE_SAVED);
    }

    private static <T> T roundTrip(StreamCodec<FriendlyByteBuf, T> codec, T packet) {
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        codec.encode(buf, packet);
        T back = codec.decode(buf);
        assertEquals(0, buf.readableBytes(), "every byte written is read");
        return back;
    }

    @Test
    @DisplayName("the whole state survives the wire in every phase")
    void stateRoundTrip() {
        for (ReviewPhase phase : ReviewPhase.values()) {
            assertEquals(state(phase), roundTrip(ReviewStatePacket.STREAM_CODEC, state(phase)), phase.name());
        }
    }

    @Test
    @DisplayName("a review that ended carries its reason and nothing else")
    void endedRoundTrip() {
        ReviewStatePacket ended = ReviewStatePacket.ended(ReviewPhase.EMPTY, ReviewStatus.EMPTY);
        assertEquals(ended, roundTrip(ReviewStatePacket.STREAM_CODEC, ended));
        assertFalse(ended.phase().active());
    }

    @Test
    @DisplayName("relay text longer than the wire allows costs its tail, not the connection")
    void overLongTextIsCut() {
        ReviewRow wordy = new ReviewRow(1, "carriage", "", "n".repeat(200), "o".repeat(200), "", 1, 1, 1, 0L, 0, 0, 0,
            ReviewVote.UP, false, "c".repeat(900), "approved", true);
        ReviewStatePacket back = roundTrip(ReviewStatePacket.STREAM_CODEC, new ReviewStatePacket(
            ReviewPhase.TESTING, 1, List.of(wordy), 0, false, List.of(), null));
        assertEquals(64, back.rows().get(0).buildName().length());
        assertEquals(ReviewCommentPacket.TEXT_MAX, back.rows().get(0).myComment().length());
        assertEquals("", back.statusKey());
    }

    @Test
    @DisplayName("a comment is tidied to one plain line of at most 280 characters, and survives the wire")
    void commentRoundTrip() {
        ReviewCommentPacket packet = new ReviewCommentPacket(41, "  Nice\n\u00a7cdoors\u0007  ");
        assertEquals("Nice cdoors", packet.text());
        assertEquals(packet, roundTrip(ReviewCommentPacket.STREAM_CODEC, packet));
        assertEquals(280, new ReviewCommentPacket(41, "x".repeat(1000)).text().length());
        assertEquals("", new ReviewCommentPacket(41, null).text());
    }

    @Test
    @DisplayName("the client holder shows the last packet, tells its listeners, and forgets on clear")
    void clientHolder() {
        List<ReviewPhase> heard = new ArrayList<>();
        java.util.function.Consumer<ReviewStatePacket> listener = p -> heard.add(p.phase());
        ReviewClientState.addListener(listener);
        try {
            ReviewClientState.accept(state(ReviewPhase.TESTING));
            assertTrue(ReviewClientState.active());
            assertEquals(FULL, ReviewClientState.current().orElseThrow());
            assertEquals(2, ReviewClientState.rows().size());
            assertEquals(3, ReviewClientState.anchors().size());
            ReviewClientState.clear();
            assertFalse(ReviewClientState.active());
            assertTrue(ReviewClientState.current().isEmpty());
            assertEquals(List.of(ReviewPhase.TESTING, ReviewPhase.NONE), heard);
        } finally {
            ReviewClientState.removeListener(listener);
        }
    }
}
