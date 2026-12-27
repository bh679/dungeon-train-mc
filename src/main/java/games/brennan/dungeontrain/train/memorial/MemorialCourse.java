package games.brennan.dungeontrain.train.memorial;

import java.util.UUID;

/**
 * Which way a rider is going, from the carriages they are seen in. Their run's signed carriage count will not do: it
 * keeps its sign for as long after they turn round as they had travelled before. Pure.
 *
 * @param train   the train they ride
 * @param carriage the carriage they were last seen in
 * @param extreme the furthest they have been the way they are going
 * @param dir     1 or -1; 0 until they have left the carriage they were first seen in
 */
record MemorialCourse(UUID train, int carriage, int extreme, int dir) {

    /** Carriages back from the furthest point before it counts as turning round, not as fetching something. */
    static final int TURN_CARRIAGES = 3;
    /** A step this long between two looks is a teleport or a respawn: it says nothing about direction. */
    static final int JUMP_CARRIAGES = 20;
    /** Carriages further off than the closest they came before a memorial counts as left behind. */
    static final int LEFT_BEHIND = 50;

    static MemorialCourse start(UUID train, int carriage) {
        return new MemorialCourse(train, carriage, carriage, 0);
    }

    MemorialCourse seen(UUID nowTrain, int now) {
        if (!train.equals(nowTrain) || Math.abs(now - carriage) >= JUMP_CARRIAGES) return start(nowTrain, now);
        if (dir == 0) return now == extreme ? this : new MemorialCourse(train, now, now, Integer.signum(now - extreme));
        int past = (now - extreme) * dir;
        if (past > 0) return new MemorialCourse(train, now, now, dir);
        if (-past >= TURN_CARRIAGES) return new MemorialCourse(train, now, now, -dir);
        return new MemorialCourse(train, now, extreme, dir);
    }

    /** Whether carriage {@code other} lies the way they are going. */
    boolean ahead(int other) {
        return (other - carriage) * dir > 0;
    }

    int distanceTo(int other) {
        return Math.abs(other - carriage);
    }

    static boolean leftBehind(int closest, int distance) {
        return distance - closest >= LEFT_BEHIND;
    }
}
