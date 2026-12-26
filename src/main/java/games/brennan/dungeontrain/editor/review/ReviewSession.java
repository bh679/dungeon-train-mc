package games.brennan.dungeontrain.editor.review;

import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.UUID;

/**
 * One player's trip through Review Builds. Immutable: every step makes a new one and puts it in
 * {@link ReviewSessions} in place of the old.
 *
 * @param home      where the player was when they came in
 * @param currentId the build being reviewed or loaded, 0 before the first
 * @param request   counts the relay answers waited for. An answer that comes back to a session with another
 *                  number belongs to something the player has since moved on from, and is dropped
 * @param skips     builds passed over in a row because this world could not stand them up
 * @param statusKey the latest thing to tell the player ({@link ReviewStatus})
 */
public record ReviewSession(UUID player, ReturnPoint home, Queue queue, Scene scene, int currentId,
                            ReviewPhase phase, int request, int skips, String statusKey) {

    /** Somewhere to put a player back. */
    public record ReturnPoint(ResourceKey<Level> dimension, Vec3 pos, float yaw, float pitch, GameType gameType) {

        static ReturnPoint of(ServerPlayer player) {
            return new ReturnPoint(player.level().dimension(), player.position(), player.getYRot(),
                player.getXRot(), player.gameMode.getGameModeForPlayer());
        }

        void restore(ServerPlayer player) {
            ServerLevel level = player.server.getLevel(dimension);
            if (level != null) player.teleportTo(level, pos.x, pos.y, pos.z, yaw, pitch);
            if (player.gameMode.getGameModeForPlayer() != gameType) player.setGameMode(gameType);
        }
    }

    /**
     * The builds on offer.
     *
     * @param back      ids the player pressed Next on, the most recent last
     * @param kid       whether the list was asked for with Kid mode on
     * @param fetchedAt when the relay last answered, epoch millis
     */
    public record Queue(List<ReviewRow> rows, List<Integer> back, int superLeft, boolean kid, long fetchedAt) {
        public Queue {
            rows = List.copyOf(rows);
            back = List.copyOf(back);
            superLeft = Math.max(0, superLeft);
        }

        Queue withRow(ReviewRow row) {
            return new Queue(rows.stream().map(r -> r.id() == row.id() ? row : r).toList(), back, superLeft, kid, fetchedAt);
        }

        Queue withBack(List<Integer> next) {
            return new Queue(rows, next, superLeft, kid, fetchedAt);
        }

        Queue withSuperLeft(int left) {
            return new Queue(rows, back, left, kid, fetchedAt);
        }
    }

    /**
     * What stands in the world for this session.
     *
     * @param standingId the build whose test copy the player is in, 0 for none. Differs from
     *                   {@code currentId} only while the next build is on its way
     * @param awaiting   the test has been asked for and is waiting on its terrain
     * @param see        the See Build plot, while it is up
     * @param anchors    the panels in the test copy
     */
    public record Scene(int standingId, boolean awaiting, @Nullable See see, List<ReviewAnchor> anchors) {
        static final Scene NONE = new Scene(0, false, null, List.of());

        Scene withAwaiting(boolean waiting) {
            return new Scene(standingId, waiting, see, anchors);
        }

        Scene withSee(@Nullable See plot) {
            return new Scene(standingId, awaiting, plot, anchors);
        }

        Scene withAnchors(List<ReviewAnchor> next) {
            return new Scene(standingId, awaiting, see, next);
        }

        /** Every panel up right now. */
        List<ReviewAnchor> allAnchors() {
            if (see == null) return anchors;
            return java.util.stream.Stream.concat(anchors.stream(), java.util.stream.Stream.of(see.anchor())).toList();
        }
    }

    /** The See Build plot: its box, cage included, its panel, and where in the test copy to go back to. */
    public record See(BoundingBox box, ReviewAnchor anchor, ReturnPoint testSpot) {}

    static ReviewSession start(ServerPlayer player, boolean kid) {
        return new ReviewSession(player.getUUID(), ReturnPoint.of(player),
            new Queue(List.of(), List.of(), 0, kid, 0L), Scene.NONE, 0, ReviewPhase.LOADING, 0, 0, ReviewStatus.NOTHING);
    }

    ReviewSession withQueue(Queue next) {
        return new ReviewSession(player, home, next, scene, currentId, phase, request, skips, statusKey);
    }

    ReviewSession withScene(Scene next) {
        return new ReviewSession(player, home, queue, next, currentId, phase, request, skips, statusKey);
    }

    ReviewSession withStatus(String key) {
        return new ReviewSession(player, home, queue, scene, currentId, phase, request, skips, key);
    }

    ReviewSession withSkips(int count) {
        return new ReviewSession(player, home, queue, scene, currentId, phase, request, count, statusKey);
    }

    /** At {@code id} in {@code next}, letting go of any relay answer still on its way. */
    ReviewSession at(int id, ReviewPhase next, String key) {
        return new ReviewSession(player, home, queue, scene, id, next, request + 1, skips, key);
    }

    /** The current build's row, or null when it is not in the list. */
    @Nullable
    ReviewRow current() {
        return ReviewQueueOrder.find(queue.rows(), currentId).orElse(null);
    }

    /** Whether this session needs {@code relayId} kept on the shelf. */
    boolean uses(int relayId) {
        return relayId != 0 && (relayId == currentId || relayId == scene.standingId());
    }
}
