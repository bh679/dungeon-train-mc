package games.brennan.dungeontrain.client;

import games.brennan.discordpresence.client.NetworkConsentScreen;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.client.menu.PauseMenuActionButton;
import games.brennan.dungeontrain.client.menu.RelayReach;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/**
 * The title screen's way back online, beside "Play Offline": opens the internet consent card. Shown only
 * while the player's own internet answer is no, since the card cannot mend a dead network or server.
 *
 * <p>The card opened from here can be backed out of with nothing saved, unlike the one at game start.</p>
 */
final class GoOnlineButton extends PauseMenuActionButton {

    private static final Component LABEL = Component.translatable("gui.dungeontrain.go_online");
    /** The card's own title, so the hover names what the press opens. */
    private static final Component TOOLTIP = Component.translatable("discordpresence.consent.title");

    /** What the New World button keeps before this one gives way: room for "Reboard Offline". */
    static final int NEW_WORLD_MIN_W = 88;
    /** This button's narrowest. A longer word scrolls inside it. */
    static final int MIN_W = 60;

    GoOnlineButton(int x, int y, int w, int h, Screen titleScreen) {
        super(x, y, w, h, LABEL, NewWorldLook.GREEN[0], NewWorldLook.GREEN[1], NewWorldLook.GREEN[2], false,
                b -> openConsentCard(titleScreen));
        setTooltip(Tooltip.create(TOOLTIP));
    }

    private static void openConsentCard(Screen titleScreen) {
        DungeonTrain.markConsentCardReopened();
        Minecraft.getInstance().setScreen(
                new NetworkConsentScreen(titleScreen, DungeonTrain::clearConsentCardReopened));
    }

    /** Whether the button is offered for a connection state. Pure. */
    static boolean offeredFor(RelayReach.State state) {
        return state == RelayReach.State.INTERNET_OFF;
    }

    /** This button's share of a {@code span} it splits with New World across {@code gap}: half, or less when tight. Pure. */
    static int widthIn(int span, int gap) {
        int free = span - gap;
        return Math.max(MIN_W, Math.min(free / 2, free - NEW_WORLD_MIN_W));
    }
}
