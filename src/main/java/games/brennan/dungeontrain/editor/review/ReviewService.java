package games.brennan.dungeontrain.editor.review;

import games.brennan.dungeontrain.builder.BuilderSpawn;
import games.brennan.dungeontrain.command.ScratchTests;
import games.brennan.dungeontrain.editor.ReviewBuildPlot;
import games.brennan.dungeontrain.editor.workbench.WorkbenchStagedBuild;
import games.brennan.dungeontrain.editor.workbench.WorkbenchStagingStore;
import games.brennan.dungeontrain.event.ContentModeMirror;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

import java.util.Optional;

/**
 * Review Builds, one method per button: a player is put in a test copy of somebody else's build that awaits
 * approval, and may vote on it, comment, look at the saved template, and move on.
 *
 * <p>The editor category that is standing is never switched, erased or stamped into, so the plots the player
 * left, unsaved edits included, are there when they come back.</p>
 *
 * <p>Server thread only. Each method returns whether it did anything; when it did not, the player has been
 * told why. Votes and comments are {@link ReviewAnswers}.</p>
 */
public final class ReviewService {

    /** How far back from the See Build plot the player is put, to take the whole frame in. */
    private static final int STANDOFF = 7;
    /** Where the See Build panel hangs from the player: ahead, and to the left. */
    private static final int PANEL_AHEAD = 3;
    private static final int PANEL_SIDE = 2;
    /** Minecraft yaw that looks along +X, at the plot. */
    private static final float FACE_EAST = -90.0f;

    private ReviewService() {}

    /** Start reviewing, from wherever the player is. Already reviewing, it only shows them where they are. */
    public static boolean enter(ServerPlayer player) {
        ReviewSession running = ReviewSessions.get(player.getUUID());
        if (running != null) {
            ReviewLink.show(player, running);
            return true;
        }
        String refusal = ReviewLink.refusal(player);
        if (refusal != null) {
            ReviewLink.showEnded(player, ReviewPhase.UNAVAILABLE, refusal);
            return false;
        }
        // From inside an ordinary test, "where they were" is where that test would have returned them.
        if (!ScratchTests.standing(player.getUUID()).isEmpty()) {
            ScratchTests.back(ReviewFlow.quietly(player), player.getUUID());
        }
        ScratchTests.withdrawPending(player.getUUID());
        ReviewFlow.withFreshQueue(player, ReviewSession.start(player, ContentModeMirror.isKid(player)), ReviewFlow::advance);
        return true;
    }

    /** Put the current build at the back of the player's queue and go to the next. Also gives up on one still loading. */
    public static boolean next(ServerPlayer player) {
        ReviewSession session = require(player);
        if (session == null || refused(player, session)) return false;
        ReviewSession moved = session.currentId() == 0 ? session : session.withQueue(session.queue().withBack(
            ReviewQueueOrder.sendToBack(session.queue().back(), session.currentId())));
        ReviewFlow.withFreshQueue(player, moved.withSkips(0), ReviewFlow::advance);
        return true;
    }

    /** Go to one build by its relay id, voted on or not. */
    public static boolean jump(ServerPlayer player, int relayId) {
        ReviewSession session = require(player);
        if (session == null || refused(player, session)) return false;
        if (relayId == session.scene().standingId() && session.phase() != ReviewPhase.LOADING) {
            return session.phase() != ReviewPhase.SEEING_BUILD || backToTest(player);
        }
        ReviewFlow.withFreshQueue(player, session.withSkips(0), (now, fresh) -> {
            if (ReviewQueueOrder.find(fresh.queue().rows(), relayId).isEmpty()) {
                ReviewFlow.settle(now, fresh, ReviewStatus.GONE);
            } else {
                ReviewFlow.load(now, fresh, relayId, ReviewStatus.NOTHING, false);
            }
        });
        return true;
    }

    /** Roll the current build again: its block variants, loot and mobs, and a room's terrain. */
    public static boolean reroll(ServerPlayer player) {
        ReviewSession session = requireSettled(player);
        if (session == null) return false;
        if (ScratchTests.reroll(ReviewFlow.quietly(player)) == 0) {
            ReviewFlow.settle(player, session, ReviewStatus.REROLL_FAILED);
            return false;
        }
        ReviewFlow.arriveOrWait(player, session.withStatus(ReviewStatus.NOTHING));
        return true;
    }

    /** Show the build as it was saved, in a bedrock frame, leaving the test copy standing to go back to. */
    public static boolean seeBuild(ServerPlayer player) {
        ReviewSession session = requireSettled(player);
        if (session == null) return false;
        if (session.scene().see() != null) return true;
        ServerLevel overworld = player.server.overworld();
        Optional<WorkbenchStagedBuild> build = WorkbenchStagingStore.find(ReviewShelf.idFor(session.currentId()));
        Optional<BoundingBox> box = build.flatMap(b -> ReviewBuildPlot.stamp(overworld, b, player.getBlockX()));
        if (box.isEmpty()) {
            ReviewLink.show(player, session.withStatus(ReviewStatus.NO_ROOM));
            return false;
        }
        BlockPos stand = new BlockPos(box.get().minX() - STANDOFF, box.get().minY() + 1, box.get().getCenter().getZ());
        ReviewAnchor panel = new ReviewAnchor(ReviewAnchor.Spot.SEE_BUILD,
            stand.offset(PANEL_AHEAD, 1, -PANEL_SIDE), Direction.WEST);
        ReviewSession.See see = new ReviewSession.See(box.get(), panel, ReviewSession.ReturnPoint.of(player));
        player.teleportTo(overworld, stand.getX() + 0.5, stand.getY(), stand.getZ() + 0.5, FACE_EAST, 0.0f);
        BuilderSpawn.fly(player);
        ReviewLink.show(player, session.withScene(session.scene().withSee(see))
            .at(session.currentId(), ReviewPhase.SEEING_BUILD, ReviewStatus.NOTHING));
        return true;
    }

    /** From See Build back into the test copy, at the spot they left it from. */
    public static boolean backToTest(ServerPlayer player) {
        ReviewSession session = requireSettled(player);
        if (session == null) return false;
        ReviewSession.See see = session.scene().see();
        if (see == null) return true;
        see.testSpot().restore(player);
        ReviewFlow.eraseSeePlot(player, session);
        ReviewLink.show(player, session.withScene(session.scene().withSee(null))
            .at(session.currentId(), ReviewPhase.TESTING, ReviewStatus.NOTHING));
        return true;
    }

    /** Stop reviewing and go back to where they came in from. */
    public static boolean exit(ServerPlayer player) {
        ReviewSession session = require(player);
        if (session == null) return false;
        ReviewFlow.end(player, session, ReviewPhase.NONE, ReviewStatus.NOTHING);
        return true;
    }

    // ---- lifecycle, called by ReviewEvents ----

    /** Step every running review once. */
    public static void tick(MinecraftServer server) {
        for (ReviewSession session : ReviewSessions.all()) {
            ServerPlayer player = server.getPlayerList().getPlayer(session.player());
            if (player != null) ReviewFlow.tick(player, session);
        }
    }

    /** The player is leaving: put them back, so they are not saved in the basement, and clear up. */
    public static void leave(ServerPlayer player) {
        ReviewSession session = ReviewSessions.get(player.getUUID());
        if (session != null) ReviewFlow.end(player, session, ReviewPhase.NONE, ReviewStatus.NOTHING);
    }

    public static void leaveAll(MinecraftServer server) {
        for (ReviewSession session : ReviewSessions.all()) {
            ServerPlayer player = server.getPlayerList().getPlayer(session.player());
            if (player != null) leave(player);
        }
    }

    /** Forget everything and sweep the shelf: at server start for a crash mid-review, and once stopped. */
    public static void reset() {
        ReviewSessions.all().forEach(session -> ReviewSessions.take(session.player()));
        ReviewShelf.wipe();
    }

    // ---- checks ----

    /** The player's session, or null having told them they are not in one. */
    static ReviewSession require(ServerPlayer player) {
        ReviewSession session = ReviewSessions.get(player.getUUID());
        if (session == null) ReviewLink.say(player, ReviewStatus.NOT_REVIEWING);
        return session;
    }

    /** The player's session while a build stands and nothing is on its way, or null having told them why not. */
    static ReviewSession requireSettled(ServerPlayer player) {
        ReviewSession session = require(player);
        if (session == null || session.phase() != ReviewPhase.LOADING) return session;
        ReviewLink.show(player, session.withStatus(ReviewStatus.BUSY));
        return null;
    }

    /** Whether consent was withdrawn since they came in, having told them so. */
    static boolean refused(ServerPlayer player, ReviewSession session) {
        String refusal = ReviewLink.refusal(player);
        if (refusal != null) ReviewLink.show(player, session.withStatus(refusal));
        return refusal != null;
    }
}
