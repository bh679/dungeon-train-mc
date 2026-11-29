package games.brennan.dungeontrain.client.enginestar;

import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;

class EngineStarPathTest {

    @Test
    void pathIsBrightOnlyWhenBothEndsHoldPoints() {
        assertEquals(EngineStarRenderer.Path.ACTIVE, EngineStarRenderer.path(true, true));
        assertEquals(EngineStarRenderer.Path.OPEN, EngineStarRenderer.path(true, false));
        assertEquals(EngineStarRenderer.Path.OPEN, EngineStarRenderer.path(false, true));
        assertEquals(EngineStarRenderer.Path.CLOSED, EngineStarRenderer.path(false, false));
    }

    @Test
    void inactiveStarsFadeAndUnreachableOnesFadeMore() {
        assertEquals(1.0, EngineStarRenderer.starFade(true, false));
        assertEquals(1.0, EngineStarRenderer.starFade(true, true));
        double open = EngineStarRenderer.starFade(false, true), closed = EngineStarRenderer.starFade(false, false);
        org.junit.jupiter.api.Assertions.assertTrue(open < 1.0 && closed < open);
    }

    @Test
    void classNamesShowOnlyWithNothingKept() {
        Set<String> titled = Set.of("c0", "c3");
        assertEquals(titled, EngineStarRenderer.labelledClasses(titled, null, null));
        assertEquals(Set.of(), EngineStarRenderer.labelledClasses(titled,
            new EngineStarClient.Target(net.minecraft.core.BlockPos.ZERO, "health"), null));
        assertEquals(Set.of("c3"), EngineStarRenderer.labelledClasses(titled, null,
            new EngineStarClient.ClassTarget(net.minecraft.core.BlockPos.ZERO, "c3")));
    }
}
