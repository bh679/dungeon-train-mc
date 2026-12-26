package games.brennan.dungeontrain.net.relay;

import games.brennan.dungeontrain.editor.review.ReviewRow;
import games.brennan.dungeontrain.editor.review.ReviewVote;
import games.brennan.dungeontrain.net.relay.SharedCarriageClient.CallStatus;
import games.brennan.dungeontrain.net.relay.SharedCarriageClient.ReviewStatus;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import javax.net.ssl.SSLSession;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpHeaders;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Pins how the relay's Review Builds answers are read, a relay without the routes included. */
final class SharedCarriageReviewParseTest {

    private record Answer(int statusCode, String body) implements HttpResponse<String> {
        @Override public HttpRequest request() { return null; }
        @Override public Optional<HttpResponse<String>> previousResponse() { return Optional.empty(); }
        @Override public HttpHeaders headers() { return HttpHeaders.of(Map.of(), (a, b) -> true); }
        @Override public Optional<SSLSession> sslSession() { return Optional.empty(); }
        @Override public URI uri() { return URI.create("http://localhost/"); }
        @Override public HttpClient.Version version() { return HttpClient.Version.HTTP_1_1; }
    }

    @Test
    @DisplayName("a full queue row is read field by field")
    void fullRow() {
        SharedCarriageClient.ReviewQueue queue = SharedCarriageClient.parseReviewQueue(new Answer(200,
            "{\"ok\":true,\"superLeft\":1,\"carriages\":[{\"id\":7,\"kind\":\"track\",\"subKind\":\"tile\","
            + "\"buildName\":\"rails\",\"ownerName\":\"Alex\",\"stage\":\"stone\",\"l\":4,\"h\":2,\"w\":5,"
            + "\"updatedTs\":1766700000000,\"blocksChars\":900,\"up\":3,\"down\":1,\"stars\":2,\"myVote\":\"super\","
            + "\"myVoteStale\":true,\"myComment\":\"Nice\",\"myCommentState\":\"pending\"}]}"));
        assertEquals(ReviewStatus.OK, queue.status());
        assertEquals(1, queue.superLeft());
        assertEquals(List.of(new ReviewRow(7, "track", "tile", "rails", "Alex", "stone", 4, 2, 5, 1766700000000L,
            3, 1, 2, ReviewVote.SUPER, true, "Nice", "pending", true)), queue.rows());
    }

    @Test
    @DisplayName("missing, null and nonsense fields read as nothing; a row with no id is dropped")
    void sparseRows() {
        List<ReviewRow> rows = SharedCarriageClient.parseReviewQueue(new Answer(200,
            "{\"ok\":true,\"carriages\":[{\"id\":7},{\"id\":8,\"up\":\"lots\",\"myVote\":\"sideways\",\"ownerName\":null,"
            + "\"myVoteStale\":\"yes\"},{\"kind\":\"carriage\"},5]}")).rows();
        assertEquals(List.of(7, 8), rows.stream().map(ReviewRow::id).toList());
        assertEquals(ReviewVote.NONE, rows.get(1).myVote());
        assertEquals(0, rows.get(1).up());
        assertEquals("", rows.get(1).ownerName());
        assertFalse(rows.get(1).voted());
    }

    @Test
    @DisplayName("a relay without the route, one that is broken, and one that cannot be reached are told apart")
    void queueFailures() {
        assertNull(SharedCarriageClient.parseReviewQueue(null));
        assertEquals(ReviewStatus.NOT_AVAILABLE, SharedCarriageClient.parseReviewQueue(new Answer(404, "Not found")).status());
        assertEquals(ReviewStatus.ERROR, SharedCarriageClient.parseReviewQueue(new Answer(500, "")).status());
        assertEquals(ReviewStatus.ERROR, SharedCarriageClient.parseReviewQueue(new Answer(200, "{\"ok\":true}")).status());
    }

    @Test
    @DisplayName("a vote's answer carries the stars left, and a refusal its reason")
    void voteAnswers() {
        SharedCarriageClient.ReviewVoteResult ok = SharedCarriageClient.parseReviewVote(new Answer(200,
            "{\"ok\":true,\"id\":7,\"vote\":\"super\",\"changed\":true,\"superLeft\":0}"));
        assertEquals(ReviewStatus.OK, ok.status());
        assertEquals(0, ok.superLeft());
        SharedCarriageClient.ReviewVoteResult spent = SharedCarriageClient.parseReviewVote(new Answer(200,
            "{\"ok\":false,\"reason\":\"super_spent\"}"));
        assertEquals(ReviewStatus.REFUSED, spent.status());
        assertEquals("super_spent", spent.reason());
        assertEquals(-1, spent.superLeft(), "not said, so what is known stands");
        assertEquals(ReviewStatus.NOT_AVAILABLE, SharedCarriageClient.parseReviewVote(new Answer(404, "")).status());
        assertNull(SharedCarriageClient.parseReviewVote(null));
    }

    @Test
    @DisplayName("a comment's answer says whether it is waiting to be checked")
    void commentAnswers() {
        assertEquals("pending", SharedCarriageClient.parseReviewComment(new Answer(200,
            "{\"ok\":true,\"id\":7,\"state\":\"pending\"}")).state());
        assertEquals("comment_rejected", SharedCarriageClient.parseReviewComment(new Answer(200,
            "{\"ok\":false,\"reason\":\"comment_rejected\"}")).reason());
    }

    @Test
    @DisplayName("a build that has left review is told apart from one that never was, and from a broken relay")
    void fetchFailures() {
        assertEquals(CallStatus.FORBIDDEN, SharedCarriageClient.parseReviewFetch(new Answer(200,
            "{\"ok\":false,\"reason\":\"not_in_review\"}")).status());
        assertEquals(CallStatus.UNKNOWN, SharedCarriageClient.parseReviewFetch(new Answer(404, "")).status());
        assertEquals(CallStatus.ERROR, SharedCarriageClient.parseReviewFetch(new Answer(500, "")).status());
        assertTrue(SharedCarriageClient.parseReviewFetch(new Answer(500, "")).build() == null);
    }
}
