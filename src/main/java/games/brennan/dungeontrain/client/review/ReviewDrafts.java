package games.brennan.dungeontrain.client.review;

import games.brennan.dungeontrain.editor.review.ReviewRow;
import games.brennan.dungeontrain.net.ReviewStatePacket;

import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Comments sent but not yet taken, by build. One that is refused is still here when the comment screen opens
 * again, so nobody types it twice. Forgotten once the build carries it, and all of them when the review ends.
 */
final class ReviewDrafts {

    private static volatile Map<Integer, String> drafts = Map.of();

    private ReviewDrafts() {}

    /** Keep {@code text} until the server has it. Empty text is a comment being taken back. */
    static void remember(int relayId, String text) {
        drafts = Stream.concat(drafts.entrySet().stream().filter(e -> e.getKey() != relayId),
                Stream.of(Map.entry(relayId, text)))
            .collect(Collectors.toUnmodifiableMap(Map.Entry::getKey, Map.Entry::getValue));
    }

    static void forget(int relayId) {
        drafts = drafts.entrySet().stream().filter(e -> e.getKey() != relayId)
            .collect(Collectors.toUnmodifiableMap(Map.Entry::getKey, Map.Entry::getValue));
    }

    /** What the comment box opens on: the text last sent, or the comment that stands. */
    static String textFor(ReviewRow row) {
        return drafts.getOrDefault(row.id(), row.myComment());
    }

    /** Drop what {@code state} shows was taken, or everything when it says the review is over. */
    static void follow(ReviewStatePacket state) {
        if (drafts.isEmpty()) return;
        if (!state.phase().active()) {
            drafts = Map.of();
            return;
        }
        state.rows().stream().filter(row -> row.myComment().equals(drafts.get(row.id())))
            .map(ReviewRow::id).forEach(ReviewDrafts::forget);
    }
}
