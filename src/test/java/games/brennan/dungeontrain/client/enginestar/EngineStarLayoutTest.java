package games.brennan.dungeontrain.client.enginestar;

import games.brennan.dungeontrain.perks.PerkTree;
import games.brennan.dungeontrain.perks.PerkTreeLoader;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EngineStarLayoutTest {

    private final PerkTree tree = PerkTreeLoader.get();
    private final EngineStarLayout layout = EngineStarLayout.of(tree);

    @Test
    void everyPerkHasAPositionAndTheEngineIsTheCentre() {
        assertEquals(tree.perks().size(), layout.size());
        assertArrayEquals(new double[] {0, 0, 0}, layout.position(PerkTree.ROOT), 1e-9);
        assertNull(layout.position("no-such-perk"));
    }

    @Test
    void keepsEachPerksDistanceFromTheEngine() {
        for (PerkTree.Perk p : tree.perks()) {
            if (p.at3d() != null) continue; // its own 3D place, free of the flat map
            double flat = Math.hypot(p.x() - PerkTree.CENTRE, p.y() - PerkTree.CENTRE) / EngineStarLayout.EDGE;
            double[] u = layout.position(p.id());
            double y = u[1] - p.lift() / EngineStarLayout.EDGE; // a lift (3D editor) raises it on top of the tilt
            assertEquals(flat, Math.sqrt(u[0] * u[0] + y * y + u[2] * u[2]), 1e-9, p.id());
        }
    }

    @Test
    void keepsEachPerksCompassDirection() {
        for (PerkTree.Perk p : tree.perks()) {
            if (p.isRoot() || p.at3d() != null) continue;
            double[] u = layout.position(p.id());
            double flatAngle = Math.atan2(p.y() - PerkTree.CENTRE, p.x() - PerkTree.CENTRE);
            assertEquals(flatAngle, Math.atan2(u[2], u[0]), 1e-9, p.id());
        }
    }

    @Test
    void isThreeDimensionalAndTheSameEveryTime() {
        Set<Long> heights = new HashSet<>();
        EngineStarLayout again = EngineStarLayout.of(tree);
        for (PerkTree.Perk p : tree.perks()) {
            assertArrayEquals(layout.position(p.id()), again.position(p.id()), 0.0);
            heights.add(Math.round(layout.position(p.id())[1] * 100));
        }
        assertTrue(heights.size() > tree.classes().size(), "classes should lean different ways");
    }

    @Test
    void positionIsACopy() {
        String id = tree.perks().get(1).id();
        double[] u = layout.position(id);
        assertNotNull(u);
        u[0] = 99;
        assertTrue(layout.position(id)[0] != 99);
    }
}
