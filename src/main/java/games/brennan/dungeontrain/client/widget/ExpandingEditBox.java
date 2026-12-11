package games.brennan.dungeontrain.client.widget;

import games.brennan.dungeontrain.mixin.client.EditBoxAccessor;
import net.minecraft.Util;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.WidgetSprites;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

import java.util.List;
import java.util.function.Consumer;

/**
 * A one-line text field that grows into a text box once what the player writes no longer fits on one line:
 * the bug report on the death screen and in {@code /bug} (Discord Presence's survey screen).
 *
 * <p>It stays an {@link EditBox}: typing, selection, clipboard, the max length and every
 * {@code instanceof EditBox} check elsewhere (focus, streaming, live chat) work unchanged. While the text
 * fits, vanilla draws it exactly as before. Once it wraps, this draws the wrapped lines, the caret and the
 * selection, and places the caret where a click lands; Up and Down move between lines. Text is wrapped,
 * never broken by Enter: Enter keeps meaning what it means on each screen, and the posts flatten newlines.</p>
 *
 * <p>Once the text is longer than the one-line field holds ({@link #setBaseWidth}), the box is
 * {@linkplain #isExpanded expanded}: it takes the whole height the screen allows ({@link #setMaxHeight}) and the
 * screen widens it to the room it has; past that height the lines scroll with the caret.
 * {@link #setOnLayoutChange} tells the screen when it expands, collapses or changes height.</p>
 */
public class ExpandingEditBox extends EditBox {

    private static final WidgetSprites SPRITES = new WidgetSprites(
        ResourceLocation.withDefaultNamespace("widget/text_field"),
        ResourceLocation.withDefaultNamespace("widget/text_field_highlighted"));
    /** Font line height. */
    static final int LINE_H = 9;
    /** Inner padding, as vanilla's bordered field. */
    static final int PAD = 4;
    private static final int CARET_COLOR = -3092272;
    private static final int HIGHLIGHT_COLOR = -16776961;
    /** The full-screen icon: a square of this size in the expanded box's top-right corner. */
    static final int ICON = 7;
    private static final int ICON_COLOR = 0xFFA0A0A0;
    private static final int ICON_HOVER_COLOR = 0xFFFFFFFF;

    private final Font font;
    private final int baseHeight;
    private int maxHeight;
    private int baseWidth;
    private boolean expanded;
    private List<TextWrap.Span> lines = List.of(new TextWrap.Span(0, 0));
    private String wrappedValue = "";
    private int wrappedWidth = -1;
    private int scroll;
    private long focusedAt = Util.getMillis();
    private @Nullable Consumer<String> responder;
    private @Nullable Runnable onLayoutChange;
    private @Nullable Runnable onFullscreen;
    private boolean alwaysExpanded;

    public ExpandingEditBox(Font font, int x, int y, int width, int height, Component message) {
        super(font, x, y, width, height, message);
        this.font = font;
        this.baseHeight = height;
        this.maxHeight = height;
        this.baseWidth = width;
        super.setResponder(this::onChanged);
    }

    // ---- layout ------------------------------------------------------------------------------------

    /** The screen's responder; ours runs first and re-wraps. */
    @Override
    public void setResponder(Consumer<String> responder) {
        this.responder = responder;
    }

    /** Called whenever the box expands, collapses or changes height, so the screen can place it. */
    public void setOnLayoutChange(@Nullable Runnable listener) {
        this.onLayoutChange = listener;
    }

    /**
     * What the expanded box's full-screen icon does ({@link BugNoteScreen}); null hides the icon (no full-screen
     * view here, e.g. the page is showing on a tribute TV, or this box is already the full-screen one).
     */
    public void setOnFullscreen(@Nullable Runnable action) {
        boolean shownBefore = onFullscreen != null;
        this.onFullscreen = action;
        if (shownBefore != (action != null)) relayout(true); // the icon's room changes the wrap
    }

    /** Always a text area, even empty: the full-screen editor's box. */
    public void setAlwaysExpanded(boolean always) {
        this.alwaysExpanded = always;
        relayout(true);
    }

    /** The one-line field's width: text wider than it holds expands the box. */
    public void setBaseWidth(int width) {
        if (width == baseWidth) return;
        this.baseWidth = width;
        relayout(false);
    }

    /** The height an expanded box takes (never below its one-line height). */
    public void setMaxHeight(int maxHeight) {
        int m = Math.max(baseHeight, maxHeight);
        if (m == this.maxHeight) return;
        this.maxHeight = m;
        relayout(true);
    }

    @Override
    public void setWidth(int width) {
        if (width == getWidth()) return;
        super.setWidth(width);
        relayout(false);
    }

    private void onChanged(String value) {
        relayout(false);
        if (responder != null) responder.accept(value);
    }

    /** Whether the box is a text area: the text no longer fits the one-line field. */
    public boolean isExpanded() {
        return expanded;
    }

    /** Whether text {@code textWidth} pixels wide overflows a one-line field {@code fieldWidth} wide. Pure. */
    static boolean overflows(int textWidth, int fieldWidth) {
        return textWidth > fieldWidth - 2 * PAD;
    }

    /** An expanded box's height: all of {@code max}, never below the one-line height. Pure. */
    static int heightFor(boolean expanded, int baseHeight, int max) {
        return expanded ? Math.max(baseHeight, max) : baseHeight;
    }

    private void relayout(boolean force) {
        String value = getValue();
        boolean exp = alwaysExpanded || overflows(font.width(value), baseWidth);
        int w = getInnerWidth() - (exp && onFullscreen != null ? ICON + PAD : 0);
        if (force || !value.equals(wrappedValue) || w != wrappedWidth) {
            lines = TextWrap.lines(font.getSplitter(), value, w);
            wrappedValue = value;
            wrappedWidth = w;
        }
        int h = heightFor(exp, baseHeight, maxHeight);
        if (h != getHeight() || exp != expanded) {
            expanded = exp;
            setHeight(h);
            if (onLayoutChange != null) onLayoutChange.run();
        }
    }

    private int visibleLines() {
        return Math.max(1, (getHeight() - 2 * PAD + 1) / LINE_H);
    }

    // ---- input -------------------------------------------------------------------------------------

    @Override
    public void setFocused(boolean focused) {
        super.setFocused(focused);
        if (focused) focusedAt = Util.getMillis();
    }

    @Override
    public void onClick(double mouseX, double mouseY) {
        relayout(false);
        if (!isExpanded()) {
            super.onClick(mouseX, mouseY);
            return;
        }
        if (overIcon(mouseX, mouseY)) {
            Runnable action = onFullscreen;
            if (action != null) action.run();
            return;
        }
        int row = Mth.clamp(scroll + (Mth.floor(mouseY) - getY() - PAD) / LINE_H, 0, lines.size() - 1);
        moveCursorTo(columnAt(lines.get(row), Mth.floor(mouseX) - getX() - PAD), Screen.hasShiftDown());
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        relayout(false);
        if (isExpanded() && isActive() && isFocused()
            && (keyCode == GLFW.GLFW_KEY_UP || keyCode == GLFW.GLFW_KEY_DOWN)) {
            int line = TextWrap.lineOf(lines, getCursorPosition());
            int target = line + (keyCode == GLFW.GLFW_KEY_UP ? -1 : 1);
            if (target >= 0 && target < lines.size()) {
                TextWrap.Span cur = lines.get(line);
                int x = font.width(getValue().substring(cur.begin(), getCursorPosition()));
                moveCursorTo(columnAt(lines.get(target), x), Screen.hasShiftDown());
                return true;
            }
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    /** Whether the point is on the full-screen icon (shown only when expanded with an action). */
    private boolean overIcon(double mouseX, double mouseY) {
        if (!isExpanded() || onFullscreen == null) return false;
        int x = iconX();
        int y = getY() + PAD;
        return mouseX >= x - 1 && mouseX < x + ICON + 1 && mouseY >= y - 1 && mouseY < y + ICON + 1;
    }

    private int iconX() {
        return getX() + getWidth() - PAD - ICON;
    }

    /** Four corner brackets: the usual "full screen" mark. */
    private void drawIcon(GuiGraphics g, int mouseX, int mouseY) {
        int c = overIcon(mouseX, mouseY) ? ICON_HOVER_COLOR : ICON_COLOR;
        int x = iconX();
        int y = getY() + PAD;
        int r = x + ICON;
        int b = y + ICON;
        int arm = 3;
        g.fill(x, y, x + arm, y + 1, c);       g.fill(x, y, x + 1, y + arm, c);
        g.fill(r - arm, y, r, y + 1, c);       g.fill(r - 1, y, r, y + arm, c);
        g.fill(x, b - 1, x + arm, b, c);       g.fill(x, b - arm, x + 1, b, c);
        g.fill(r - arm, b - 1, r, b, c);       g.fill(r - 1, b - arm, r, b, c);
    }

    /** The value index nearest pixel {@code x} on {@code span}. */
    private int columnAt(TextWrap.Span span, int x) {
        String text = getValue().substring(span.begin(), span.end());
        return span.begin() + font.plainSubstrByWidth(text, Math.max(0, x)).length();
    }

    // ---- drawing -----------------------------------------------------------------------------------

    @Override
    public void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        relayout(false);
        if (!isExpanded()) {
            super.renderWidget(g, mouseX, mouseY, partialTick);
            return;
        }
        if (!isVisible()) return;
        if (isBordered()) {
            g.blitSprite(SPRITES.get(isActive(), isFocused()), getX(), getY(), getWidth(), getHeight());
        }
        String value = getValue();
        int cursor = Mth.clamp(getCursorPosition(), 0, value.length());
        int anchor = Mth.clamp(((EditBoxAccessor) this).dungeontrain$highlightPos(), 0, value.length());
        int selFrom = Math.min(cursor, anchor);
        int selTo = Math.max(cursor, anchor);
        int caretLine = TextWrap.lineOf(lines, cursor);
        int visible = visibleLines();
        scroll = TextWrap.scrollFor(scroll, caretLine, visible, lines.size());

        int tx = getX() + PAD;
        int ty = getY() + PAD;
        int last = Math.min(lines.size(), scroll + visible);
        for (int i = scroll; i < last; i++) {
            TextWrap.Span span = lines.get(i);
            int ly = ty + (i - scroll) * LINE_H;
            String text = value.substring(span.begin(), span.end());
            g.drawString(font, text, tx, ly, DEFAULT_TEXT_COLOR, getTextShadow());
            int a = Math.max(selFrom, span.begin());
            int b = Math.min(selTo, span.end());
            if (a < b) {
                int x1 = tx + font.width(value.substring(span.begin(), a));
                int x2 = tx + font.width(value.substring(span.begin(), b));
                g.fill(RenderType.guiTextHighlight(), x1, ly - 1, x2, ly + LINE_H, HIGHLIGHT_COLOR);
            }
        }
        boolean blink = isFocused() && (Util.getMillis() - focusedAt) / 300L % 2L == 0L;
        if (blink && caretLine >= scroll && caretLine < last) {
            TextWrap.Span span = lines.get(caretLine);
            int cx = tx + font.width(value.substring(span.begin(), cursor));
            int cy = ty + (caretLine - scroll) * LINE_H;
            if (cursor < value.length()) {
                g.fill(RenderType.guiOverlay(), cx - 1, cy - 1, cx, cy + LINE_H + 1, CARET_COLOR);
            } else {
                g.drawString(font, "_", cx, cy, DEFAULT_TEXT_COLOR, getTextShadow());
            }
        }
        if (onFullscreen != null) drawIcon(g, mouseX, mouseY);
    }
}
