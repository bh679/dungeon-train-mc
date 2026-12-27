package games.brennan.dungeontrain.client;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.client.menu.plot.EditorTypeMenuRenderer;
import games.brennan.dungeontrain.config.ClientDisplayConfig;
import games.brennan.dungeontrain.editor.EditorMenusMode;
import games.brennan.dungeontrain.editor.EditorPrefs;
import games.brennan.dungeontrain.net.DungeonTrainNet;
import games.brennan.dungeontrain.net.EditorPrefsPacket;
import net.minecraft.client.Minecraft;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import org.slf4j.Logger;

/**
 * Client side of the editor Settings that follow the player ({@link EditorPrefs}): sends the saved
 * choices at login, and once the server has answered, writes every later change back to
 * {@code dungeontrain-client.toml}.
 *
 * <p>Changes are read off the client mirrors the Settings rows already draw from, once a second,
 * rather than at each command: a row, a quick toggle, a typed command and the Welcome Panel's own
 * close button all end in the same mirror.</p>
 *
 * <p>Two rules keep someone else's values out of the file. Nothing is recorded before the server's
 * answer, because the packets a login brings carry the world's old values. And the world's shared
 * rows are recorded only while this client hosts the world; on another player's server they are
 * that world's, not this player's.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID, value = Dist.CLIENT)
public final class EditorPrefsSyncClient {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** How often (client ticks) the mirrors are compared with the saved choices. */
    private static final int CHECK_TICKS = 20;

    /** True once the server has applied this connection's choices. */
    private static volatile boolean acked;
    /** The Welcome Panel mirror as last seen; only a change to it is a choice (it starts unknown). */
    private static boolean lastWelcomeDismissed;
    private static int ticks;

    private EditorPrefsSyncClient() {}

    @SubscribeEvent
    public static void onLoggingIn(ClientPlayerNetworkEvent.LoggingIn event) {
        acked = false;
        try {
            DungeonTrainNet.sendToServer(new EditorPrefsPacket(ClientDisplayConfig.getEditorSettings()));
        } catch (RuntimeException e) {
            // Unsent means unanswered: nothing is recorded this session and the saved choices stay.
            LOGGER.warn("[DungeonTrain] Could not send saved editor settings", e);
        }
    }

    @SubscribeEvent
    public static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        acked = false;
    }

    /** The server has applied the choices: the mirrors are settled, recording may start. */
    public static void onAck() {
        lastWelcomeDismissed = EditorTypeMenuRenderer.helpPanelDismissed();
        // While Menus is Off the mirror cannot say which visible mode it came from; the file can.
        // Done here, not at login: the login's own mode packet would overwrite it.
        if (EditorMenusModeState.mode() == EditorMenusMode.OFF) {
            EditorPrefs.parse(ClientDisplayConfig.getEditorSettings()).menusBack()
                .ifPresent(EditorMenusModeState::rememberVisible);
        }
        acked = true;
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        if (!acked || ++ticks % CHECK_TICKS != 0) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return;
        boolean welcomeDismissed = EditorTypeMenuRenderer.helpPanelDismissed();
        boolean welcomeChanged = welcomeDismissed != lastWelcomeDismissed;
        lastWelcomeDismissed = welcomeDismissed;

        String saved = ClientDisplayConfig.getEditorSettings();
        String next = record(EditorPrefs.parse(saved), mc.hasSingleplayerServer(),
            welcomeChanged, welcomeDismissed).format();
        if (!next.equals(saved)) ClientDisplayConfig.setEditorSettings(next);
    }

    /** {@code saved} brought up to date with the mirrors. */
    private static EditorPrefs record(EditorPrefs saved, boolean hosting,
                                      boolean welcomeChanged, boolean welcomeDismissed) {
        EditorMenusMode mode = EditorMenusModeState.mode();
        EditorPrefs out = saved.withMenus(mode).withMenusBack(EditorMenusModeState.lastVisible());
        if (welcomeChanged) out = out.withFlag(EditorPrefs.WELCOME, !welcomeDismissed);
        if (!hosting) return out;
        return out
            .withFlag(EditorPrefs.MIRROR, EditorQuickTogglesState.mirrorOn())
            .withFlag(EditorPrefs.FRAME, EditorQuickTogglesState.frameOn())
            .withFlag(EditorPrefs.WEIGHTED_PLACE, EditorQuickTogglesState.weightedPlaceOn())
            .withModeSettings(EditorModeSettingsState.settings());
    }
}
