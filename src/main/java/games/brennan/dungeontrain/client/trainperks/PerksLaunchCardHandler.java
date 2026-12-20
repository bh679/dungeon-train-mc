package games.brennan.dungeontrain.client.trainperks;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.client.SeenOnceMarker;
import games.brennan.dungeontrain.trainperks.PerksLaunch;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.TitleScreen;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import org.slf4j.Logger;

/**
 * Opens the {@link PerksLaunchCardScreen} over the title screen the first time perks have launched for this
 * version ({@link PerksLaunch#released}). A tester who has them early sees it at the launch like everyone else.
 *
 * <p>Tick-driven like {@code UpdatePromptHandler}: it waits for a title screen with no overlay and a short
 * delay, and gives way to any other card that is up. The relay's answer can land after the title screen is
 * shown, so it keeps looking until the card has been closed once.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID, value = Dist.CLIENT)
public final class PerksLaunchCardHandler {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** Ticks a title screen must have been up, matching the other title-screen cards. */
    static final int OPEN_DELAY_TICKS = 24;

    /** This session needs no more looking: the card has opened, or was seen in an earlier one. */
    private static boolean done;
    private static TitleScreen waitingOn;
    private static int waited;

    private PerksLaunchCardHandler() {}

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        if (done) return;
        Minecraft mc = Minecraft.getInstance();
        if (!(mc.screen instanceof TitleScreen title) || mc.getOverlay() != null) {
            waitingOn = null;
            return;
        }
        if (title != waitingOn) {
            waitingOn = title;
            waited = 0;
        }
        if (++waited < OPEN_DELAY_TICKS || !PerksLaunch.released()) return;
        done = true;
        waitingOn = null;
        SeenOnceMarker marker = SeenOnceMarker.perksLaunchCard();
        if (!marker.isFirstEver()) return;
        LOGGER.info("[DungeonTrain] perks have launched: showing the card");
        mc.setScreen(new PerksLaunchCardScreen(title, marker::markSeen));
    }
}
