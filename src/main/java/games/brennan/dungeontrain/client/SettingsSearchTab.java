package games.brennan.dungeontrain.client;

import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.StringWidget;
import net.minecraft.client.gui.components.tabs.Tab;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.network.chat.Component;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;

import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/**
 * The Options screen's last tab: a box that searches every other tab ({@link SettingsSearch}) and, under it,
 * the settings found, each still working in place.
 *
 * <p>A result is not a copy: it draws the row the setting's own tab built ({@link SettingsRowList#addShared}),
 * so a value changed here is changed there. Only rows those tabs hold can be found, so whatever a player
 * is not shown (perks off, Kid mode) stays unfindable.</p>
 */
@OnlyIn(Dist.CLIENT)
final class SettingsSearchTab implements Tab {

    /** A row one of the tabs built: the line itself, and where its title leads. */
    record Found(ClientOptionsTab tab, ClientOptionsTab.Row row, SettingsRowList.Entry entry) {}

    static final String KEY = "gui.dungeontrain.options.search.";
    private static final int BOX_H = 20;
    private static final int PAD = 4;
    private static final int CLEAR_W = 20;
    private static final int MAX_LENGTH = 60;
    private static final int TITLE_COLOR = 0xFFFFD37A;

    private final Minecraft minecraft;
    private final EditBox box;
    private final Button clear;
    private final SettingsRowList list;
    private final List<SettingsSearch.Item<Found>> items;
    private final BiConsumer<ClientOptionsTab, ClientOptionsTab.Row> open;

    /**
     * @param box  the search box, kept by the screen so its text and cursor outlive a rebuild
     * @param open goes to a tab and shows one of its rows
     */
    SettingsSearchTab(Minecraft minecraft, int width, EditBox box, List<SettingsSearch.Item<Found>> items,
                      BiConsumer<ClientOptionsTab, ClientOptionsTab.Row> open) {
        this.minecraft = minecraft;
        this.box = box;
        this.items = List.copyOf(items);
        this.open = open;
        this.list = new SettingsRowList(minecraft, width, 0, 0);
        this.clear = Button.builder(Component.literal("✕"), b -> box.setValue(""))
                .size(CLEAR_W, BOX_H)
                .createNarration(name -> Component.translatable(KEY + "clear"))
                .build();
        box.setResponder(text -> refresh());
        refresh();
    }

    static EditBox newBox(Minecraft minecraft) {
        EditBox box = new EditBox(minecraft.font, 0, 0, SettingsRowList.ROW_W, BOX_H, Component.translatable(KEY + "box"));
        box.setMaxLength(MAX_LENGTH);
        box.setHint(Component.translatable(KEY + "box").withStyle(ChatFormatting.DARK_GRAY));
        return box;
    }

    /** Fill the list with what the box's words find now. */
    private void refresh() {
        List<String> words = SettingsSearch.words(box.getValue());
        clear.visible = !box.getValue().isEmpty();
        list.clear();
        list.setScrollAmount(0);
        List<SettingsSearch.Group<Found>> groups = SettingsSearch.find(items, words);
        if (groups.isEmpty()) {
            list.addWidget(new StringWidget(SettingsRowList.ROW_W, SettingsRowList.CONTROL_H,
                    Component.translatable(KEY + (words.isEmpty() ? "empty" : "none")).withStyle(ChatFormatting.GRAY), minecraft.font));
            return;
        }
        for (SettingsSearch.Group<Found> group : groups) {
            Found first = group.items().get(0).payload();
            list.addWidget(new Title(SettingsRowList.marked(group.title(), words), () -> open.accept(first.tab(), first.row())));
            for (SettingsSearch.Item<Found> item : group.items()) {
                list.addShared(item.payload().entry(), words);
            }
        }
    }

    double scroll() {
        return list.getScrollAmount();
    }

    void setScroll(double amount) {
        list.setScrollAmount(amount);
    }

    @Override
    public Component getTabTitle() {
        return Component.translatable(ClientOptionsTab.SEARCH.titleKey());
    }

    @Override
    public void visitChildren(Consumer<AbstractWidget> consumer) {
        consumer.accept(box);
        consumer.accept(clear);
        consumer.accept(list);
    }

    @Override
    public void doLayout(ScreenRectangle area) {
        int width = Math.min(SettingsRowList.ROW_W, area.width() - 2 * PAD);
        int left = area.left() + (area.width() - width) / 2;
        box.setPosition(left, area.top() + PAD);
        box.setWidth(width - CLEAR_W - PAD);
        clear.setPosition(left + width - CLEAR_W, area.top() + PAD);
        int listTop = area.top() + BOX_H + 2 * PAD;
        list.updateSizeAndPosition(area.width(), Math.max(0, area.bottom() - listTop), listTop);
    }

    /** "Stream > Microphone" over that section's results: click it to go there. */
    private final class Title extends AbstractButton {

        private final Runnable action;

        Title(Component text, Runnable action) {
            super(0, 0, SettingsRowList.ROW_W, SettingsRowList.CONTROL_H, text);
            this.action = action;
        }

        @Override
        public void onPress() {
            action.run();
        }

        @Override
        protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
            Component text = isHoveredOrFocused() ? getMessage().copy().withStyle(ChatFormatting.UNDERLINE) : getMessage();
            g.drawString(minecraft.font, SettingsRowList.oneLine(minecraft.font, text, width), getX(),
                    getY() + height - minecraft.font.lineHeight - 2, TITLE_COLOR, true);
        }

        @Override
        protected void updateWidgetNarration(NarrationElementOutput out) {
            defaultButtonNarrationText(out);
        }
    }
}
