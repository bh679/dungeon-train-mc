package games.brennan.dungeontrain.client.perks;

import games.brennan.dungeontrain.perks.effects.trader.PersuadeEnemy;
import games.brennan.dungeontrain.perks.effects.warlock.WarlockPerks;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;

import java.util.Map;

/**
 * A perk's second screen: more about the perk than its card has room for, shown in the card's place
 * ({@link PerkPaneHost}). Add one by writing it and listing it in {@link #of}.
 */
interface PerkPane {

    /** The space a screen draws in: between {@code x} and {@code right}, below {@code top}, with Back starting at {@code backX}. */
    record Area(int x, int right, int top, int backX) {}

    /** The word on the card's button. */
    Component label();

    /** The button's picture, {@code size} square; it may change with {@code nowMs}. */
    void icon(GuiGraphics g, int x, int y, int size, long nowMs, int a);

    /** The screen, all but its Back button. {@code points} are the perk's, 0 before any. */
    void render(GuiGraphics g, Font font, String name, int colour, Area area, int points, int a, double mx, double my);

    /** Whether the card's icon chip always shows all its icons, each with {@link #iconDetails} when pointed at. */
    default boolean detailsIcons() {
        return false;
    }

    /** The details of the card's icon {@code index} ({@code PerkStats#icons}), in a box over {@code cx} ending at {@code bottom}. */
    default void iconDetails(GuiGraphics g, Font font, int index, int points, int cx, int bottom, int screenW, int a) {}

    /** The perk's second screen, or null when it has none. */
    static PerkPane of(String perkId) {
        return Panes.BY_PERK.get(perkId);
    }

    final class Panes {
        private static final Map<String, PerkPane> BY_PERK = Map.of(
            PersuadeEnemy.ID, new PersuadeGiftsPane(),
            WarlockPerks.THROWABLES, new ThrowablesPane());

        private Panes() {}
    }
}
