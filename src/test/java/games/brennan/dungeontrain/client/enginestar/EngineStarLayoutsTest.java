package games.brennan.dungeontrain.client.enginestar;

import games.brennan.dungeontrain.config.ClientDisplayConfig;
import games.brennan.dungeontrain.perks.PerkTree;
import games.brennan.dungeontrain.perks.PerkTreeLoader;
import org.junit.jupiter.api.Test;

import java.io.StringReader;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The Engine Star layouts players pick in Options (layouts.json, made by the 3D editor's gen-presets.mjs). */
class EngineStarLayoutsTest {

    private final PerkTree tree = PerkTreeLoader.get();

    @Test
    void everyChoiceButTheDefaultShipsAndPlacesEveryPerk() {
        assertEquals(EngineStarLayouts.DEFAULT, ClientDisplayConfig.STAR_LAYOUT_IDS.get(0), "bands is the default");
        assertEquals(ClientDisplayConfig.STAR_LAYOUT_IDS.size() - 1, EngineStarLayouts.all().size(), "one file entry per non-default choice");
        for (String id : ClientDisplayConfig.STAR_LAYOUT_IDS.subList(1, ClientDisplayConfig.STAR_LAYOUT_IDS.size())) {
            Map<String, double[]> points = EngineStarLayouts.points(id);
            for (PerkTree.Perk p : tree.perks()) {
                if (p.isRoot()) continue;
                assertNotNull(points.get(p.id()), id + " has no place for " + p.id() + ": rerun scripts/perks/editor/engine-star/gen-presets.mjs");
            }
        }
    }

    @Test
    void theDefaultIsTheTreesOwnLayout() {
        assertTrue(EngineStarLayouts.points(EngineStarLayouts.DEFAULT).isEmpty());
        assertTrue(EngineStarLayouts.points("no-such-layout").isEmpty());
        EngineStarLayout plain = EngineStarLayout.of(tree), same = EngineStarLayout.of(tree, EngineStarLayouts.points("bands"));
        for (PerkTree.Perk p : tree.perks()) assertArrayEquals(plain.position(p.id()), same.position(p.id()), 0.0, p.id());
    }

    @Test
    void aChosenLayoutMovesOnlyTheStarsItNamesAndNeverTheEngine() {
        PerkTree.Perk some = tree.perks().stream().filter(p -> !p.isRoot()).findFirst().orElseThrow();
        EngineStarLayout moved = EngineStarLayout.of(tree, Map.of(some.id(), new double[] {29, -58, 87}, PerkTree.ROOT, new double[] {1, 2, 3}));
        assertArrayEquals(new double[] {0.1, -0.2, 0.3}, moved.position(some.id()), 1e-12);
        assertArrayEquals(new double[] {0, 0, 0}, moved.position(PerkTree.ROOT), 0.0);
        EngineStarLayout plain = EngineStarLayout.of(tree);
        for (PerkTree.Perk p : tree.perks()) {
            if (!p.id().equals(some.id())) assertArrayEquals(plain.position(p.id()), moved.position(p.id()), 0.0, p.id());
        }
    }

    @Test
    void aBrokenFileIsRefused() {
        assertThrows(RuntimeException.class, () -> EngineStarLayouts.parse(new StringReader("{\"layouts\":{\"x\":{\"a\":[1,2]}}}")));
        assertThrows(RuntimeException.class, () -> EngineStarLayouts.parse(new StringReader("{}")));
    }
}
