package games.brennan.dungeontrain.wind;

import org.junit.jupiter.api.Test;

import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WindForecastTest {

    private static final WindForecast.Push GROUND = s -> Math.max(0.0, s - 0.004);
    private static final WindForecast.Push AIR = s -> s * 2.5;
    /** A plain jump on the spot. */
    private static final WindForecast.Leap HOP = new WindForecast.Leap(0, 0.42, 0, 0.08);

    private static final double HALF_WIDTH = 0.3;

    /** Wind toward +Z, the same every tick. */
    private static WindSample[] wind(double strength) {
        WindSample[] out = new WindSample[40];
        Arrays.fill(out, new WindSample(strength, Math.toRadians(90), 0));
        return out;
    }

    /** A flat roof reaching {@code back} blocks upwind and {@code front} downwind of the mob. */
    private static WindForecast.Deck roof(double back, double front) {
        return new WindForecast.Deck() {
            @Override
            public boolean under(double dx, double dz) {
                return dz >= -back && dz <= front;
            }

            @Override
            public boolean holds(double dx, double dz) {
                return under(dx, dz - HALF_WIDTH) || under(dx, dz + HALF_WIDTH);
            }

            @Override
            public boolean solid(double dx, double dy, double dz) {
                return dy < 0 && under(dx, dz);
            }
        };
    }

    /** The same roof with a one-block railing on its downwind edge. */
    private static WindForecast.Deck railed(double back, double front) {
        WindForecast.Deck flat = roof(back, front);
        return new WindForecast.Deck() {
            @Override
            public boolean under(double dx, double dz) {
                return flat.under(dx, dz);
            }

            @Override
            public boolean holds(double dx, double dz) {
                return flat.holds(dx, dz);
            }

            @Override
            public boolean solid(double dx, double dy, double dz) {
                return flat.solid(dx, dy, dz) || (dy >= 0 && dy < 1 && dz >= front - 1 && dz <= front);
            }
        };
    }

    @Test
    void onlyAMobNearTheEdgeIsBlownOff() {
        assertTrue(WindForecast.blownOff(wind(0.04), GROUND, roof(7, 1)));
        assertFalse(WindForecast.blownOff(wind(0.04), GROUND, roof(1, 7)));
    }

    @Test
    void stillAirAndABreezeMoveNobody() {
        assertFalse(WindForecast.blownOff(wind(0), GROUND, roof(7, 0.1)));
        assertFalse(WindForecast.blownOff(wind(0.003), GROUND, roof(7, 0.1)));
    }

    @Test
    void aGustStillToComeCounts() {
        WindSample[] winds = wind(0);
        Arrays.fill(winds, 25, 40, new WindSample(0.07, Math.toRadians(90), 1));
        assertTrue(WindForecast.blownOff(winds, GROUND, roof(7, 1)));
    }

    @Test
    void aRailingHoldsAMobStandingAtIt() {
        assertFalse(WindForecast.blownOff(wind(0.07), GROUND, railed(6, 2)));
    }

    @Test
    void aJumpThatLandsNeedsNoLean() {
        assertEquals(0, WindForecast.lean(HOP, HOP, wind(0.01), AIR, GROUND, roof(4, 4)), 1e-12);
        assertEquals(0, WindForecast.lean(HOP, HOP, wind(0), AIR, GROUND, roof(4, 0.5)), 1e-12);
    }

    @Test
    void theLeanIsJustEnough() {
        WindSample[] winds = wind(0.02);
        WindForecast.Deck deck = roof(6, 2);
        double lean = WindForecast.lean(HOP, HOP, winds, AIR, GROUND, deck);
        assertTrue(lean > 0 && lean <= WindForecast.MAX_LEAN + 1e-9, "lean " + lean);
        assertTrue(WindForecast.lands(HOP.leaning(0, -1, lean), winds, AIR, GROUND, deck));
        assertFalse(WindForecast.lands(HOP.leaning(0, -1, lean - WindForecast.LEAN_STEP), winds, AIR, GROUND, deck));
    }

    @Test
    void aJumpNothingCanSaveIsRefused() {
        assertEquals(WindForecast.NO_LEAN, WindForecast.lean(HOP, HOP, wind(0.1), AIR, GROUND, roof(3, 3)), 1e-12);
    }

    /** A mob jumping off the train on purpose isn't the wind's doing. */
    @Test
    void aJumpOffTheTrainIsLeftAlone() {
        WindForecast.Leap off = new WindForecast.Leap(0, 0.42, 0.4, 0.08);
        assertEquals(0, WindForecast.lean(off, off, wind(0.1), AIR, GROUND, roof(6, 1)), 1e-12);
    }

    /** Sliding downwind already isn't meaning to leave. */
    @Test
    void aJumpWhileSlidingWithTheWindIsStillRefused() {
        WindForecast.Leap sliding = new WindForecast.Leap(0, 0.42, 0.2, 0.08);
        assertEquals(WindForecast.NO_LEAN, WindForecast.lean(sliding, HOP, wind(0.1), AIR, GROUND, roof(6, 1)), 1e-12);
    }

    /** Standing with its middle just past the edge, a mob still has to jump back in, or not at all. */
    @Test
    void aMobHangingOverTheEdgeIsNotLeaving() {
        double lean = WindForecast.lean(HOP, HOP, wind(0.01), AIR, GROUND, roof(6, -0.05));
        assertTrue(lean > 0, "lean " + lean);
        assertEquals(WindForecast.NO_LEAN, WindForecast.lean(HOP, HOP, wind(0.1), AIR, GROUND, roof(6, -0.05)), 1e-12);
    }

    @Test
    void onlyDeepMobsMindTheWind() {
        assertFalse(MobWindSense.mindsAt(MobWindSense.START_LEVEL - 1));
        assertTrue(MobWindSense.mindsAt(MobWindSense.START_LEVEL));
    }
}
