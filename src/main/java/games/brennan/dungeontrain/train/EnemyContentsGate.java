package games.brennan.dungeontrain.train;

import games.brennan.dungeontrain.difficulty.DifficultyProgression;
import games.brennan.dungeontrain.train.id.RebuildScope;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

import java.util.Locale;
import java.util.UUID;
import java.util.function.Predicate;

/**
 * Keeps the Enemies contents out of the carriages a run passes before slimes can spawn.
 *
 * <p>The opening {@link DifficultyProgression.OnboardingStage#NO_HOSTILES} stage drops every hostile a room
 * holds, so an Enemies room there stands empty. While a group's mobs would still land in that stage, its
 * carriages draw from the other contents instead.</p>
 *
 * <p>A group is built far ahead of the player and its mobs go in when somebody comes within
 * {@link TrainCarriageAppender#SPAWN_RADIUS_BLOCKS}, so the question is what the run's progress will be
 * <em>then</em> ({@link #progressAtMobSpawn}), not what it is now. Progress is used rather than the carriage
 * number because it starts again from 0 on a death, wherever on the train the next run starts.</p>
 */
public final class EnemyContentsGate {

    /** The {@link CarriageContentsPools pool} of Enemies groups, and what the ones outside it are named after. */
    private static final String ENEMIES = "enemies";

    /**
     * A player farther than this from a new group is not who it is being built for (nobody has arrived yet,
     * or they are about to be moved): the group's own carriage number then says how far along it is.
     */
    static final double MAX_APPROACH_BLOCKS = 1024.0;

    private EnemyContentsGate() {}

    /** Whether {@code contentsId} is a top-level Enemies contents. Its rooms are only reached through it. */
    public static boolean isEnemyContents(String contentsId) {
        if (contentsId == null) return false;
        if (contentsId.toLowerCase(Locale.ROOT).startsWith(ENEMIES)) return true;
        CarriageContentsPools.Pool pool = CarriageContentsPools.poolOf(contentsId);
        return pool != null && ENEMIES.equals(pool.id());
    }

    /** The contents a carriage may draw: all of them, or all but the Enemies ones. */
    static Predicate<String> filter(boolean withoutEnemies) {
        return withoutEnemies ? id -> !isEnemyContents(id) : id -> true;
    }

    /**
     * Whether the group being built at {@code originX} goes without Enemies contents. Answered once per
     * group and remembered, so the block pass, the later mob pass and a respawn of the same group agree.
     */
    static boolean withoutEnemies(ServerLevel level, UUID trainId, int anchorPIdx, int groupSize,
                                  int originX, int groupStride) {
        // A rebuild from an id stands at no place in a run.
        if (RebuildScope.active()) return false;
        boolean now = DifficultyProgression.onboardingStageAt(progressAtMobSpawn(
                DifficultyProgression.maxTravelledCarriageIndex(level),
                nearestPlayerBlocks(level, originX + groupStride / 2.0), anchorPIdx, groupSize, groupStride))
            == DifficultyProgression.OnboardingStage.NO_HOSTILES;
        return Trains.withoutEnemiesOrRecord(trainId, anchorPIdx, now);
    }

    /**
     * The travelled count a run at {@code travelled} will have reached when a group whose middle is
     * {@code blocksAway} from its nearest player gets its mobs: the spawn radius is measured to a group's
     * middle, where its sub-level's position sits. Progress moves a whole group at a time (BoardingProgressEvents), so
     * only full groups still to ride count: a group is never judged further along than it will be.
     */
    static int progressAtMobSpawn(int travelled, double blocksAway, int anchorPIdx, int groupSize, int groupStride) {
        double blocks = blocksAway <= MAX_APPROACH_BLOCKS
            ? blocksAway
            : Math.abs((double) anchorPIdx / groupSize * groupStride + groupStride / 2.0);
        double toRide = Math.max(0.0, blocks - TrainCarriageAppender.SPAWN_RADIUS_BLOCKS);
        return Math.abs(travelled) + (int) Math.floor(toRide / groupStride) * groupSize;
    }

    /** Blocks along the track from {@code x} to the nearest player, or infinity with nobody here. */
    private static double nearestPlayerBlocks(ServerLevel level, double x) {
        double nearest = Double.POSITIVE_INFINITY;
        for (ServerPlayer player : level.players()) {
            nearest = Math.min(nearest, Math.abs(player.getX() - x));
        }
        return nearest;
    }
}
