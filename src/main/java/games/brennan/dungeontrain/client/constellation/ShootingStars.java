package games.brennan.dungeontrain.client.constellation;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import org.joml.Vector3f;

/**
 * Shooting stars that point the way back to the sky a cosmic apple opened. While the sky is open and
 * the player is not looking into it ({@link #wanted}), a streak starts somewhere across their view every
 * {@link #MIN_GAP}..{@link #MAX_GAP} seconds and falls along the great circle toward the tear's centre,
 * fading in at birth and out as it nears the tear's edge, where it vanishes. Starting in view and heading
 * for the tear, they point the way even when the tear is behind the player.
 *
 * <p>Directions are unit vectors from the camera (camera-relative, like the disc). Pure state and maths,
 * unit-tested; stepped once a frame by {@link ConstellationClient}, drawn by {@link ShootingStarsDraw}.</p>
 */
final class ShootingStars {

    /** Shortest and longest wait between new streaks, seconds: one or two a second. */
    static final float MIN_GAP = 0.35f, MAX_GAP = 0.85f;
    /** At most this many streaks at once. */
    static final int MAX_ALIVE = 4;
    /** Slowest and fastest streak, radians a second (about 420..580 px/s at 640x360, FOV 70). */
    static final float MIN_SPEED = (float) Math.toRadians(85), MAX_SPEED = (float) Math.toRadians(115);
    /** How long the tail trails behind the head, radians (about 60 px at 640x360, FOV 70). */
    static final float TAIL = (float) Math.toRadians(10);
    /** Tail segments drawn behind the head. */
    static final int TAIL_SEGMENTS = 6;
    /** Fade in over this long after birth, seconds. */
    static final float FADE_IN = 0.15f;
    /** Fade out over this last stretch before the tear's edge, radians. */
    static final float FADE_END = (float) Math.toRadians(6);
    /** Once no longer wanted, streaks already flying fade out over this long, seconds. */
    static final float LEAVE = 0.2f;
    /** A streak never starts this close (radians) past the tear's edge. */
    static final float SPAWN_MARGIN = (float) Math.toRadians(8);
    /** A streak never starts this close (radians) to straight away from the tear: no way to point there. */
    static final float OPPOSITE_MARGIN = (float) Math.toRadians(3);
    /** How much of the screen (each way from its centre) a streak may start in. */
    static final float SPAWN_SPREAD = 0.9f;
    /** How many tries to find a start outside the tear before waiting for the next gap. */
    static final int SPAWN_TRIES = 6;

    /** The camera this frame: unit look, left and up vectors, tan of half the vertical FOV, width / height. */
    record View(Vector3f look, Vector3f left, Vector3f up, float tanHalfV, float aspect) {}

    /**
     * One streak: it started at {@code start} (unit), has flown {@code travelled} radians toward the
     * tear at {@code speed} radians a second, is {@code age} seconds old, and shows at {@code leave}
     * (1, falling to 0 once no longer wanted).
     */
    record Streak(Vector3f start, float speed, float travelled, float age, float leave) {}

    private static final Vector3f HEAD = new Vector3f();

    private final Random random;
    private List<Streak> streaks = List.of();
    private float untilNext;

    ShootingStars(Random random) {
        this.random = random;
        this.untilNext = gap();
    }

    /**
     * Are shooting stars wanted: the gaze session is open, and either the player has looked away so the
     * sky shrinks ({@code looking} false once {@code armed}), or its centre is off-screen. Fresh from an
     * apple, before the gaze is armed, the sky waits full size: then only an off-screen centre wants them.
     */
    static boolean wanted(boolean open, boolean looking, boolean armed, boolean centreOnScreen) {
        return open && ((armed && !looking) || !centreOnScreen);
    }

    /** Is the direction {@code target} (unit) on screen for {@code view}? */
    static boolean onScreen(Vector3f target, View view) {
        float z = target.dot(view.look());
        if (z <= 1.0e-4f) return false;
        float x = -target.dot(view.left()) / z, y = target.dot(view.up()) / z;
        float tanH = view.tanHalfV() * view.aspect();
        return Math.abs(x) <= tanH && Math.abs(y) <= view.tanHalfV();
    }

    /** The direction through the screen point {@code (sx, sy)} ({@code -1..1}, right and up), unit. */
    static Vector3f through(View view, float sx, float sy) {
        float tanV = view.tanHalfV(), tanH = tanV * view.aspect();
        return new Vector3f(view.look())
            .add(new Vector3f(view.left()).mul(-sx * tanH))
            .add(new Vector3f(view.up()).mul(sy * tanV))
            .normalize();
    }

    /** The angle between two unit vectors, radians. */
    static float angle(Vector3f a, Vector3f b) {
        return (float) Math.acos(Math.max(-1f, Math.min(1f, a.dot(b))));
    }

    /**
     * The direction {@code a} radians from {@code start} toward {@code target} along their great circle,
     * into {@code dest}. Both unit; {@code start} not straight away from {@code target}.
     */
    static Vector3f along(Vector3f start, Vector3f target, float a, Vector3f dest) {
        float total = angle(start, target);
        if (total < 1.0e-5f) return dest.set(target);
        double s = Math.sin(total);
        float t = Math.max(0f, Math.min(a, total));
        float ka = (float) (Math.sin(total - t) / s), kb = (float) (Math.sin(t) / s);
        return dest.set(start.x * ka + target.x * kb, start.y * ka + target.y * kb, start.z * ka + target.z * kb)
            .normalize();
    }

    /**
     * How strongly a streak shows now (0..1): faded in by age, out over {@link #FADE_END} before the
     * tear's edge ({@code edge} radians from the centre {@code target}), and by its {@code leave}.
     */
    static float alpha(Streak s, Vector3f target, float edge) {
        float in = Math.min(1f, s.age() / FADE_IN);
        float left = angle(s.start(), target) - s.travelled() - edge;
        float out = Math.max(0f, Math.min(1f, left / FADE_END));
        return in * out * s.leave();
    }

    /** Has the streak reached the tear's edge ({@code edge} radians from {@code target}), or left? */
    static boolean done(Streak s, Vector3f target, float edge) {
        return s.leave() <= 0f || angle(s.start(), target) - s.travelled() <= edge;
    }

    /**
     * Point {@code k} of a streak's tail ({@code 0} the head, {@link #TAIL_SEGMENTS} the tail's end) into
     * {@code dest}: the tail grows from the start, so a new streak's is short.
     */
    static Vector3f tailPoint(Streak s, Vector3f target, int k, Vector3f dest) {
        float back = TAIL * k / TAIL_SEGMENTS;
        return along(s.start(), target, Math.max(0f, s.travelled() - back), dest);
    }

    /** The streaks alive now. */
    List<Streak> streaks() {
        return streaks;
    }

    /** The sky closed for good, or the world left: none at all, at once. */
    void clear() {
        streaks = List.of();
        untilNext = gap();
    }

    /**
     * One frame of {@code dt} seconds: streaks fly toward {@code target} (the tear's centre, unit) and
     * vanish at its edge ({@code edge} radians) or once they leave {@code view}; while {@code wanted}, new ones start across {@code view};
     * once not, those flying fade out over {@link #LEAVE}.
     */
    void step(float dt, boolean wanted, Vector3f target, float edge, View view) {
        float d = Math.max(0f, dt);
        List<Streak> next = new ArrayList<>(streaks.size() + 1);
        for (Streak s : streaks) {
            float leave = wanted ? s.leave() : s.leave() - d / LEAVE;
            Streak moved = new Streak(s.start(), s.speed(), s.travelled() + s.speed() * d, s.age() + d, leave);
            // past the view's edge it has pointed the way: gone, so it never holds a place unseen
            if (!done(moved, target, edge) && onScreen(along(moved.start(), target, moved.travelled(), HEAD), view)) {
                next.add(moved);
            }
        }
        if (wanted) {
            untilNext -= d;
            if (untilNext <= 0f) {
                untilNext = gap();
                if (next.size() < MAX_ALIVE) {
                    Streak born = spawn(target, edge, view);
                    if (born != null) next.add(born);
                }
            }
        }
        streaks = List.copyOf(next);
    }

    /** A new streak somewhere across the view, outside the tear, or null when none could be placed. */
    private Streak spawn(Vector3f target, float edge, View view) {
        for (int i = 0; i < SPAWN_TRIES; i++) {
            float sx = (random.nextFloat() * 2f - 1f) * SPAWN_SPREAD;
            float sy = (random.nextFloat() * 2f - 1f) * SPAWN_SPREAD;
            Vector3f start = through(view, sx, sy);
            float a = angle(start, target);
            if (a < edge + SPAWN_MARGIN || a > (float) Math.PI - OPPOSITE_MARGIN) continue;
            float speed = MIN_SPEED + random.nextFloat() * (MAX_SPEED - MIN_SPEED);
            return new Streak(start, speed, 0f, 0f, 1f);
        }
        return null;
    }

    private float gap() {
        return MIN_GAP + random.nextFloat() * (MAX_GAP - MIN_GAP);
    }
}
