package games.brennan.dungeontrain.client.loadingnews;

import games.brennan.dungeontrain.DungeonTrain;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ScreenEvent;
import org.lwjgl.glfw.GLFW;

/** Clicks and scrolling for the loading text's speed control ({@link SpeedHover}), on whichever loading screen drew it. */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID, value = Dist.CLIENT)
public final class SpeedHoverInput {

    /** Scrolling not yet worth a step: trackpads send small parts of a notch. */
    private static double scrolled;

    private SpeedHoverInput() {}

    @SubscribeEvent
    public static void onMouseClicked(ScreenEvent.MouseButtonPressed.Pre event) {
        if (event.getButton() != GLFW.GLFW_MOUSE_BUTTON_LEFT) return;
        int direction = SpeedHover.buttonAt(event.getMouseX(), event.getMouseY());
        if (direction == 0) return;
        LoadingTextSpeed.step(direction);
        event.setCanceled(true);
    }

    @SubscribeEvent
    public static void onMouseScrolled(ScreenEvent.MouseScrolled.Pre event) {
        if (!SpeedHover.over(event.getMouseX(), event.getMouseY())) {
            scrolled = 0;
            return;
        }
        scrolled += event.getScrollDeltaY();
        if (Math.abs(scrolled) >= 1) {
            LoadingTextSpeed.step(scrolled > 0 ? 1 : -1);
            scrolled = 0;
        }
        event.setCanceled(true);
    }
}
