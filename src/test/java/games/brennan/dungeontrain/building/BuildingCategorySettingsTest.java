package games.brennan.dungeontrain.building;

import games.brennan.dungeontrain.worldgen.TrainPhase;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class BuildingCategorySettingsTest {

    private static final BuildingCategorySettings D = BuildingCategorySettings.defaults();

    @Test
    @DisplayName("the two built-ins are always there, in front, in the WWOO stretch and the Lost City")
    void builtIns() {
        assertEquals(List.of("buildings", "lost_city"), D.categories().stream().map(BuildingCategory::id).toList());
        for (BuildingCategory c : D.categories()) assertEquals(BuildingCategorySettings.DEFAULT_MASK, c.bandMask());
        BuildingCategorySettings parsed = BuildingCategorySettings.parse(
            "{\"categories\":[{\"id\":\"ruins\",\"name\":\"Ruins\",\"bands\":[\"amplified\"]}]}");
        assertEquals(List.of("buildings", "lost_city", "ruins"),
            parsed.categories().stream().map(BuildingCategory::id).toList());
        assertSame(D, D.without("buildings"));
        assertEquals(3, parsed.without("lost_city").categories().size());
    }

    @Test
    @DisplayName("settings survive a save and load")
    void roundTrip() {
        BuildingCategorySettings s = D
            .with(new BuildingCategory("ruins", "Mossy Ruins", TrainPhase.AMPLIFIED.bit() | TrainPhase.LOST_CITY.bit()))
            .with(D.find("lost_city").orElseThrow().withBand(TrainPhase.OVERWORLD, false))
            .withDensity(TrainPhase.AMPLIFIED, BuildingDensity.TOWN);
        BuildingCategorySettings back = BuildingCategorySettings.parse(s.toJson());
        assertEquals(s, back);
        assertEquals(BuildingDensity.TOWN, back.densityOf(TrainPhase.AMPLIFIED));
        assertFalse(back.categoryUses("lost_city", TrainPhase.OVERWORLD));
    }

    @Test
    @DisplayName("only bands a building can stand in are ever set")
    void hostableOnly() {
        BuildingCategory c = new BuildingCategory("x", "X", TrainPhase.NETHER.bit() | TrainPhase.BETA.bit()
            | TrainPhase.AMPLIFIED.bit());
        assertEquals(TrainPhase.AMPLIFIED.bit(), c.bandMask());
        BuildingCategorySettings parsed = BuildingCategorySettings.parse(
            "{\"density\":{\"nether\":\"city\",\"amplified\":\"village\"}}");
        assertEquals(BuildingDensity.VILLAGE, parsed.densityOf(TrainPhase.AMPLIFIED));
        assertFalse(parsed.densities().containsKey(TrainPhase.NETHER));
        assertEquals(BuildingCategorySettings.HOSTABLE, parsed.densities().keySet());
    }

    @Test
    @DisplayName("a building whose category is gone reads as Buildings")
    void staleCategory() {
        assertEquals("buildings", D.resolve("ruins"));
        assertTrue(D.categoryUses("ruins", TrainPhase.LOST_CITY));
        assertEquals("ruins", D.with(new BuildingCategory("ruins", "Ruins", 0)).resolve("ruins"));
    }

    @Test
    @DisplayName("ids come from names; steps walk and stop at the ends")
    void idsAndSteps() {
        assertEquals("mossy_ruins_2", BuildingCategory.idFrom("  Mossy Ruins #2 "));
        assertEquals("", BuildingCategory.idFrom("!!!"));
        assertEquals(BuildingDensity.SPRINKLE, BuildingDensity.SPRINKLE.previous());
        assertEquals(BuildingDensity.CITY, BuildingDensity.TOWN.next());
        assertEquals(BuildingDensity.CITY, BuildingDensity.CITY.next());
    }

    @Test
    @DisplayName("a building's sidecar keeps its category, and an old sidecar re-saves unchanged")
    void metaCategory() {
        assertEquals("buildings", BuildingMeta.parse("{\"weight\": 4}").category());
        assertEquals("{\n  \"weight\": 4\n}\n", BuildingMeta.parse("{\"weight\": 4}").toJson());
        BuildingMeta moved = BuildingMeta.DEFAULT.withWeight(6).withCategory("ruins");
        BuildingMeta back = BuildingMeta.parse(moved.toJson());
        assertEquals(6, back.weight());
        assertEquals("ruins", back.category());
        assertEquals("buildings", BuildingMeta.parse("{\"category\": \"Bad Id\"}").category());
    }
}
