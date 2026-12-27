package games.brennan.dungeontrain.client;

import games.brennan.dungeontrain.DungeonTrain;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.InputEvent;

/**
 * When someone last touched this game: the "is anyone looking" signal for {@link AgentFrameCap}.
 *
 * <p>Window focus cannot answer that. A dev client launched from a background shell on macOS
 * reports itself focused for as long as it runs, with another app in front the whole time
 * (measured 2026-12-27: three such clients, every sample {@code focused=true}). A key, a mouse
 * button, the wheel or a cursor move only reaches the window when a person, or an agent driving
 * the screen, is really using it.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID, value = Dist.CLIENT)
public final class AgentFrameCapInput {

    private static volatile long lastInputNs = System.nanoTime();
    private static double lastCursorX = Double.NaN;
    private static double lastCursorY = Double.NaN;

    private AgentFrameCapInput() {}

    /** {@link System#nanoTime()} of the last input; the launch itself counts as one. */
    public static long lastInputNs() {
        return lastInputNs;
    }

    /** Called once a frame with the cursor position: a move counts as input. Render thread. */
    public static void sampleCursor(double x, double y) {
        if (x != lastCursorX || y != lastCursorY) {
            boolean first = Double.isNaN(lastCursorX);
            lastCursorX = x;
            lastCursorY = y;
            if (!first) lastInputNs = System.nanoTime();
        }
    }

    @SubscribeEvent
    public static void onKey(InputEvent.Key event) {
        lastInputNs = System.nanoTime();
    }

    @SubscribeEvent
    public static void onMouseButton(InputEvent.MouseButton.Pre event) {
        lastInputNs = System.nanoTime();
    }

    @SubscribeEvent
    public static void onScroll(InputEvent.MouseScrollingEvent event) {
        lastInputNs = System.nanoTime();
    }
}
