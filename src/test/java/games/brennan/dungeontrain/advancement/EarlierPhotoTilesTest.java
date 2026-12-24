package games.brennan.dungeontrain.advancement;

import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

/** What a client's report of old photos may keep on the advancement screen. */
class EarlierPhotoTilesTest {

    private static final ResourceLocation SAY_CHEESE = dt("enchiridion/say_cheese");
    private static final ResourceLocation TAB = dt(EnchiridionAdvancements.DARKROOM_ROOT);

    private static ResourceLocation dt(String path) {
        return ResourceLocation.fromNamespaceAndPath("dungeontrain", path);
    }

    @Test
    @DisplayName("a reported photo advancement shows, with the tab it is on, and nothing else does")
    void showsReportedAndTab() {
        assertEquals(Set.of(SAY_CHEESE, TAB), EarlierPhotoTiles.toShow(List.of(SAY_CHEESE), id -> true));
    }

    @Test
    @DisplayName("nothing reported shows nothing, not even the tab")
    void nothingReported() {
        assertEquals(Set.of(), EarlierPhotoTiles.toShow(List.of(), id -> true));
    }

    @Test
    @DisplayName("anything that isn't a real photo advancement is ignored")
    void ignoresOthers() {
        List<ResourceLocation> reported = List.of(dt("secrete_menu/tfarcenim"), dt("dungeon_train/completionist"),
            ResourceLocation.withDefaultNamespace("enchiridion/say_cheese"), dt("enchiridion/made_up"));
        assertEquals(Set.of(), EarlierPhotoTiles.toShow(reported, id -> !id.getPath().endsWith("made_up")));
    }

    @Test
    @DisplayName("outside a player's own tab update nothing is kept")
    void noPlayer() {
        assertFalse(EarlierPhotoTiles.isShown(SAY_CHEESE));
    }
}
