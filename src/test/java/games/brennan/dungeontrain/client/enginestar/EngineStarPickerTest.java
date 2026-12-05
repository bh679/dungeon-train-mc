package games.brennan.dungeontrain.client.enginestar;

import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class EngineStarPickerTest {

    private static final Vec3 EYE = Vec3.ZERO;
    private static final Vec3 NORTH = new Vec3(0, 0, -1);

    @Test
    void picksTheStarInLine() {
        Map<String, Vec3> stars = Map.of("a", new Vec3(0, 0, -2), "b", new Vec3(1, 0, -2));
        assertEquals("a", EngineStarPicker.pick(EYE, NORTH, stars, Set.of("a", "b"), id -> 0.05));
    }

    @Test
    void picksTheCloserMissWhenTwoAreNear() {
        Map<String, Vec3> stars = Map.of("a", new Vec3(0.08, 0, -2), "b", new Vec3(0.02, 0, -2));
        assertEquals("b", EngineStarPicker.pick(EYE, NORTH, stars, Set.of("a", "b"), id -> 0.05));
    }

    @Test
    void ignoresStarsBehindTooFarOffOrNotPickable() {
        Map<String, Vec3> stars = Map.of("behind", new Vec3(0, 0, 2), "off", new Vec3(0.5, 0, -2),
            "hidden", new Vec3(0, 0, -3), "inside", new Vec3(0, 0, -0.1));
        assertNull(EngineStarPicker.pick(EYE, NORTH, stars, Set.of("behind", "off", "inside"), id -> 0.05));
    }
}
