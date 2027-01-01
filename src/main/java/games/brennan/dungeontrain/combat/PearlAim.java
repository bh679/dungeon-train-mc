package games.brennan.dungeontrain.combat;

import net.minecraft.world.phys.Vec3;

/** Which way to throw an ender pearl so it comes down on a spot, which may be on a moving train. Pure arithmetic. */
final class PearlAim {

    /** A player's own throwing strength. */
    static final float THROW_SPEED = 1.5F;
    /** Vanilla's pull and drag on a thrown pearl, each tick. */
    private static final double GRAVITY = 0.03;
    private static final double DRAG = 0.99;
    /** Longest flight reckoned with. */
    private static final int MAX_FLIGHT_TICKS = 120;
    private static final double STEEPEST_DIRECT = Math.toRadians(45);
    /** A lob starts at the shallow end, so a pearl is not in the air for longer than it needs. */
    private static final int SHALLOWEST_LOB_DEGREES = 70;
    private static final int STEEPEST_LOB_DEGREES = 89;
    private static final double SOFTEST_LOB = 0.4;
    private static final double LOB_SPEED_STEP = 0.01;
    /** A roof's middle is this far from its edge, which a lob has to clear on the way. */
    private static final double ROOF_EDGE = 3.5;
    private static final double PITCH_STEP = Math.toRadians(0.5);
    /** Rounds of working out how far the spot moves while the pearl is in the air. */
    private static final int LEAD_ROUNDS = 4;

    private PearlAim() {}

    /** A throw: which way, and how hard. */
    record Throw(Vec3 direction, double speed) {}

    /** The angle (radians, up is positive) and strength of a throw. */
    record Arc(double pitch, double speed) {}

    /** The flattest throw at {@code to}, to stay under a carriage roof. {@code drift} is how far {@code to} moves each tick. */
    static Throw direct(Vec3 from, Vec3 to, Vec3 drift) {
        return aim(from, to, drift, false);
    }

    /** A high throw at {@code to}, no harder than needed, to come down on top of a carriage; null when it is out of reach. */
    static Throw lob(Vec3 from, Vec3 to, Vec3 drift) {
        return aim(from, to, drift, true);
    }

    private static Throw aim(Vec3 from, Vec3 to, Vec3 drift, boolean lob) {
        Throw found = null;
        Vec3 there = to;
        for (int round = 0; round < LEAD_ROUNDS; round++) {
            Vec3 toward = there.subtract(from);
            double flat = Math.max(toward.horizontalDistance(), 1.0e-3);
            Arc arc = lob ? lobArc(flat, toward.y) : new Arc(directPitch(flat, toward.y), THROW_SPEED);
            if (arc == null) return null;
            double level = Math.cos(arc.pitch());
            found = new Throw(new Vec3(toward.x / flat * level, Math.sin(arc.pitch()), toward.z / flat * level), arc.speed());
            there = to.add(drift.scale(flight(flat, arc).ticks()));
        }
        return found;
    }

    /** The angle (radians, up is positive) of the flattest throw nearest to {@code rise} above its start after {@code flat} blocks. */
    static double directPitch(double flat, double rise) {
        double best = 0.0;
        double bestMiss = Double.MAX_VALUE;
        for (double pitch = -STEEPEST_DIRECT; pitch <= STEEPEST_DIRECT; pitch += PITCH_STEP) {
            double miss = Math.abs(flight(flat, new Arc(pitch, THROW_SPEED)).rise() - rise);
            if (miss < bestMiss - 1.0e-9) {
                best = pitch;
                bestMiss = miss;
            }
        }
        return best;
    }

    /**
     * The softest throw that comes down {@code rise} above its start after {@code flat} blocks, over the edge of the
     * roof on the way; null when there is none.
     */
    static Arc lobArc(double flat, double rise) {
        for (int degrees = SHALLOWEST_LOB_DEGREES; degrees <= STEEPEST_LOB_DEGREES; degrees++) {
            Arc arc = softestReaching(flat, rise, Math.toRadians(degrees));
            if (arc != null && flight(Math.max(0.0, flat - ROOF_EDGE), arc).rise() > rise
                    && flight(flat + 1.0, arc).rise() < flight(flat, arc).rise()) return arc;
        }
        return null;
    }

    private static Arc softestReaching(double flat, double rise, double pitch) {
        for (double speed = SOFTEST_LOB; speed <= THROW_SPEED; speed += LOB_SPEED_STEP) {
            Arc arc = new Arc(pitch, speed);
            if (flight(flat, arc).rise() >= rise) return arc;
        }
        return null;
    }

    /** Where a pearl is after covering some distance: how far above its start, and after how many ticks. */
    record Flight(double rise, double ticks) {}

    static Flight flight(double flat, Arc arc) {
        double along = Math.cos(arc.pitch()) * arc.speed(), up = Math.sin(arc.pitch()) * arc.speed();
        double x = 0.0, y = 0.0;
        for (int tick = 0; tick < MAX_FLIGHT_TICKS; tick++) {
            if (x + along >= flat) {
                double part = Math.max(0.0, flat - x) / along;
                return new Flight(y + up * part, tick + part);
            }
            x += along;
            y += up;
            along *= DRAG;
            up = up * DRAG - GRAVITY;
        }
        return new Flight(Double.NEGATIVE_INFINITY, MAX_FLIGHT_TICKS);
    }
}
