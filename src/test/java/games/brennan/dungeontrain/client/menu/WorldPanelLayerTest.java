package games.brennan.dungeontrain.client.menu;

import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Pins the order world-space menus draw in, which is the only thing that stacks them. */
final class WorldPanelLayerTest {

    private static final Vec3 CAM = new Vec3(0, 64, 0);

    @BeforeEach
    @AfterEach
    void emptyQueue() {
        WorldPanelLayer.drain(CAM, draw -> {});
    }

    @Test
    @DisplayName("menus draw farthest first, so the nearest ends up on top")
    void drawsFarToNear() {
        List<String> drawn = new ArrayList<>();
        WorldPanelLayer.submit(new Vec3(0, 64, 2), () -> drawn.add("near"));
        WorldPanelLayer.submit(new Vec3(0, 64, 9), () -> drawn.add("far"));
        WorldPanelLayer.submit(new Vec3(5, 64, 0), () -> drawn.add("middle"));

        WorldPanelLayer.drain(CAM, Runnable::run);

        assertEquals(List.of("far", "middle", "near"), drawn);
    }

    @Test
    @DisplayName("menus at the same spot keep the order they were submitted in")
    void equalDistanceKeepsSubmitOrder() {
        List<String> drawn = new ArrayList<>();
        Vec3 spot = new Vec3(3, 64, 0);
        WorldPanelLayer.submit(spot, () -> drawn.add("panel"));
        WorldPanelLayer.submit(spot, () -> drawn.add("group panel"));

        WorldPanelLayer.drain(CAM, Runnable::run);

        assertEquals(List.of("panel", "group panel"), drawn);
    }

    @Test
    @DisplayName("a menu that throws is skipped; the rest still draw and the queue empties")
    void throwingMenuDoesNotStopTheRest() {
        List<String> drawn = new ArrayList<>();
        WorldPanelLayer.submit(new Vec3(0, 64, 9), () -> { throw new IllegalStateException("broken panel"); });
        WorldPanelLayer.submit(new Vec3(0, 64, 2), () -> drawn.add("near"));

        WorldPanelLayer.drain(CAM, Runnable::run);

        assertEquals(List.of("near"), drawn);
        assertEquals(0, WorldPanelLayer.queuedCount());
    }

    @Test
    @DisplayName("nothing carries over into the next frame")
    void queueEmptiesEveryFrame() {
        List<String> drawn = new ArrayList<>();
        WorldPanelLayer.submit(new Vec3(0, 64, 2), () -> drawn.add("once"));

        WorldPanelLayer.drain(CAM, Runnable::run);
        WorldPanelLayer.drain(CAM, Runnable::run);

        assertEquals(List.of("once"), drawn);
    }

    @Test
    @DisplayName("a submit with no position or no draw is ignored")
    void ignoresIncompleteSubmits() {
        WorldPanelLayer.submit(null, () -> {});
        WorldPanelLayer.submit(new Vec3(0, 64, 2), null);

        assertEquals(0, WorldPanelLayer.queuedCount());
    }
}
