package games.brennan.dungeontrain.client;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.client.analytics.UiAnalytics;
import games.brennan.dungeontrain.client.links.OfficialLinks;
import games.brennan.dungeontrain.client.perks.draw.DarkTintedButton;
import games.brennan.dungeontrain.client.menu.PatreonIconButton;
import games.brennan.dungeontrain.client.support.PaymentConfirmScreen;
import games.brennan.dungeontrain.client.support.PaymentLinks;
import games.brennan.dungeontrain.client.support.ContributeScreen;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.ConfirmLinkScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.network.chat.Component;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ScreenEvent;
import org.slf4j.Logger;

import java.net.URI;

/**
 * Replaces the vanilla <b>Minecraft Realms</b> button on the title screen with
 * a row split between a <b>Support the Mod</b> button (opening {@link
 * ContributeScreen}) and a compact <b>Patreon</b> icon button — together filling
 * the exact bounds the Realms button occupied.
 *
 * <p>Realms is a paid first-party service irrelevant to a modded single-player
 * experience, so its slot is the natural home for the support call-to-action.
 * The Realms button is located by matching its label
 * ({@code Component.translatable("menu.online")}), removed via
 * {@link ScreenEvent.Init#removeListener}, and the two replacements are added in
 * its place. The Patreon icon opens through {@link PaymentConfirmScreen} (a
 * provider-named confirm with no URL); vanilla's {@link ConfirmLinkScreen} remains
 * only as the fallback for a target that screen does not recognise.</p>
 *
 * <p>Independent of {@link TitleScreenLayoutHandler} (which reshuffles the
 * Mods/Options/Quit row and never touches Realms). If the Realms button can't be
 * found (Realms disabled, or another mod already rewrote the menu) this logs a
 * warning and leaves the menu untouched rather than inventing a slot.</p>
 *
 * <p>On Chinese-locale clients the Patreon icon is dropped entirely — see
 * {@link PaymentLinks}. That decision needs the relay's {@code payment_cn} value,
 * which arrives one HTTP round trip after this screen is first built, so
 * {@code OfficialLinksFetcher} rebuilds the title screen once when the answer lands
 * rather than leaving a Chinese player looking at a dead Patreon shortcut.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID, value = Dist.CLIENT)
public final class TitleScreenSupportButton {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** The vanilla Realms button label — "Minecraft Realms". */
    private static final Component REALMS_KEY = Component.translatable("menu.online");
    private static final Component SUPPORT_LABEL = Component.translatable("gui.dungeontrain.support.button");
    private static final Component PATREON_NARRATION = Component.translatable("gui.dungeontrain.support.patreon_icon");
    private static final Component PATREON_TOOLTIP = Component.translatable("gui.dungeontrain.support.patreon_icon.tooltip");

    private static final int GAP = 4;

    private TitleScreenSupportButton() {}

    @SubscribeEvent
    public static void onScreenInitPost(ScreenEvent.Init.Post event) {
        if (!(event.getScreen() instanceof TitleScreen titleScreen)) {
            return;
        }

        Button realms = findButton(event, REALMS_KEY);
        if (realms == null) {
            LOGGER.warn("TitleScreenSupportButton: could not locate the Realms button; skipping support/patreon buttons.");
            return;
        }

        int x = realms.getX();
        int y = realms.getY();
        int w = realms.getWidth();
        int h = realms.getHeight();
        event.removeListener(realms);

        // Split the Realms slot: Support the Mod fills the row, a square Patreon
        // icon (row-height) sits at the right — together exactly the old bounds.
        // Where Patreon is unreachable (see PaymentLinks) the icon would be a dead
        // shortcut, so it is dropped and Support takes the whole slot; the China
        // payment route lives one click deeper, on the Support screen itself.
        boolean showPatreon = !PaymentLinks.useChinaPayment();
        int iconW = h;
        int supportW = showPatreon ? w - iconW - GAP : w;

        event.addListener(ContributeScreen.withSupportTooltip(new DarkTintedButton(x, y, supportW, h, SUPPORT_LABEL, b -> {
            // The headline funnel metric: how many players tap "Support the Mod" at all.
            UiAnalytics.click(UiAnalytics.SURFACE_TITLE_SCREEN, UiAnalytics.TARGET_SUPPORT);
            Minecraft.getInstance().setScreen(new ContributeScreen(titleScreen));
        })));

        if (showPatreon) {
            PatreonIconButton patreon = new PatreonIconButton(x + supportW + GAP, y, iconW,
                    PATREON_NARRATION, b -> openPatreon(titleScreen));
            patreon.setTooltip(Tooltip.create(PATREON_TOOLTIP));
            event.addListener(patreon);
        }

        LOGGER.info("TitleScreenSupportButton: replaced Realms button with Support{}.",
                showPatreon ? " + Patreon" : " (Patreon icon hidden)");
    }

    private static void openPatreon(Screen parent) {
        UiAnalytics.click(UiAnalytics.SURFACE_TITLE_SCREEN, UiAnalytics.TARGET_PATREON);
        // Read at click time so a relay-served rotation still applies after the menu was built.
        String patreonUrl = OfficialLinks.patreon();
        if (PaymentConfirmScreen.tryOpen(parent, UiAnalytics.SURFACE_TITLE_SCREEN, UiAnalytics.TARGET_PATREON, patreonUrl)) return;
        Minecraft.getInstance().setScreen(new ConfirmLinkScreen(yes -> {
            UiAnalytics.confirm(UiAnalytics.SURFACE_TITLE_SCREEN, UiAnalytics.TARGET_PATREON, yes);
            if (yes) {
                Util.getPlatform().openUri(URI.create(patreonUrl));
            }
            Minecraft.getInstance().setScreen(parent);
        }, patreonUrl, true));
    }

    private static Button findButton(ScreenEvent.Init.Post event, Component message) {
        for (GuiEventListener listener : event.getListenersList()) {
            if (listener instanceof Button button && message.equals(button.getMessage())) {
                return button;
            }
        }
        return null;
    }
}
