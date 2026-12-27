package games.brennan.dungeontrain.client;

import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.OptionInstance;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.ContainerObjectSelectionList;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.narration.NarratableEntry;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ItemLike;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * The settings list behind every tab of {@link DungeonTrainClientOptionsScreen}: one setting per line,
 * read left to right as <b>icon · name · one-line hint · control</b>.
 *
 * <p>It replaces vanilla's {@code OptionsList}, whose rows are 150px buttons that have to carry the
 * setting's whole meaning in their own label ("Book Author Chat: OFF") — two across, ten to a tab, and
 * nothing to tell a toggle from a page you open. Here the name and a short grey hint are plain text on
 * the left, so the control on the right can show only its value ({@code ON}, {@code Adult},
 * {@code 80%}, {@code Open}) and the eye can run down one column of values. The long explanation that
 * used to be the button's tooltip is now the whole row's tooltip.</p>
 *
 * <p>The control is still the vanilla widget it always was — a {@code CycleButton} built with
 * {@code displayOnlyValue()}, an {@code OptionInstance} slider with a value-only label, a
 * {@code Button} — and it is the entry's only child, so clicks, keyboard focus, Ctrl+Tab and narration
 * all go through vanilla unchanged. Rows that are not a setting (a caption, a tip line, the account's
 * "checking…" state) go in as a {@link #addWidget full-width widget}, exactly as before.</p>
 */
@OnlyIn(Dist.CLIENT)
public final class SettingsRowList extends ContainerObjectSelectionList<SettingsRowList.Entry> {

    /** A full content row — vanilla's own options-list width. */
    public static final int ROW_W = 310;
    /** One line: two 9px text lines with a little air, and room for a 20px control. */
    public static final int ROW_H = 24;
    /** The value-only control at the right end of a setting row. */
    public static final int CONTROL_W = 100;
    public static final int CONTROL_H = 20;
    /** Air between the controls of a several-control row. */
    public static final int CONTROLS_GAP = 2;

    static final int ICON = 16;
    static final int ICON_GAP = 6;
    /** Air between the hint's end and the control. */
    static final int TEXT_GAP = 6;
    static final int NAME_COLOR = 0xFFFFFFFF;
    /** Same grey {@code PerformanceTipRow} dims a tip that does not apply. */
    static final int HINT_COLOR = 0xFF9A9A9A;
    /** The typed words in a search result. */
    private static final int MATCH_COLOR = 0xFFFF55;
    private static final String ELLIPSIS = "…";
    /** A row a chat link pointed at: solid for {@link #HIGHLIGHT_HOLD_MS}, then fading out by {@link #HIGHLIGHT_MS}. */
    static final long HIGHLIGHT_HOLD_MS = 1000;
    static final long HIGHLIGHT_MS = 3000;
    private static final int HIGHLIGHT_RGB = 0xFFAA00;
    private static final int HIGHLIGHT_FILL_ALPHA = 0x38;
    /** How far the highlight reaches past the row's content, so it does not touch the icon or control. */
    private static final int HIGHLIGHT_PAD = 2;

    private final Font font;
    /** Counts this list's frames, so a tall widget's lines draw it once per frame ({@link TallWidgetEntry}). */
    private long frame;
    @Nullable private Entry highlighted;
    private long highlightStartMs;

    public SettingsRowList(Minecraft minecraft, int width, int height, int y) {
        super(minecraft, width, height, y, ROW_H);
        this.font = minecraft.font;
    }

    /** A setting: its icon, name, hint and value-only control, with the long explanation as the row's tooltip. */
    public Entry addSetting(Icon icon, Component name, Component hint, AbstractWidget control,
                            @Nullable Component tooltip) {
        Entry entry = new SettingEntry(icon, name, hint, List.of(control), true, tooltip);
        addEntry(entry);
        return entry;
    }

    /**
     * A setting row with several controls at its right end, each keeping its own width, laid left to right
     * in {@code controls} order with {@link #CONTROLS_GAP} between them.
     */
    public Entry addSetting(Icon icon, Component name, Component hint, List<? extends AbstractWidget> controls,
                            @Nullable Component tooltip) {
        Entry entry = new SettingEntry(icon, name, hint, List.copyOf(controls), false, tooltip);
        addEntry(entry);
        return entry;
    }

    /** A row that lays itself out, like the Socials section's platforms. */
    public void addRow(Entry entry) {
        addEntry(entry);
    }

    /** A row another list holds, drawn and used here too, with the typed {@code words} picked out in its name and hint. */
    public void addShared(Entry entry, List<String> words) {
        addEntry(new SharedEntry(entry, words));
    }

    /** {@code text} with the typed {@code words} in the match colour. */
    static Component marked(String text, List<String> words) {
        MutableComponent out = Component.empty();
        for (SettingsSearch.Piece piece : SettingsSearch.pieces(text, words)) {
            out.append(piece.match() ? Component.literal(piece.text()).withColor(MATCH_COLOR) : Component.literal(piece.text()));
        }
        return out;
    }

    /** Change the hint of a setting row, e.g. one that sums up switches elsewhere. */
    public void setHint(Entry entry, Component hint) {
        if (entry instanceof SettingEntry setting) setting.hint = hint;
    }

    /** A row that is not a setting — a caption or a tip line — drawn at the full row width. */
    public void addWidget(AbstractWidget widget) {
        addEntry(new WidgetEntry(widget));
    }

    /**
     * A widget {@code lines} rows tall — the Stream tab's preview — added as that many entries, since every
     * entry here is one row high. The first of them on screen draws the widget at the group's top, so it
     * scrolls with the list and the list clips it; each forwards clicks to it.
     */
    public void addTallWidget(AbstractWidget widget, int lines) {
        TallGroup group = new TallGroup(widget, lines);
        for (int i = 0; i < lines; i++) {
            addEntry(new TallWidgetEntry(group, i));
        }
    }

    @Override
    public void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        this.frame++;
        super.renderWidget(g, mouseX, mouseY, partialTick);
    }

    /** Drop every row — for a list refilled in place, like a search result. */
    public void clear() {
        clearEntries();
    }

    /** The rows from {@code from} on that {@link #addShared} can show elsewhere: all but a tall widget's lines. */
    List<Entry> shareable(int from) {
        return children().subList(from, rowCount()).stream().filter(e -> !(e instanceof TallWidgetEntry)).toList();
    }

    /** How many rows are in the list — the Stream tab sizes itself by it to leave room for the preview. */
    public int rowCount() {
        return children().size();
    }

    /** Commit any slider still holding an unapplied drag — what {@code OptionsList} does when its screen closes. */
    public void applyUnsavedChanges() {
        for (Entry entry : children()) {
            if (entry instanceof SettingEntry setting
                    && setting.control instanceof OptionInstance.OptionInstanceSliderButton<?> slider) {
                slider.applyUnsavedValue();
            }
        }
    }

    /**
     * Centre {@code entry} and highlight it, timed from {@code startMs} so a rebuilt list carries on
     * the fade rather than starting it again. The list must already have its final size.
     */
    public void focus(Entry entry, long startMs) {
        centerScrollOn(entry);
        this.highlighted = entry;
        this.highlightStartMs = startMs;
    }

    /** The highlight's strength {@code elapsedMs} after it started: 1 while held, falling to 0 at the end. */
    static float highlightStrength(long elapsedMs) {
        if (elapsedMs < 0 || elapsedMs >= HIGHLIGHT_MS) return 0f;
        if (elapsedMs <= HIGHLIGHT_HOLD_MS) return 1f;
        return (HIGHLIGHT_MS - elapsedMs) / (float) (HIGHLIGHT_MS - HIGHLIGHT_HOLD_MS);
    }

    @Override
    protected void renderItem(GuiGraphics g, int mouseX, int mouseY, float partialTick, int index,
                              int left, int top, int width, int height) {
        if (getEntry(index) == this.highlighted) {
            drawHighlight(g, left, top, width, height);
        }
        super.renderItem(g, mouseX, mouseY, partialTick, index, left, top, width, height);
    }

    private void drawHighlight(GuiGraphics g, int left, int top, int width, int height) {
        float strength = highlightStrength(Util.getMillis() - this.highlightStartMs);
        if (strength <= 0f) return;
        int x = left - HIGHLIGHT_PAD;
        int y = top - HIGHLIGHT_PAD;
        int w = width + 2 * HIGHLIGHT_PAD;
        int h = height + 2 * HIGHLIGHT_PAD;
        g.fill(x, y, x + w, y + h, (Math.round(HIGHLIGHT_FILL_ALPHA * strength) << 24) | HIGHLIGHT_RGB);
        g.renderOutline(x, y, w, h, (Math.round(0xFF * strength) << 24) | HIGHLIGHT_RGB);
    }

    @Override
    public int getRowWidth() {
        return ROW_W;
    }

    @Override
    protected int getScrollbarPosition() {
        // Where OptionsList puts it: just outside the 310px row, not at the window's edge.
        return super.getScrollbarPosition() + 32;
    }

    // ------------------------------------------------------------------
    // Icons
    // ------------------------------------------------------------------

    /** What sits at the left end of a setting row: an item drawn by the item renderer, or a GUI sprite. */
    public interface Icon {
        void draw(GuiGraphics g, int x, int y);

        static Icon item(ItemLike item) {
            return new ItemIcon(new ItemStack(item));
        }

        /** A sprite of {@code size} px a side, centred in the 16px icon box. */
        static Icon sprite(ResourceLocation sprite, int size) {
            return new SpriteIcon(sprite, size);
        }
    }

    private record ItemIcon(ItemStack stack) implements Icon {
        @Override
        public void draw(GuiGraphics g, int x, int y) {
            g.renderItem(stack, x, y);
        }
    }

    private record SpriteIcon(ResourceLocation sprite, int size) implements Icon {
        @Override
        public void draw(GuiGraphics g, int x, int y) {
            int inset = (ICON - size) / 2;
            g.blitSprite(sprite, x + inset, y + inset, size, size);
        }
    }

    // ------------------------------------------------------------------
    // Entries
    // ------------------------------------------------------------------

    /**
     * {@code text} on one line, cut with an ellipsis when it would not fit — a hint that outgrows
     * its room in some locale reads as cut, and the tooltip (the hint itself, for a row with no
     * explanation of its own) carries the whole of it.
     */
    static FormattedCharSequence oneLine(Font font, Component text, int width) {
        if (font.width(text) <= width) {
            return text.getVisualOrderText();
        }
        return cut(font, text.getString(), width).withStyle(text.getStyle()).getVisualOrderText();
    }

    private static MutableComponent cut(Font font, String plain, int width) {
        return Component.literal(font.plainSubstrByWidth(plain, width - font.width(ELLIPSIS)).stripTrailing() + ELLIPSIS);
    }

    /** {@link #oneLine}, with the typed {@code words} picked out; no words, no change. */
    private static FormattedCharSequence oneLine(Font font, Component text, int width, List<String> words) {
        if (words.isEmpty()) return oneLine(font, text, width);
        String plain = text.getString();
        String line = font.width(text) <= width ? plain : cut(font, plain, width).getString();
        return marked(line, words).copy().withStyle(text.getStyle()).getVisualOrderText();
    }

    public abstract static class Entry extends ContainerObjectSelectionList.Entry<Entry> {

        /** The words on this line, for the Search tab; empty when it shows none of its own. */
        String searchText() {
            return "";
        }

        /** {@link #render} as a search result: the typed {@code words} picked out, where the row can. */
        void renderFound(GuiGraphics g, int index, int top, int left, int width, int height,
                         int mouseX, int mouseY, boolean hovered, float partialTick, List<String> words) {
            render(g, index, top, left, width, height, mouseX, mouseY, hovered, partialTick);
        }
    }

    /** Another list's row, on this list as well: same widgets, so both always show the same value. */
    private static final class SharedEntry extends Entry {

        private final Entry shared;
        private final List<String> words;

        SharedEntry(Entry shared, List<String> words) {
            this.shared = shared;
            this.words = words;
        }

        @Override
        public void render(GuiGraphics g, int index, int top, int left, int width, int height,
                           int mouseX, int mouseY, boolean hovered, float partialTick) {
            shared.renderFound(g, index, top, left, width, height, mouseX, mouseY, hovered, partialTick, words);
        }

        @Override
        public List<? extends GuiEventListener> children() {
            return shared.children();
        }

        @Override
        public List<? extends NarratableEntry> narratables() {
            return shared.narratables();
        }
    }

    private final class SettingEntry extends Entry {

        private final Icon icon;
        private final Component name;
        private Component hint;
        /** The first control: what {@link #applyUnsavedChanges} looks at. */
        private final AbstractWidget control;
        private final List<AbstractWidget> controls;

        @Nullable private final Tooltip tooltip;

        SettingEntry(Icon icon, Component name, Component hint, List<AbstractWidget> controls, boolean sized,
                     @Nullable Component tooltip) {
            this.icon = icon;
            this.name = name;
            this.hint = hint;
            this.controls = controls;
            this.control = controls.get(0);
            // No explanation of its own → the hint is the tooltip, so a hint cut with "…" can still be read whole.
            Component shown = tooltip != null ? tooltip : hint;
            this.tooltip = shown.getString().isBlank() ? null : Tooltip.create(shown);
            for (AbstractWidget c : controls) {
                if (sized) c.setWidth(CONTROL_W);
                c.setHeight(CONTROL_H);
            }
        }

        @Override
        public void render(GuiGraphics g, int index, int top, int left, int width, int height,
                           int mouseX, int mouseY, boolean hovered, float partialTick) {
            renderFound(g, index, top, left, width, height, mouseX, mouseY, hovered, partialTick, List.of());
        }

        @Override
        String searchText() {
            return name.getString() + "\n" + hint.getString();
        }

        @Override
        void renderFound(GuiGraphics g, int index, int top, int left, int width, int height,
                         int mouseX, int mouseY, boolean hovered, float partialTick, List<String> words) {
            int x = left + width;
            for (int i = controls.size() - 1; i >= 0; i--) {
                AbstractWidget c = controls.get(i);
                x -= c.getWidth();
                c.setX(x);
                c.setY(top + (height - CONTROL_H) / 2);
                x -= CONTROLS_GAP;
            }
            int controlsX = controls.get(0).getX();

            icon.draw(g, left, top + (height - ICON) / 2);

            int textX = left + ICON + ICON_GAP;
            int textW = controlsX - TEXT_GAP - textX;
            // Two 9px lines inside the 24px row: name at the top, hint under it.
            int nameY = top + (height - 2 * font.lineHeight - 1) / 2;
            g.drawString(font, oneLine(font, name, textW, words), textX, nameY, NAME_COLOR, true);
            g.drawString(font, oneLine(font, hint, textW, words), textX, nameY + font.lineHeight + 1, HINT_COLOR, false);

            for (AbstractWidget c : controls) c.render(g, mouseX, mouseY, partialTick);

            // The explanation that used to be the button's tooltip: shown for the whole row, so
            // hovering the name or the hint explains the setting too, not just hovering the control.
            if (tooltip != null && hovered && mouseX < controlsX) {
                Screen screen = Minecraft.getInstance().screen;
                if (screen != null) {
                    screen.setTooltipForNextRenderPass(tooltip.toCharSequence(Minecraft.getInstance()));
                }
            }
        }

        @Override
        public List<? extends GuiEventListener> children() {
            return controls;
        }

        @Override
        public List<? extends NarratableEntry> narratables() {
            return controls;
        }
    }

    /** One tall widget shared by its {@link TallWidgetEntry} lines; {@code drawnFrame} keeps it to one draw a frame. */
    private static final class TallGroup {
        final AbstractWidget widget;
        final int lines;
        long drawnFrame = -1;

        TallGroup(AbstractWidget widget, int lines) {
            this.widget = widget;
            this.lines = lines;
        }
    }

    /** A line of a tall widget places itself by its own list, so it can't be shared: {@link #shareable}. */
    private final class TallWidgetEntry extends Entry {

        private final TallGroup group;
        private final int line;

        TallWidgetEntry(TallGroup group, int line) {
            this.group = group;
            this.line = line;
        }

        @Override
        public void render(GuiGraphics g, int index, int top, int left, int width, int height,
                           int mouseX, int mouseY, boolean hovered, float partialTick) {
            if (group.drawnFrame == SettingsRowList.this.frame) return;
            group.drawnFrame = SettingsRowList.this.frame;
            AbstractWidget widget = group.widget;
            widget.setX(left);
            widget.setY(top - line * ROW_H);
            widget.setWidth(width);
            widget.setHeight(group.lines * ROW_H - 4);
            // A part scrolled under the header or footer must not answer the mouse.
            boolean inList = isMouseOver(mouseX, mouseY);
            widget.render(g, inList ? mouseX : -1, inList ? mouseY : -1, partialTick);
        }

        @Override
        public List<? extends GuiEventListener> children() {
            return List.of(group.widget);
        }

        @Override
        public List<? extends NarratableEntry> narratables() {
            return line == 0 ? List.of(group.widget) : List.of();
        }
    }

    private static final class WidgetEntry extends Entry {

        private final AbstractWidget widget;

        WidgetEntry(AbstractWidget widget) {
            this.widget = widget;
        }

        @Override
        String searchText() {
            return widget.getMessage().getString();
        }

        @Override
        public void render(GuiGraphics g, int index, int top, int left, int width, int height,
                           int mouseX, int mouseY, boolean hovered, float partialTick) {
            widget.setX(left);
            widget.setY(top + (height - widget.getHeight()) / 2);
            widget.setWidth(width);
            widget.render(g, mouseX, mouseY, partialTick);
        }

        @Override
        public List<? extends GuiEventListener> children() {
            return List.of(widget);
        }

        @Override
        public List<? extends NarratableEntry> narratables() {
            return List.of(widget);
        }
    }
}
