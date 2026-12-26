package games.brennan.dungeontrain.client;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.builder.BuilderMode;
import games.brennan.dungeontrain.editor.BuilderModeCategory;
import games.brennan.dungeontrain.editor.EditorCategory;
import games.brennan.dungeontrain.net.BuilderSetupPacket;
import games.brennan.dungeontrain.net.DungeonTrainNet;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import org.slf4j.Logger;

/**
 * One-shot post-world-load dispatcher for the title screen's Train Editor / Train Builder
 * buttons.
 *
 * <p>Both buttons create a fresh world and then need to do something once it is actually up.
 * That "wait for player + level + connection + gameMode, then wait a beat, then act" loop is
 * the tricky part, so it lives here once and the armed action decides what happens at the end
 * of it:</p>
 *
 * <ul>
 *   <li>{@link #queueAutoOpen(EditorCategory)} — fires the chat command
 *       {@code /dungeontrain editor <category>} (the same command the X-menu "Editor" entry
 *       runs, aimed at the category whose tile was clicked on the picker).</li>
 *   <li>{@link #queueBuilderSetup(BuilderMode)} — asks the server to build out the Train
 *       Builder world (platform, track, and this mode's carriages). The mode is a client-side
 *       choice, so the client is the only one who can tell the server about it.</li>
 * </ul>
 *
 * <p>Defensive reset: {@link TitleScreenLayoutHandler} clears the flag on every
 * title-screen init — covers the "user bailed back to title before world
 * finished loading" case. A previous version also cleared on
 * {@code ClientPlayerNetworkEvent.LoggingOut}, but that event fires spuriously
 * during the integrated-server handshake when transitioning from the title
 * screen into a fresh world and would wipe the flag before the tick handler
 * ever saw it.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID, value = Dist.CLIENT)
public final class EditorAutoOpenHandler {

    private static final Logger LOGGER = LogUtils.getLogger();
    /**
     * Margin between the four readiness checks in {@link #onClientTickPost} all passing and the
     * armed action firing, so the server has finished its own join work before it is asked to
     * stamp plots or a platform. Both worlds it fires in are created with {@code startsWithTrain =
     * false}, so there is no train bootstrap or intro cinematic left to wait out — half a second
     * is plenty. Was 2 s, an untuned margin from when the editor world still spawned a train.
     */
    private static final int DISPATCH_DELAY_TICKS = 10; // 0.5s @ 20Hz

    /**
     * What to do once the world is up. A {@code null} {@code builderMode} means the technical
     * editor, and {@code category} says which of its categories to open; any other value means
     * set that builder mode's world up, and {@code category} is unused. {@code thenReview} goes on into
     * Review Builds once the category is open.
     */
    private record PendingAction(BuilderMode builderMode, EditorCategory category, boolean thenReview) {
        boolean isEditor() {
            return builderMode == null;
        }
    }

    private static volatile PendingAction pending = null;
    private static int delayTicksRemaining = -1; // -1 = not yet started counting
    private static long waitTickLogCounter = 0;

    private EditorAutoOpenHandler() {}

    /** Open the editor on its default category — where a bare {@code /dungeontrain editor} lands. */
    public static void queueAutoOpen() {
        queueAutoOpen(EditorCategory.CARRIAGES);
    }

    /**
     * Open the editor on {@code category}, to fire once the fresh world has loaded.
     *
     * <p>Which category is a client-side choice made on the picker before the world existed, so
     * the client is the only one who can say — the same reason
     * {@link #queueBuilderSetup(BuilderMode)} has to carry its mode across the load.</p>
     */
    public static void queueAutoOpen(EditorCategory category) {
        arm(new PendingAction(null, category, false), "editor:" + category.id());
    }

    /**
     * Open the editor on its default category and go straight on into Review Builds. The category comes
     * first because a review returns the player to where they were, and a fresh world has nowhere to be.
     */
    public static void queueReview() {
        arm(new PendingAction(null, EditorCategory.CARRIAGES, true), "editor:review");
    }

    /** Arm the world-setup request for a Train Builder mode, to fire once its world has loaded. */
    public static void queueBuilderSetup(BuilderMode mode) {
        arm(new PendingAction(mode, null, false), "builder:" + mode.id());
    }

    private static void arm(PendingAction action, String describe) {
        pending = action;
        delayTicksRemaining = -1;
        waitTickLogCounter = 0;
        LOGGER.info("EditorAutoOpen: armed ({})", describe);
    }

    public static void clear() {
        if (pending != null) {
            LOGGER.info("EditorAutoOpen: cleared while pending (caller={})",
                    Thread.currentThread().getStackTrace()[2]);
        }
        pending = null;
        delayTicksRemaining = -1;
    }

    @SubscribeEvent
    public static void onClientTickPost(ClientTickEvent.Post event) {
        PendingAction action = pending;
        if (action == null) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        boolean playerReady = mc.player != null;
        boolean levelReady = mc.level != null;
        boolean connReady = mc.getConnection() != null;
        boolean gameModeReady = mc.gameMode != null;
        if (!playerReady || !levelReady || !connReady || !gameModeReady) {
            if (++waitTickLogCounter % 20 == 0) {
                LOGGER.info("EditorAutoOpen: waiting — player={}, level={}, conn={}, gameMode={}",
                        playerReady, levelReady, connReady, gameModeReady);
            }
            return;
        }
        if (delayTicksRemaining < 0) {
            delayTicksRemaining = DISPATCH_DELAY_TICKS;
            LOGGER.info("EditorAutoOpen: conditions met — dispatching in {} ticks", DISPATCH_DELAY_TICKS);
            return;
        }
        if (--delayTicksRemaining > 0) {
            return;
        }
        pending = null;
        delayTicksRemaining = -1;
        waitTickLogCounter = 0;

        if (action.isEditor()) {
            dispatchEditor(mc, action.category());
            if (action.thenReview()) mc.player.connection.sendCommand(BuilderModeCategory.REVIEW_COMMAND);
        } else {
            dispatchBuilderSetup(action.builderMode());
        }
    }

    private static void dispatchEditor(Minecraft mc, EditorCategory category) {
        String command = "dungeontrain editor " + category.id();
        LOGGER.info("EditorAutoOpen: dispatching `/{}` now", command);

        // Visible-in-chat dispatch:
        //  1. show a heads-up in the chat overlay so the player knows the
        //     auto-open just fired (and any error from the server side will
        //     land in the same chat below it).
        //  2. add the command to chat history (up-arrow recall).
        //  3. send via player.connection.sendCommand — the same path the
        //     vanilla chat screen uses for typed commands, which produces
        //     normal server-side feedback (success/error messages).
        if (mc.gui != null) {
            mc.gui.getChat().addMessage(Component.translatable("chat.dungeontrain.editor.auto_running", "/" + command)
                .withStyle(net.minecraft.ChatFormatting.GRAY));
            mc.gui.getChat().addMessage(Component.translatable("chat.dungeontrain.editor.please_wait")
                .withStyle(net.minecraft.ChatFormatting.YELLOW));
            mc.gui.getChat().addRecentChat("/" + command);
        }
        mc.player.connection.sendCommand(command);
    }

    private static void dispatchBuilderSetup(BuilderMode mode) {
        LOGGER.info("EditorAutoOpen: builder mode '{}' selected — requesting world setup", mode.id());
        // The server has no record of which tile was clicked, so tell it. It stamps the platform,
        // the track and this mode's carriages, then stands the player on the result.
        DungeonTrainNet.sendToServer(new BuilderSetupPacket(mode));
    }

    // Intentionally NOT clearing on ClientPlayerNetworkEvent.LoggingOut.
    // That event fires during the integrated-server handshake when transitioning
    // from title screen to a fresh world (no prior connection to log out from),
    // which would wipe the freshly-armed flag before the tick handler ever sees
    // it ready. The TitleScreenLayoutHandler.onScreenInitPost clear handles the
    // genuine "user bailed back to title" case on its own.
}
