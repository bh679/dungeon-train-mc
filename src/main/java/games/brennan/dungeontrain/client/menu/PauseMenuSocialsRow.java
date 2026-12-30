package games.brennan.dungeontrain.client.menu;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.client.analytics.UiAnalytics;
import games.brennan.dungeontrain.client.links.OfficialLinks;
import games.brennan.dungeontrain.client.links.SocialLinks;
import games.brennan.dungeontrain.client.links.SocialLinks.Social;
import games.brennan.dungeontrain.compat.ReplayModRecordingProbe;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.ConfirmLinkScreen;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ScreenEvent;
import org.slf4j.Logger;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;

/**
 * A row of Dungeon Train's social accounts under the pause menu's last button: YouTube, TikTok,
 * Instagram, X, Facebook, Threads, Bluesky, Twitch and Kick ({@link SocialLinks}). Each opens its
 * profile through vanilla's confirm-link screen and comes back here; hovering names the account,
 * e.g. "TikTok @dungeontrain". The row starts hidden; the cycling Socials icon beside Discord
 * ({@link SocialsToggleButton}, placed by {@link PauseMenuIconRow}) shows and hides it, and the
 * choice holds for the rest of the session.
 *
 * <p>Runs at {@link EventPriority#LOWEST} so every other pause-menu handler has already placed its
 * rows (Perks, My Builds, Abandon, the Shift pair, the multiplayer layout), and anchors on whatever
 * button ends the menu column. Builder worlds keep their own pause menu untouched. On a window too
 * short to fit the row under the menu, it is left out rather than drawn off-screen.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID, value = Dist.CLIENT)
public final class PauseMenuSocialsRow {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** Space between the menu's last button and the row. */
    private static final int TOP_GAP = 8;
    /** Space between two icons. */
    private static final int GAP = 3;
    /** Icon size: the pause menu's buttons are 20 tall, and the icon strip's icons 18. */
    private static final int SIZE = 18;
    /** Half the vanilla pause menu's 204-wide column, plus a little slack. */
    private static final int COLUMN_HALF = 110;
    /** The row Replay Mod adds while recording: a 20-tall button and the 4 above it. */
    private static final int REPLAY_ROW_HEIGHT = 24;
    /** Narrower widgets than this (icons) don't count as a menu row. */
    private static final int MIN_ROW_WIDTH = 40;

    private static boolean loggedTooShort;
    /** Whether the row is showing; flipped by the Socials icon, kept for the session. */
    private static boolean shown;

    private PauseMenuSocialsRow() {}

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onScreenInitPost(ScreenEvent.Init.Post event) {
        if (!(event.getScreen() instanceof PauseScreen pauseScreen)) {
            return;
        }
        if (!pauseScreen.showsPauseMenu()
                || games.brennan.dungeontrain.client.builder.BuilderPauseMenuHandler.handles(pauseScreen)) {
            return;
        }
        int bottom = menuBottom(event, pauseScreen.width / 2);
        if (bottom < 0) {
            return;
        }
        // Replay Mod's Pause / Stop Recording row sits under the last button and is not a vanilla
        // widget, so menuBottom cannot see it.
        int replayRow = ReplayModRecordingProbe.isRecordingLocally() ? REPLAY_ROW_HEIGHT : 0;
        int y = bottom + replayRow + TOP_GAP;
        if (y + SIZE > pauseScreen.height - 2) {
            if (!loggedTooShort) {
                loggedTooShort = true;
                LOGGER.info("PauseMenuSocials: window too short for the socials row; leaving it out.");
            }
            removeIcons(event);
            return;
        }
        OfficialLinks.ensureFetched();

        List<SocialIconButton> icons = existingIcons(event);
        if (icons.isEmpty()) {
            for (Social social : SocialLinks.ALL) {
                Component label = Component.literal(social.label());
                SocialIconButton icon = new SocialIconButton(social, SIZE, label, b -> open(pauseScreen, social));
                icon.setTooltip(Tooltip.create(label));
                icon.visible = shown;
                event.addListener(icon);
                icons.add(icon);
            }
        }
        int rowW = icons.size() * SIZE + (icons.size() - 1) * GAP;
        int x = (pauseScreen.width - rowW) / 2;
        for (SocialIconButton icon : icons) {
            icon.setX(x);
            icon.setY(y);
            x += SIZE + GAP;
        }
    }

    /**
     * The lower edge of the menu column's last row, or -1 if there is none: every widget at least a
     * button wide centred near the middle of the screen, hidden ones included (the Shift pair is
     * hidden until Shift is held, and shares Abandon's slot).
     */
    private static int menuBottom(ScreenEvent.Init.Post event, int centreX) {
        int bottom = -1;
        for (GuiEventListener listener : event.getListenersList()) {
            if (listener instanceof AbstractWidget w && !(w instanceof SocialIconButton)
                    && w.getWidth() >= MIN_ROW_WIDTH
                    && Math.abs(w.getX() + w.getWidth() / 2 - centreX) <= COLUMN_HALF) {
                bottom = Math.max(bottom, w.getY() + w.getHeight());
            }
        }
        return bottom;
    }

    /** Icons a previous pass placed (Init.Post fires again on every window resize). */
    private static List<SocialIconButton> existingIcons(ScreenEvent.Init.Post event) {
        List<SocialIconButton> found = new ArrayList<>();
        for (GuiEventListener listener : event.getListenersList()) {
            if (listener instanceof SocialIconButton icon) {
                found.add(icon);
            }
        }
        return found;
    }

    private static void removeIcons(ScreenEvent.Init.Post event) {
        for (SocialIconButton icon : existingIcons(event)) {
            event.removeListener(icon);
        }
    }

    /**
     * Show or hide the row on {@code screen} (the Socials icon's click). The icons are always there,
     * hidden or not, so this only flips their visibility.
     */
    public static void toggle(Screen screen) {
        shown = !shown;
        UiAnalytics.click(UiAnalytics.SURFACE_PAUSE_MENU, shown ? UiAnalytics.TARGET_SOCIALS_SHOW
                : UiAnalytics.TARGET_SOCIALS_HIDE);
        for (GuiEventListener listener : screen.children()) {
            if (listener instanceof SocialIconButton icon) {
                icon.visible = shown;
            }
        }
    }

    /** Open the profile through the vanilla confirm screen, returning to the pause menu. */
    private static void open(Screen parent, Social social) {
        UiAnalytics.click(UiAnalytics.SURFACE_PAUSE_MENU, social.id());
        // Read at click time so a relay-served change still applies after the menu was built.
        String url = social.url();
        Minecraft.getInstance().setScreen(new ConfirmLinkScreen(yes -> {
            UiAnalytics.confirm(UiAnalytics.SURFACE_PAUSE_MENU, social.id(), yes);
            if (yes) {
                Util.getPlatform().openUri(URI.create(url));
            }
            Minecraft.getInstance().setScreen(parent);
        }, url, true));
    }
}
