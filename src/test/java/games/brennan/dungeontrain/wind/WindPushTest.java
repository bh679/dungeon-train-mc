package games.brennan.dungeontrain.wind;

import com.google.gson.JsonObject;
import games.brennan.dungeontrain.RepoPaths;
import com.google.gson.JsonParser;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import static org.junit.jupiter.api.Assertions.assertEquals;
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

    /** Wind toward +X; {@code downwind} is the speed already carried along it. */
    private static double taperAt(double downwind, boolean gliding) {
        return WindPush.taper(new Vec3(downwind, 0, 0), toward(0), gliding);
    }

    @Test
    void walkersStopBeingPushedAtTheWalkingCap() {
        assertEquals(1.0, taperAt(0.2, false), 1e-12);
        assertEquals(0.0, taperAt(WindPush.MAX_DOWNWIND_SPEED, false), 1e-12);
        assertEquals(0.0, taperAt(1.0, false), 1e-12);
    }

    /** A tailwind still carries a glider at normal glide speed, but never adds to a rocket boost. */
    @Test
    void glidersKeepATailwindUpToGlideSpeed() {
        assertEquals(1.0, taperAt(1.0, true), 1e-12);
        assertEquals(0.0, taperAt(WindPush.MAX_GLIDE_DOWNWIND_SPEED, true), 1e-12);
        assertEquals(0.0, taperAt(2.5, true), 1e-12);
    }

    /** A headwind always pushes in full, walking or gliding. */
    @Test
    void aHeadwindIsNeverTapered() {
        assertEquals(1.0, taperAt(-1.5, false), 1e-12);
        assertEquals(1.0, taperAt(-1.5, true), 1e-12);
    }

    @Test
    void elytraFactorDefaultsAndRoundTrips() throws IOException {
        JsonObject o = JsonParser.parseString(Files.readString(
                RepoPaths.resources().resolve("data/dungeontrain/wind/profile.json"), StandardCharsets.UTF_8))
                .getAsJsonObject();
        o.remove("elytraFactor");
        assertEquals(WindProfile.DEFAULT_ELYTRA_FACTOR, WindProfile.parse(o.toString()).elytraFactor(), 1e-12);
        o.addProperty("elytraFactor", 0.55);
        WindProfile p = WindProfile.parse(o.toString());
        assertEquals(0.55, p.elytraFactor(), 1e-12);
        assertEquals(p, WindProfile.parse(p.toJson()));
    }

    /** Slowness takes the same 15% a level off the wind as off walking, and never turns the wind around. */
    @Test
    void slownessWeakensTheWindLikeItWeakensWalking() {
        assertEquals(1.0, WindPush.slownessFactor(0.0), 1e-12);
        for (int level = 1; level <= 6; level++) {
            assertEquals(1.0 - 0.15 * level, WindPush.slownessFactor(-0.15 * level), 1e-12, "level " + level);
        }
        assertEquals(0.0, WindPush.slownessFactor(-0.15 * 7), 1e-12);
        assertEquals(1.0, WindPush.slownessFactor(0.4), 1e-12, "never strengthens the wind");
    }
}
