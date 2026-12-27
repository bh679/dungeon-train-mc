package games.brennan.dungeontrain.client;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.client.nap.NapQuit;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.AlertScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.network.chat.Component;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ScreenEvent;
import org.slf4j.Logger;

import javax.annotation.Nullable;

/**
 * The client half of the host being taken out of a shared world for being away
 * ({@code net/AfkLeavePacket}): leave to the title screen, and say why once they are there.
 *
 * <p>After a bed save the world goes the way it does after a bed ({@link NapQuit#leaveNow}), without
 * the farewell pages: nobody is at the keyboard to answer them. Without one the world is saved and
 * closed ({@link DeathScreenLayoutHandler#goToTitleScreen}).</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID, value = Dist.CLIENT)
public final class AfkLeaveClient {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** The notice the next title screen opens behind, or null. Client thread only. */
    @Nullable
    private static Component pendingNotice = null;

    private AfkLeaveClient() {}

    /** Leave now. Client thread. */
    public static void leave(boolean napped, String levelId) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;
        LOGGER.info("[DungeonTrain] AFK leave: {}", napped ? "bed save taken, leaving '" + levelId + "'" : "saving and closing the world");
        pendingNotice = Component.translatable(noticeKey(napped));
        if (napped) {
            NapQuit.leaveNow(levelId, false);
        } else {
            DeathScreenLayoutHandler.goToTitleScreen();
        }
    }

    /** Which line the title screen notice shows. */
    static String noticeKey(boolean napped) {
        return napped ? "gui.dungeontrain.afk_leave.napped" : "gui.dungeontrain.afk_leave.saved";
    }

    @SubscribeEvent
    public static void onScreenOpening(ScreenEvent.Opening event) {
        if (pendingNotice == null || !(event.getNewScreen() instanceof TitleScreen)) return;
        Component message = pendingNotice;
        pendingNotice = null;
        event.setNewScreen(new AlertScreen(() -> Minecraft.getInstance().setScreen(new TitleScreen()),
            Component.translatable("gui.dungeontrain.afk_leave.title"), message));
    }
}
