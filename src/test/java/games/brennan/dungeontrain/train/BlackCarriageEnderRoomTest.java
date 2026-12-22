package games.brennan.dungeontrain.train;

import games.brennan.dungeontrain.editor.CarriageContentsGroupStore;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A black carriage always carries the Ender Chest room, and there is no black carriage without it. */
final class BlackCarriageEnderRoomTest {

    private static final CarriageVariant BLACK = CarriageVariant.custom(BlackCarriagePlan.VARIANT_ID);

    @BeforeEach
    @AfterEach
    void cleanSlate() {
        CarriageContentsRegistry.clear();
        CarriageContentsGroupStore.clearCache();
    }

    private static void register(String id) {
        CarriageContentsRegistry.register((CarriageContents.Custom) CarriageContents.custom(id));
    }

    @Test
    @DisplayName("black carriage room: always the Ender Chest room or its group's version")
    void blackRoom_isAlwaysEnder() {
        register("ender");
        register("dungeonchest");
        register("cows");
        register("books");
        CarriageContentsGroupStore.injectForTesting("ender",
            new CarriageContentsGroup(List.of(new CarriageContentsGroup.Member("dungeonchest", 1))));
        Set<String> seen = new HashSet<>();
        for (int i = -200; i < 200; i++) {
            seen.add(CarriagePlacer.pickEnderRoom(42L, i, BLACK, null).id());
        }
        assertTrue(Set.of("ender", "dungeonchest").containsAll(seen), "black carriage got " + seen);
    }

    @Test
    @DisplayName("no Ender Chest room registered: no black carriage is planned")
    void noEnderRoom_noBlack() {
        register("cows");
        assertFalse(CarriagePlacer.enderRoomFits(null));
        register("ender");
        assertTrue(CarriagePlacer.enderRoomFits(null));
    }

    @Test
    @DisplayName("ordinary draw never picks black, whatever the index")
    void ordinaryDraw_neverBlack() {
        CarriageVariantRegistry.clear();
        CarriageVariantRegistry.register((CarriageVariant.Custom) BLACK);
        CarriageGenerationConfig cfg = new CarriageGenerationConfig(CarriageGenerationMode.RANDOM_GROUPED, 3, 7L);
        for (int i = 0; i < 300; i++) {
            assertFalse(BlackCarriagePlan.VARIANT_ID.equals(CarriagePlacer.variantForIndex(i, cfg).id())
                    && !CarriagePlacer.enderRoomFits(null),
                "black at " + i + " with no Ender Chest room");
        }
        CarriageVariantRegistry.clear();
        assertEquals(0, CarriageContentsRegistry.allContents().stream()
            .filter(c -> c.id().equals("ender")).count());
    }
}
