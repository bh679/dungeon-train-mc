package games.brennan.dungeontrain.wind;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WindPushTest {

    private static final double JUST_UNDER = WindPush.STILL_SPEED * 0.99;
    private static final double JUST_OVER = WindPush.STILL_SPEED * 1.01;

    private static WindSample toward(double degrees) {
        return new WindSample(0.01, Math.toRadians(degrees), 0.0);
    }

    @Test
    void onlyAPushPastTheStandstillLimitMovesYou() {
        for (double heading : new double[] {0, 90, 180, 270}) {
            assertFalse(WindPush.beatsStandstill(JUST_UNDER, toward(heading)), "heading " + heading);
            assertTrue(WindPush.beatsStandstill(JUST_OVER, toward(heading)), "heading " + heading);
        }
        assertFalse(WindPush.beatsStandstill(0.0, toward(0)));
    }

    /** Each axis is judged alone, so a diagonal wind has to be stronger by a factor of √2. */
    @Test
    void aDiagonalWindNeedsMore() {
        assertFalse(WindPush.beatsStandstill(JUST_OVER, toward(45)));
        assertTrue(WindPush.beatsStandstill(JUST_OVER * Math.sqrt(2), toward(45)));
    }
}
