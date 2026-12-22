package games.brennan.dungeontrain.client.loadingnews;

import com.mojang.blaze3d.platform.InputConstants;
import games.brennan.dungeontrain.DungeonTrain;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ScreenEvent;
import org.lwjgl.glfw.GLFW;

/**
 * Clicks and keys for the loading changelog's arrows ({@link ChangelogNav}), on whichever loading
 * screen drew them: the left and right arrows (or keys) pause and step, the play button (or Enter)
 * resumes. Space is left to the loading screens, which use it to start and skip.
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID, value = Dist.CLIENT)
public final class ChangelogNavInput {

    private ChangelogNavInput() {}

    @SubscribeEvent
    public static void onMouseClicked(ScreenEvent.MouseButtonPressed.Pre event) {
        if (event.getButton() != GLFW.GLFW_MOUSE_BUTTON_LEFT) return;
        switch (ChangelogNav.hit(event.getMouseX(), event.getMouseY())) {
            case BACK -> LoadingChangelog.step(-1);
            case FORWARD -> LoadingChangelog.step(1);
            case PLAY -> LoadingChangelog.resume();
            case NONE -> {
                return;
            }
        }
        event.setCanceled(true);
    }

    @SubscribeEvent
    public static void onKeyPressed(ScreenEvent.KeyPressed.Pre event) {
        if (!ChangelogNav.showing()) return;
        switch (event.getKeyCode()) {
            case InputConstants.KEY_LEFT -> LoadingChangelog.step(-1);
            case InputConstants.KEY_RIGHT -> LoadingChangelog.step(1);
            case InputConstants.KEY_RETURN, InputConstants.KEY_NUMPADENTER -> {
                if (!LoadingChangelog.paused()) return;
                LoadingChangelog.resume();
            }
            default -> {
                return;
            }
        }
        event.setCanceled(true);
    }
}
