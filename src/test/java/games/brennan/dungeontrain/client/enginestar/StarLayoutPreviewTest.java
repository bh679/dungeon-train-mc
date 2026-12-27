package games.brennan.dungeontrain.client.enginestar;

import games.brennan.dungeonperks.client.enginestar.*;

import games.brennan.dungeontrain.config.ClientDisplayConfig;
import games.brennan.dungeonperks.perks.PerkTree;
import games.brennan.dungeonperks.perks.PerkTreeLoader;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The Options preview of a Star layout keeps every star inside its box, whatever the layout and the turn. */
class StarLayoutPreviewTest {

    @Test
    void everyStarOfEveryLayoutStaysInTheBoxAsItTurns() {
        PerkTree tree = PerkTreeLoader.get();
        int w = 300, h = 140, margin = 10;
        for (String id : ClientDisplayConfig.STAR_LAYOUT_IDS) {
            EngineStarLayout layout = EngineStarLayout.of(tree, EngineStarLayouts.points(id));
            for (int step = 0; step < 24; step++) {
                Map<String, StarLayoutPreview.Dot> dots = StarLayoutPreview.project(tree, layout, step * Math.PI / 12, 0.42, w, h, margin);
                assertEquals(tree.perks().size(), dots.size(), id);
                for (Map.Entry<String, StarLayoutPreview.Dot> e : dots.entrySet()) {
                    StarLayoutPreview.Dot d = e.getValue();
                    assertTrue(d.x() >= margin - 1e-9 && d.x() <= w - margin + 1e-9, id + " " + e.getKey() + " x " + d.x());
                    assertTrue(d.y() >= h / 2.0 - (h / 2.0 - margin) - 1e-9 && d.y() <= h - margin + 1e-9, id + " " + e.getKey() + " y " + d.y());
                }
                StarLayoutPreview.Dot engine = dots.get(PerkTree.ROOT);
                assertEquals(w / 2.0, engine.x(), 1e-9, "The Engine sits in the middle");
                assertEquals(h / 2.0, engine.y(), 1e-9);
            }
        }
    }
}
