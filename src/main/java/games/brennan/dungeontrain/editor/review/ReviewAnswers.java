package games.brennan.dungeontrain.editor.review;

import games.brennan.dungeontrain.event.ContentModeMirror;
import games.brennan.dungeontrain.net.relay.RelayTarget;
import games.brennan.dungeontrain.net.relay.SharedCarriageClient;
import net.minecraft.server.level.ServerPlayer;

/**
 * What a reviewer says about a build: a vote, a comment. Advice to the author and to whoever approves
 * builds; neither is decided here.
 *
 * <p>The row changes only once the relay has taken the answer, so what the panel shows is what was
 * counted. A late answer is filed by build id, wherever the player has moved on to.</p>
 */
public final class ReviewAnswers {

    private ReviewAnswers() {}

    /** Vote on the current build, or change the vote. */
    public static boolean vote(ServerPlayer player, ReviewVote vote) {
        ReviewSession session = ReviewService.requireSettled(player);
        if (session == null || ReviewService.refused(player, session)) return false;
        int id = session.currentId();
        ReviewLink.await(player, SharedCarriageClient.reviewVote(player.getUUID().toString(),
            player.getGameProfile().getName(), id, vote, RelayTarget.dev()), (now, answer) -> onVote(now, id, vote, answer));
        return true;
    }

    private static void onVote(ServerPlayer player, int id, ReviewVote vote, SharedCarriageClient.ReviewVoteResult answer) {
        ReviewSession session = ReviewSessions.get(player.getUUID());
        if (session == null) return;
        if (answer == null || answer.status() != SharedCarriageClient.ReviewStatus.OK) {
            ReviewLink.show(player, session.withStatus(answer == null ? ReviewStatus.UNREACHABLE
                : refusal(answer.status(), answer.reason(), ReviewStatus.VOTE_FAILED)));
            return;
        }
        ReviewSession.Queue queue = answer.superLeft() < 0 ? session.queue() : session.queue().withSuperLeft(answer.superLeft());
        ReviewRow row = ReviewQueueOrder.find(queue.rows(), id).orElse(null);
        ReviewLink.show(player, session.withQueue(row == null ? queue : queue.withRow(row.withVote(vote)))
            .withStatus(ReviewStatus.VOTE_SAVED));
    }

    /**
     * Say something about a listed build, replacing what this player said before; empty text takes it back.
     * Never for a Kid account: what they write would be read by strangers.
     */
    public static boolean comment(ServerPlayer player, int relayId, String text) {
        ReviewSession session = ReviewService.require(player);
        if (session == null || ReviewService.refused(player, session)) return false;
        String problem = ContentModeMirror.isKid(player) ? ReviewStatus.COMMENT_KID
            : ReviewQueueOrder.find(session.queue().rows(), relayId).isEmpty() ? ReviewStatus.GONE : null;
        if (problem != null) {
            ReviewLink.show(player, session.withStatus(problem));
            return false;
        }
        ReviewLink.await(player, SharedCarriageClient.reviewComment(player.getUUID().toString(),
            player.getGameProfile().getName(), relayId, text, RelayTarget.dev()),
            (now, answer) -> onComment(now, relayId, text, answer));
        return true;
    }

    private static void onComment(ServerPlayer player, int id, String text, SharedCarriageClient.ReviewCommentResult answer) {
        ReviewSession session = ReviewSessions.get(player.getUUID());
        if (session == null) return;
        if (answer == null || answer.status() != SharedCarriageClient.ReviewStatus.OK) {
            ReviewLink.show(player, session.withStatus(answer == null ? ReviewStatus.UNREACHABLE
                : refusal(answer.status(), answer.reason(), ReviewStatus.COMMENT_FAILED)));
            return;
        }
        ReviewRow row = ReviewQueueOrder.find(session.queue().rows(), id).orElse(null);
        ReviewSession.Queue queue = row == null ? session.queue() : session.queue().withRow(row.withComment(text, answer.state()));
        ReviewLink.show(player, session.withQueue(queue).withStatus(text.isEmpty() ? ReviewStatus.COMMENT_REMOVED
            : "pending".equals(answer.state()) ? ReviewStatus.COMMENT_PENDING : ReviewStatus.COMMENT_SAVED));
    }

    private static String refusal(SharedCarriageClient.ReviewStatus status, String reason, String fallback) {
        return switch (status) {
            case NOT_AVAILABLE -> ReviewStatus.NOT_AVAILABLE;
            case REFUSED -> ReviewStatus.ofReason(reason, fallback);
            default -> fallback;
        };
    }
}
