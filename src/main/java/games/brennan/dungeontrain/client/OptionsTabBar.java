package games.brennan.dungeontrain.client;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.components.TabButton;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.components.tabs.TabNavigationBar;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;

import java.util.List;

/**
 * Lays out the Options screen's tab row so its last tab, Search, takes no room from the others: a magnifying
 * glass with the word beside it when the window has space to spare, the glass alone when it hasn't.
 */
@OnlyIn(Dist.CLIENT)
final class OptionsTabBar {

    private static final ResourceLocation ICON_FONT = ResourceLocation.fromNamespaceAndPath("dungeontrain", "settings_icons");
    private static final String GLASS = "\uE000";
    /** Vanilla's tab row: at most this wide, less a margin on both sides together. */
    private static final int MAX_WIDTH = 400;
    private static final int MARGINS = 28;
    /** The glass alone: the 8px glyph with air around it. */
    static final int ICON_TAB_W = 24;
    private static final int LABEL_PAD = 14;

    /** Every other tab's width, the last tab's, and whether it has room for its word. */
    record Widths(int tab, int last, boolean word) {}

    private OptionsTabBar() {}

    /**
     * @param others  how many tabs come before the last
     * @param labelled how wide the last tab is with its word
     */
    static Widths widths(int screenWidth, int others, int labelled) {
        int room = screenWidth - MARGINS;
        // What vanilla gives each of them without the Search tab.
        int usual = even((Math.min(MAX_WIDTH, screenWidth) - MARGINS) / others);
        if (usual * others + labelled <= room) return new Widths(usual, labelled, true);
        if (usual * others + ICON_TAB_W <= room) return new Widths(usual, ICON_TAB_W, false);
        return new Widths(even((room - ICON_TAB_W) / others), ICON_TAB_W, false);
    }

    private static int even(int width) {
        return width - width % 2;
    }

    /** Run after {@link TabNavigationBar#arrangeElements}, which makes every tab as wide as the next. */
    static void arrange(TabNavigationBar bar, Font font, int screenWidth, Component search) {
        List<TabButton> buttons = bar.children().stream().map(TabButton.class::cast).toList();
        Component glass = Component.literal(GLASS).withStyle(Style.EMPTY.withFont(ICON_FONT));
        Component labelled = Component.empty().append(glass).append(" ").append(search);
        int others = buttons.size() - 1;
        Widths widths = widths(screenWidth, others, even(font.width(labelled) + LABEL_PAD));
        int x = even((screenWidth - widths.tab() * others - widths.last()) / 2);
        for (TabButton button : buttons.subList(0, others)) {
            button.setWidth(widths.tab());
            button.setX(x);
            x += widths.tab();
        }
        // The narrator reads the tab's own title, not this message, so it says "Search" either way.
        TabButton last = buttons.get(others);
        last.setMessage(widths.word() ? labelled : glass);
        last.setTooltip(widths.word() ? null : Tooltip.create(search));
        last.setWidth(widths.last());
        last.setX(x);
    }
}
