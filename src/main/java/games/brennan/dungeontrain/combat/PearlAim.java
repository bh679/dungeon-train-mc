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
    private static final double STEEPEST_LOB = Math.toRadians(85);
    private static final double PITCH_STEP = Math.toRadians(0.5);
    /** Rounds of working out how far the spot moves while the pearl is in the air. */
    private static final int LEAD_ROUNDS = 4;

    private PearlAim() {}

    /** The flattest throw at {@code to}, to stay under a carriage roof. {@code drift} is how far {@code to} moves each tick. */
    static Vec3 direct(Vec3 from, Vec3 to, Vec3 drift) {
        return aim(from, to, drift, false);
    }

    /** The steepest throw at {@code to}, to come down on top of a carriage; null when it is out of reach. */
    static Vec3 lob(Vec3 from, Vec3 to, Vec3 drift) {
        return aim(from, to, drift, true);
    }

    private static Vec3 aim(Vec3 from, Vec3 to, Vec3 drift, boolean lob) {
        Vec3 direction = null;
        Vec3 there = to;
        for (int round = 0; round < LEAD_ROUNDS; round++) {
            Vec3 toward = there.subtract(from);
            double flat = Math.max(toward.horizontalDistance(), 1.0e-3);
            double pitch = lob ? lobPitch(flat, toward.y) : directPitch(flat, toward.y);
            if (Double.isNaN(pitch)) return null;
            direction = new Vec3(toward.x / flat * Math.cos(pitch), Math.sin(pitch), toward.z / flat * Math.cos(pitch));
            there = to.add(drift.scale(flight(flat, pitch).ticks()));
        }
        return direction;
    }

    /** The angle (radians, up is positive) of the flattest throw nearest to {@code rise} above its start after {@code flat} blocks. */
    static double directPitch(double flat, double rise) {
        double best = 0.0;
        double bestMiss = Double.MAX_VALUE;
        for (double pitch = -STEEPEST_DIRECT; pitch <= STEEPEST_DIRECT; pitch += PITCH_STEP) {
            double miss = Math.abs(flight(flat, pitch).rise() - rise);
            if (miss < bestMiss - 1.0e-9) {
                best = pitch;
                bestMiss = miss;
            }
        }
        return best;
    }

    /** The steepest angle that still gets {@code rise} above its start after {@code flat} blocks; NaN when none does. */
    static double lobPitch(double flat, double rise) {
        for (double pitch = STEEPEST_LOB; pitch > 0; pitch -= PITCH_STEP) {
            if (flight(flat, pitch).rise() >= rise) return pitch;
        }
        return Double.NaN;
    }

    /** Where a pearl is after covering some distance: how far above its start, and after how many ticks. */
    record Flight(double rise, double ticks) {}

    static Flight flight(double flat, double pitch) {
        double along = Math.cos(pitch) * THROW_SPEED, up = Math.sin(pitch) * THROW_SPEED;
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
