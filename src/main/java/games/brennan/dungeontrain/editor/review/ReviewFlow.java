package games.brennan.dungeontrain.editor.review;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.builder.relay.BuilderRelayStage;
import games.brennan.dungeontrain.command.ScratchTests;
import games.brennan.dungeontrain.editor.ReviewBuildPlot;
import games.brennan.dungeontrain.editor.workbench.WorkbenchTestScratch;
import games.brennan.dungeontrain.event.ContentModeMirror;
import games.brennan.dungeontrain.net.relay.RelayTarget;
import games.brennan.dungeontrain.net.relay.SharedCarriageClient;
import games.brennan.dungeontrain.world.DungeonTrainWorldData;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.level.ServerPlayer;
import org.slf4j.Logger;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.BiConsumer;

/**
 * How a build gets from the queue to standing round the player: fetch the list, pick a row, fetch its
 * blocks, shelve them, run its test. {@link ReviewService} holds the buttons; this is what they set off.
 *
 * <p>The build they are in stays standing until the next one is ready, so a slow relay leaves them somewhere
 * rather than nowhere. A build this world cannot stand up is passed over, at most {@link #MAX_SKIPS} in a
 * row, so a queue of nothing but those ends in a message instead of a loop.</p>
 */
final class ReviewFlow {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** Builds passed over in one press before giving up. */
    static final int MAX_SKIPS = 8;
    /** How old the list may get before moving on asks for it again. */
    private static final long REFRESH_AFTER_MILLIS = 2 * 60 * 1000L;

    private ReviewFlow() {}

    // ---- the queue ----

    /** Run {@code then} with a list no older than {@link #REFRESH_AFTER_MILLIS} and right for the player's mode. */
    static void withFreshQueue(ServerPlayer player, ReviewSession session, BiConsumer<ServerPlayer, ReviewSession> then) {
        boolean kid = ContentModeMirror.isKid(player);
        boolean fresh = kid == session.queue().kid()
            && System.currentTimeMillis() - session.queue().fetchedAt() < REFRESH_AFTER_MILLIS;
        if (fresh) {
            then.accept(player, session);
            return;
        }
        ReviewSession waiting = session.at(session.currentId(), ReviewPhase.LOADING, ReviewStatus.NOTHING);
        ReviewLink.show(player, waiting);
        ReviewLink.await(player, SharedCarriageClient.reviewQueue(player.getUUID().toString(), kid, RelayTarget.dev()),
            (now, answer) -> onQueue(now, waiting.request(), kid, answer, then));
    }

    private static void onQueue(ServerPlayer player, int request, boolean kid, SharedCarriageClient.ReviewQueue answer,
                                BiConsumer<ServerPlayer, ReviewSession> then) {
        ReviewSession session = expecting(player, request);
        if (session == null) return;
        ReviewSession.Queue known = session.queue();
        if (answer == null || answer.status() != SharedCarriageClient.ReviewStatus.OK) {
            // An old list is still a list, unless it was fetched before Kid mode went on.
            if (!known.rows().isEmpty() && known.kid() == kid) {
                then.accept(player, session);
            } else {
                settle(player, session, answer != null && answer.status() == SharedCarriageClient.ReviewStatus.NOT_AVAILABLE
                    ? ReviewStatus.NOT_AVAILABLE : ReviewStatus.UNREACHABLE);
            }
            return;
        }
        then.accept(player, session.withQueue(new ReviewSession.Queue(
            ReviewQueueOrder.refreshed(answer.rows(), known.rows()), known.back(), answer.superLeft(), kid,
            System.currentTimeMillis())));
    }

    /** The session a relay answer was for, or null when the player has since done something else. */
    private static ReviewSession expecting(ServerPlayer player, int request) {
        ReviewSession session = ReviewSessions.get(player.getUUID());
        return session != null && session.request() == request ? session : null;
    }

    // ---- the next build ----

    /** Go to the first build in the queue that is not the current one. */
    static void advance(ServerPlayer player, ReviewSession session) {
        List<ReviewRow> rows = session.queue().rows();
        Optional<ReviewRow> next = ReviewQueueOrder.next(rows, session.queue().back(), session.currentId());
        if (next.isEmpty()) {
            boolean currentListed = session.current() != null;
            settle(player, session, rows.isEmpty() ? ReviewStatus.EMPTY
                : currentListed && session.skips() == 0 ? ReviewStatus.ONLY_ONE : ReviewStatus.NONE_TESTABLE);
            return;
        }
        String key = session.skips() > 0 ? ReviewStatus.SKIPPED
            : next.get().voted() ? ReviewStatus.ALL_VOTED : ReviewStatus.NOTHING;
        load(player, session, next.get().id(), key, true);
    }

    /**
     * Fetch build {@code id} and stand it up.
     *
     * @param skip whether a build that cannot be stood up is passed over for the next. Off for one the player
     *             picked by name, who is told instead
     */
    static void load(ServerPlayer player, ReviewSession session, int id, String key, boolean skip) {
        ScratchTests.withdrawPending(player.getUUID());
        ReviewSession loading = session.withScene(session.scene().withAwaiting(false)).at(id, ReviewPhase.LOADING, key);
        ReviewLink.show(player, loading);
        ReviewLink.await(player, SharedCarriageClient.reviewFetch(player.getUUID().toString(), id, RelayTarget.dev()),
            (now, answer) -> onBuild(now, loading.request(), skip, answer));
        // One they moved on from while its terrain was still coming.
        unshelve(session.currentId());
    }

    private static void onBuild(ServerPlayer player, int request, boolean skip, SharedCarriageClient.FetchResult answer) {
        ReviewSession session = expecting(player, request);
        if (session == null) return;
        SharedCarriageClient.CallStatus status = answer == null ? SharedCarriageClient.CallStatus.ERROR : answer.status();
        switch (status) {
            case OK -> stand(player, session, answer.build(), skip);
            case FORBIDDEN, UNKNOWN -> passOver(player, session, ReviewStatus.GONE, skip);
            // The relay's trouble, not the build's: trying the next would only fail again.
            case ERROR, TIMEOUT -> settle(player, session, ReviewStatus.UNREACHABLE);
        }
    }

    private static void stand(ServerPlayer player, ReviewSession session, SharedCarriageClient.BuildFetch build, boolean skip) {
        int id = session.currentId();
        ReviewRow row = session.current();
        boolean ran = false;
        int prefabsMissing = 0;
        try {
            if (BuilderRelayStage.shelveForReview(build, ReviewShelf.idFor(id), row == null ? "" : row.ownerName())) {
                WorkbenchTestScratch.Result scratch =
                    WorkbenchTestScratch.install(player.server.overworld(), ReviewShelf.idFor(id));
                ran = scratch.ok() && ScratchTests.run(quietly(player), scratch.installed()) != 0;
                prefabsMissing = scratch.ok() ? scratch.installed().prefabsMissing() : 0;
            }
        } catch (RuntimeException e) {
            // Somebody else's build, stamped as sent: whatever is wrong with it must cost only itself.
            LOGGER.error("[DungeonTrain] Review: relay build {} would not stand up", id, e);
        }
        if (!ran) {
            passOver(player, session, ReviewStatus.CANNOT_TEST, skip);
            return;
        }
        ReviewSession standing = prefabsMissing > 0 && session.statusKey().isEmpty()
            ? session.withStatus(ReviewStatus.CHESTS_EMPTY) : session;
        arriveOrWait(player, standing);
    }

    /** After a test was run: the player is in it, or its terrain is still coming and {@link #tick} finishes it. */
    static void arriveOrWait(ServerPlayer player, ReviewSession session) {
        if (ScratchTests.isPending(player.getUUID())) {
            ReviewSession waiting = session.withScene(session.scene().withAwaiting(true));
            ReviewLink.show(player, waiting.at(waiting.currentId(), ReviewPhase.LOADING, waiting.statusKey()));
        } else {
            arrived(player, session);
        }
    }

    private static void arrived(ServerPlayer player, ReviewSession session) {
        eraseSeePlot(player, session);
        ReviewSession.Scene scene = new ReviewSession.Scene(session.currentId(), false, null, anchorsOf(player, List.of()));
        ReviewLink.show(player, session.withScene(scene).withSkips(0)
            .at(session.currentId(), ReviewPhase.TESTING, session.statusKey()));
        unshelve(session.scene().standingId());
    }

    // ---- when it does not work ----

    /** The current build cannot be stood up: remember that, and try the next or say so. */
    private static void passOver(ServerPlayer player, ReviewSession session, String why, boolean skip) {
        int id = session.currentId();
        LOGGER.info("[DungeonTrain] Review: passing over relay build {} for {} ({})", id, player.getName().getString(), why);
        ReviewRow row = session.current();
        ReviewSession marked = row == null ? session : session.withQueue(session.queue().withRow(row.withTestable(false)));
        ReviewSession counted = withoutLostTest(player, marked).withSkips(session.skips() + 1);
        if (skip && counted.skips() < MAX_SKIPS) {
            advance(player, counted);
        } else {
            settle(player, counted, skip ? ReviewStatus.NONE_TESTABLE : why);
        }
        unshelve(id);
        unshelve(session.scene().standingId());
    }

    /**
     * A test refused late has already sent the player home from the last one. Nothing stands any more, and
     * the session has to say so, or {@link #tick} would take it for the player leaving.
     */
    private static ReviewSession withoutLostTest(ServerPlayer player, ReviewSession session) {
        if (session.scene().standingId() == 0 || stillStanding(session)) return session;
        eraseSeePlot(player, session);
        return session.withScene(ReviewSession.Scene.NONE);
    }

    /** Stop trying and stay with the build that is standing, or end the review when none is. */
    static void settle(ServerPlayer player, ReviewSession session, String key) {
        int standing = stillStanding(session) ? session.scene().standingId() : 0;
        if (standing == 0) {
            end(player, session, key.equals(ReviewStatus.EMPTY) ? ReviewPhase.EMPTY : ReviewPhase.UNAVAILABLE, key);
            return;
        }
        ReviewSession back = session.withScene(session.scene().withAwaiting(false)).withSkips(0);
        ReviewLink.show(player, back.at(standing,
            back.scene().see() != null ? ReviewPhase.SEEING_BUILD : ReviewPhase.TESTING, key));
    }

    /**
     * Close {@code session}: whatever it stood up comes down and the player goes back where they were.
     * Safe to call for a player on their way out of the server.
     */
    static void end(ServerPlayer player, ReviewSession session, ReviewPhase phase, String key) {
        ReviewSessions.take(player.getUUID());
        // The current build's too: a stamp that broke half way leaves its test running.
        boolean inTest = stillStanding(session) || inTestOf(session.player(), session.currentId());
        if (inTest || session.scene().awaiting()) {
            boolean returned = ScratchTests.back(quietly(player), player.getUUID()) != 0;
            // The test takes them home itself; this is only for one that lost its way.
            if (inTest && !returned) session.home().restore(player);
        }
        eraseSeePlot(player, session);
        unshelve(session.currentId());
        unshelve(session.scene().standingId());
        ReviewLink.showEnded(player, phase, key);
    }

    // ---- every tick ----

    /** Finish a test whose terrain has landed, notice one left by another door, and follow a moving exit. */
    static void tick(ServerPlayer player, ReviewSession session) {
        UUID id = player.getUUID();
        ReviewSession.Scene scene = session.scene();
        boolean leftTest = scene.standingId() != 0 && !stillStanding(session);
        if (scene.awaiting()) {
            if (ScratchTests.isPending(id)) return;
            if (inTestOf(id, session.currentId())) {
                arrived(player, session);
            } else if (leftTest) {
                end(player, session, ReviewPhase.NONE, ReviewStatus.NOTHING);
            } else {
                passOver(player, session, ReviewStatus.CANNOT_TEST, true);
            }
            return;
        }
        if (leftTest) {
            // The test toolbar's own Exit, or another test: they have left the review with it.
            end(player, session, ReviewPhase.NONE, ReviewStatus.NOTHING);
            return;
        }
        if (session.phase() != ReviewPhase.TESTING) return;
        List<ReviewAnchor> anchors = anchorsOf(player, scene.anchors());
        if (!anchors.equals(scene.anchors())) ReviewLink.show(player, session.withScene(scene.withAnchors(anchors)));
    }

    // ---- helpers ----

    static boolean stillStanding(ReviewSession session) {
        return session.scene().standingId() != 0 && inTestOf(session.player(), session.scene().standingId());
    }

    /** Contains rather than equals: a track test's id is its piece and then the template. */
    private static boolean inTestOf(UUID player, int relayId) {
        return ScratchTests.standing(player).contains(WorkbenchTestScratch.scratchIdFor(ReviewShelf.idFor(relayId)));
    }

    /** The player's own command source, saying nothing in chat: the panel speaks for the review. */
    static CommandSourceStack quietly(ServerPlayer player) {
        return player.createCommandSourceStack().withSuppressedOutput();
    }

    private static List<ReviewAnchor> anchorsOf(ServerPlayer player, List<ReviewAnchor> hanging) {
        return ReviewAnchors.forTest(player, DungeonTrainWorldData.get(player.server.overworld()).dims(), hanging);
    }

    static void eraseSeePlot(ServerPlayer player, ReviewSession session) {
        if (session.scene().see() != null) {
            ReviewBuildPlot.erase(player.server.overworld(), session.scene().see().box());
        }
    }

    /** Take a build off the shelf once no review needs it. Two players may be on the same one. */
    private static void unshelve(int relayId) {
        if (relayId == 0 || ReviewSessions.all().stream().anyMatch(s -> s.uses(relayId))) return;
        ReviewShelf.remove(relayId);
    }
}
