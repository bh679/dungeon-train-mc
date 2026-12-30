package games.brennan.dungeontrain.client.menu;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.client.builder.BuilderPauseMenuHandler;
import games.brennan.dungeontrain.client.version.VersionStatusButton;
import games.brennan.dungeontrain.compat.ReplayModRecordingProbe;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.PauseScreen;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ScreenEvent;

import java.util.ArrayList;
import java.util.List;

/**
 * Leaves room for Replay Mod's Pause / Stop Recording row, which it draws under the pause menu's exit
 * slot while it records. That row is not a vanilla widget, so nothing else on the menu can see it.
 *
 * <p>On a short window our extra rows (Perks, My Builds) leave no space below the exit slot, so the
 * whole menu moves up by what is missing. Runs after the rows are placed (default priority) and before
 * the icons that line up with them ({@link PauseMenuIconRow}, {@link PauseMenuSocialsRow}: lowest).</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID, value = Dist.CLIENT)
public final class PauseMenuReplayRow {

    /** A 20-tall button and the 4 above it. */
    static final int HEIGHT = 24;
    /** Space kept free at the top and bottom of the window. */
    static final int TOP_MARGIN = 4;
    static final int BOTTOM_MARGIN = 2;

    private PauseMenuReplayRow() {}

    /** The space the row takes under the menu's last button: 0 unless Replay Mod is recording. */
    static int height() {
        return ReplayModRecordingProbe.isRecordingLocally() ? HEIGHT : 0;
    }

    @SubscribeEvent(priority = EventPriority.LOW)
    public static void onScreenInitPost(ScreenEvent.Init.Post event) {
        if (!(event.getScreen() instanceof PauseScreen pauseScreen) || !pauseScreen.showsPauseMenu()
                || BuilderPauseMenuHandler.handles(pauseScreen) || height() == 0) {
            return;
        }
        List<AbstractWidget> menu = new ArrayList<>();
        int top = Integer.MAX_VALUE;
        int bottom = 0;
        for (GuiEventListener listener : event.getListenersList()) {
            if (listener instanceof AbstractWidget w && !(w instanceof VersionStatusButton)) {
                menu.add(w);
                top = Math.min(top, w.getY());
                bottom = Math.max(bottom, w.getY() + w.getHeight());
            }
        }
        int lift = lift(top, bottom, pauseScreen.height);
        if (lift > 0) {
            menu.forEach(w -> w.setY(w.getY() - lift));
        }
    }

    /** How far up a menu spanning {@code top} to {@code bottom} moves so the row below it fits. */
    static int lift(int top, int bottom, int screenHeight) {
        int missing = bottom + HEIGHT + BOTTOM_MARGIN - screenHeight;
        return Math.max(0, Math.min(missing, top - TOP_MARGIN));
    }
}
