package games.brennan.dungeontrain.client;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.net.WorldPauseBackPacket;
import games.brennan.dungeontrain.net.DungeonTrainNet;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;

/**
 * The client half of a world held because its host is away ({@code event/HostAwayPause}).
 *
 * <p>While the server says the world is held, a screen stays over the game: guests get
 * {@link WorldPausedScreen}, which is the chat screen with a heading, so they can talk at once;
 * the host gets {@link WorldPausedHostScreen}, where any key or click says they are back. The
 * screens are only what the player sees. The server refuses actions on its own.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID, value = Dist.CLIENT)
public final class WorldPauseClient {

    private static boolean paused = false;
    private static boolean host = false;
    private static String hostName = "";

    private WorldPauseClient() {}

    /** From {@code net/WorldPausedPacket}. Client thread. */
    public static void apply(boolean nowPaused, boolean isHost, String name) {
        Minecraft mc = Minecraft.getInstance();
        paused = nowPaused;
        host = isHost;
        hostName = name;
        if (mc.player == null) return;
        if (!nowPaused) {
            if (isPauseScreen(mc.screen)) mc.setScreen(null);
            return;
        }
        AfkWarningNotice.clear();
        // An open chest or inventory would otherwise sit under the heading with a held item.
        if (mc.player.containerMenu != mc.player.inventoryMenu) mc.player.closeContainer();
        show(mc);
    }

    /** True while the server holds the world for an away host. */
    public static boolean isPaused() {
        return paused;
    }

    /** The host says they are back; the server ends the pause and tells everyone. */
    static void hostIsBack() {
        paused = false;
        DungeonTrainNet.sendToServer(new WorldPauseBackPacket());
        Minecraft mc = Minecraft.getInstance();
        if (isPauseScreen(mc.screen)) mc.setScreen(null);
    }

    static boolean isPauseScreen(Screen screen) {
        return screen instanceof WorldPausedScreen || screen instanceof WorldPausedHostScreen;
    }

    /** Should the pause screen be put (back) up? Never over another screen, never for the dead. */
    static boolean shouldShow(boolean paused, boolean inWorld, boolean alive, boolean screenOpen) {
        return paused && inWorld && alive && !screenOpen;
    }

    private static void show(Minecraft mc) {
        if (mc.player == null || !mc.player.isAlive()) return;
        mc.setScreen(host ? new WorldPausedHostScreen() : new WorldPausedScreen(hostName));
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (shouldShow(paused, mc.level != null && mc.player != null,
                mc.player != null && mc.player.isAlive(), mc.screen != null)) {
            show(mc);
        }
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        paused = false;
        host = false;
        hostName = "";
    }
}
