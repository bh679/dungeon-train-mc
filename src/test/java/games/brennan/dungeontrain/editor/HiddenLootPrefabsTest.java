package games.brennan.dungeontrain.editor;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Which bundled loot prefabs a release build keeps out of the editor's loot list. */
final class HiddenLootPrefabsTest {

    @Test
    @DisplayName("a release build hides each listed bundled prefab")
    void releaseHidesListed() {
        for (String id : HiddenLootPrefabs.IDS) {
            assertTrue(HiddenLootPrefabs.decide(id, false, false), id);
        }
    }

    @Test
    @DisplayName("a dev build shows them all")
    void devBuildShowsListed() {
        for (String id : HiddenLootPrefabs.IDS) {
            assertFalse(HiddenLootPrefabs.decide(id, true, false), id);
        }
    }

    @Test
    @DisplayName("a prefab the player saved under a listed name still shows")
    void ownCopyShows() {
        assertFalse(HiddenLootPrefabs.decide("mining2", false, true));
    }

    @Test
    @DisplayName("other prefabs are never hidden")
    void othersShow() {
        assertFalse(HiddenLootPrefabs.decide("mining", false, false));
        assertFalse(HiddenLootPrefabs.decide("loot", false, false));
    }

    @Test
    @DisplayName("exactly the six agreed prefabs are listed, and each still ships")
    void listedPrefabsStillShip() {
        assertEquals(6, HiddenLootPrefabs.IDS.size());
        for (String id : HiddenLootPrefabs.IDS) {
            assertNotNull(
                HiddenLootPrefabsTest.class.getResource("/data/dungeontrain/prefabs/loot/" + id + ".json"),
                "no bundled loot prefab '" + id + "': renamed or removed?");
        }
    }
}
