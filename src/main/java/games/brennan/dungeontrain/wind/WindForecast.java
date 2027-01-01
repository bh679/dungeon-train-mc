package games.brennan.dungeontrain.wind;

/**
 * Where the wind will take a mob: plays the next moments of wind forward, over the train it stands on. Pure
 * arithmetic on a list of wind samples, so {@link MobWindSense} can ask "would a gust take me off?" before it does.
 *
 * <p>Offsets are blocks from the mob's feet, in world axes. Each tick goes as in the game: the last push is in the
 * velocity, the mob moves by it, drag takes its share, and the wind pushes again at the end of the tick.</p>
 */
final class WindForecast {

    /** Share of its speed a walking mob keeps each tick, on ordinary blocks. */
    static final double GROUND_DRAG = 0.546;
    /** The same in the air. */
    static final double AIR_DRAG = 0.91;
    private static final double VERTICAL_DRAG = 0.98;
    /** What a mob walks up without a jump: lower things don't stop its drift. */
    private static final double STEP_UP = 0.6;
    /** Height checked for a block in the way while in the air. */
    private static final double AIR_FOOT = 0.1;
    /** Ticks a mob still slides after landing that count towards the jump. */
    static final int SLIDE_TICKS = 6;
    /** How far below its start a jumper is still falling onto the train, rather than past it. */
    private static final double FALLEN = -1.0;
    /** A mob pushed less than this hasn't moved. */
    private static final double MOVED = 0.05;

    /** Steps the lean into the wind grows by, and the most a mob can lean (blocks/tick). */
    static final double LEAN_STEP = 0.05;
    static final double MAX_LEAN = 0.35;
    /** {@link #lean}: no lean within {@link #MAX_LEAN} lands it. */
    static final double NO_LEAN = -1.0;

    private WindForecast() {}

    /** The train around the mob. */
    interface Deck {
        /** Something of the train to stand on under the mob's middle, at or a little below the feet's height. */
        boolean under(double dx, double dz);

        /** The same under any part of the mob: it can stand with its middle past the edge. */
        boolean holds(double dx, double dz);

        /** A solid block at this spot. */
        boolean solid(double dx, double dy, double dz);
    }

    /** How strongly a given wind pushes the mob: blocks/tick² from a wind strength. */
    interface Push {
        double accel(double strength);
    }

    /** A jump's start: velocity (blocks/tick) and gravity. */
    record Leap(double vx, double vy, double vz, double gravity) {
        Leap leaning(double towardX, double towardZ, double by) {
            return new Leap(vx + towardX * by, vy, vz + towardZ * by, gravity);
        }
    }

    /** Whether standing still through {@code winds} (one per tick) ends with the mob's middle past the edge. */
    static boolean blownOff(WindSample[] winds, Push push, Deck deck) {
        double x = 0;
        double z = 0;
        double vx = 0;
        double vz = 0;
        for (WindSample w : winds) {
            double a = push.accel(w.strength()) * taper(vx, vz, w);
            vx += w.dirX() * a;
            vz += w.dirZ() * a;
            if (deck.solid(x + vx, STEP_UP, z + vz)) {
                vx = 0;
                vz = 0;
            }
            x += vx;
            z += vz;
            if (x * x + z * z > MOVED * MOVED && !deck.under(x, z)) return true;
            vx *= GROUND_DRAG;
            vz *= GROUND_DRAG;
        }
        return false;
    }

    /** Whether {@code leap} through {@code winds} comes down on the train and stays on it. */
    static boolean lands(Leap leap, WindSample[] winds, Push air, Push ground, Deck deck) {
        double x = 0;
        double y = 0;
        double z = 0;
        double vx = leap.vx();
        double vy = leap.vy();
        double vz = leap.vz();
        int slide = -1;
        for (WindSample w : winds) {
            boolean landed = slide >= 0;
            if (deck.solid(x + vx, y + (landed ? STEP_UP : AIR_FOOT), z + vz)) {
                vx = 0;
                vz = 0;
            }
            x += vx;
            z += vz;
            if (landed) {
                if (!deck.under(x, z)) return false;
                if (++slide >= SLIDE_TICKS) return true;
            } else {
                y += vy;
                vy = (vy - leap.gravity()) * VERTICAL_DRAG;
                if (vy < 0) {
                    if (y > 0 && deck.solid(x, y, z)) {
                        y = Math.floor(y) + 1.0; // came down on something higher than it left
                        slide = 0;
                    } else if (y <= 0) {
                        if (deck.under(x, z)) slide = 0;
                        else if (y < FALLEN) return false;
                    }
                }
            }
            double drag = landed ? GROUND_DRAG : AIR_DRAG;
            vx *= drag;
            vz *= drag;
            double a = (landed ? ground : air).accel(w.strength()) * taper(vx, vz, w);
            vx += w.dirX() * a;
            vz += w.dirZ() * a;
        }
        return deck.under(x, z);
    }

    /**
     * How hard {@code leap} must lean into the wind (blocks/tick along {@code -wind}) to land on the train: 0 when it
     * lands by itself. Also 0 when {@code own}, the same jump with only the mob's own speed and no wind, would miss the
     * train altogether (then it means to leave, and the wind isn't what takes it); {@link #NO_LEAN} when nothing up to
     * {@link #MAX_LEAN} is enough.
     */
    static double lean(Leap leap, Leap own, WindSample[] winds, Push air, Push ground, Deck deck) {
        if (lands(leap, winds, air, ground, deck) || !lands(own, winds, s -> 0, s -> 0, barely(deck))) return 0;
        WindSample wind = strongest(winds);
        for (int step = 1; step * LEAN_STEP <= MAX_LEAN + 1e-9; step++) {
            double by = step * LEAN_STEP;
            if (lands(leap.leaning(-wind.dirX(), -wind.dirZ(), by), winds, air, ground, deck)) return by;
        }
        return NO_LEAN;
    }

    /** {@code deck} for a mob content to land on the last bit of it. */
    private static Deck barely(Deck deck) {
        return new Deck() {
            @Override
            public boolean under(double dx, double dz) {
                return deck.holds(dx, dz);
            }

            @Override
            public boolean holds(double dx, double dz) {
                return deck.holds(dx, dz);
            }

            @Override
            public boolean solid(double dx, double dy, double dz) {
                return deck.solid(dx, dy, dz);
            }
        };
    }

    /** The strongest of {@code winds}; calm when there are none. */
    static WindSample strongest(WindSample[] winds) {
        WindSample best = WindSample.CALM;
        for (WindSample w : winds) {
            if (w.strength() > best.strength()) best = w;
        }
        return best;
    }

    private static double taper(double vx, double vz, WindSample w) {
        return WindPush.taper(vx * w.dirX() + vz * w.dirZ(), false);
    }
}
