package games.brennan.dungeontrain.client.localization.edit;

import games.brennan.dungeontrain.client.ui.ListScrollbar;

import net.minecraft.client.gui.ComponentPath;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.narration.NarratedElementType;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.navigation.FocusNavigationEvent;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.network.chat.Style;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Mth;

import java.util.List;

/**
 * The English a translator is working from, and the reviewer's reply about it, in a block that
 * scrolls.
 *
 * <p>{@link TranslationEditScreen} used to draw both by hand and cut them off at six lines and
 * four — which meant the longest strings in the mod, the book variants, could not be read at all
 * by the person being asked to translate them. Nothing is dropped now: the block grows to fit
 * (see {@link TranslationSourceLayout}) and scrolls past that.</p>
 *
 * <p>Same hand-rolled scrolling shape as {@link TranslationSubmissionList} and
 * {@link TranslationListWidget}, sharing their {@link ListScrollbar}. Read-only, so it takes no
 * keyboard focus — Tab from this screen belongs to the edit box, which is why the player opened
 * it.</p>
 */
public final class TranslationSourcePane extends AbstractWidget {

    private static final int GAP = 4;
    private static final int SCROLLBAR_W = ListScrollbar.WIDTH;
    private static final int SOURCE_COLOUR = 0xFFFFFFFF;
    /** The reviewer's reply — the explorer's own note colour, and the list widget's ● tag. */
    private static final int REPLY_COLOUR = 0xFFE8A33D;
    /** An earlier translator's note on the shipped line — gold, apart from the reviewer's amber. */
    private static final int TRANSLATOR_NOTE_COLOUR = 0xFFE8D48A;

    /** One block under the English: a byline in its colour, then the text, drawn literally. */
    private record Note(Component by, int colour, List<FormattedCharSequence> lines) {}

    private final Font font;
    private final Component heading;
    private final int headingColour;
    private final List<FormattedCharSequence> sourceLines;
    /** The reviewer's reply, then an earlier translator's note — only those with text. */
    private final List<Note> notes;
    private final ListScrollbar scrollbar = new ListScrollbar();
    private final int contentHeight;

    private int scroll;
    /** Pixels the screen has claimed at the right of the heading row — see {@link #reserveHeading}. */
    private int headingReserve;

    /**
     * Wrap the text for a pane {@code width} wide. Split from the constructor because the screen
     * has to know how tall the wrapped text wants to be before it can decide how tall to make the
     * pane — see {@link TranslationSourceLayout#viewportHeight}.
     *
     * <p>{@code source} is {@link FormattedText} rather than a plain string because the English
     * arrives styled: its format placeholders are underlined and carry a tooltip of what the game
     * puts there (see {@link TranslationVariableText}). Splitting keeps the style on every
     * character, which is what makes {@link #styleAt} able to find the hovered one.</p>
     */
    public static TranslationSourcePane wrap(Font font, int width, Component heading,
                                             int headingColour, FormattedText source,
                                             Component replyBy, String reply) {
        return wrap(font, width, heading, headingColour, source, replyBy, reply, null, null);
    }

    /**
     * The same, plus an earlier translator's note on the shipped line ({@link TranslatorNoteRegistry})
     * under the reviewer's reply. Both are player text and are wrapped as plain
     * {@link FormattedText} — never a translatable format string, where a stray {@code %} throws.
     */
    public static TranslationSourcePane wrap(Font font, int width, Component heading,
                                             int headingColour, FormattedText source,
                                             Component replyBy, String reply,
                                             Component translatorNoteBy, String translatorNote) {
        // Always wrap as though the bar were there. Wrapping to the full width when it is absent
        // would make the text reflow the moment scrolling appeared, which is a feedback loop.
        int textWidth = Math.max(8, width - SCROLLBAR_W - 2);
        List<Note> notes = new java.util.ArrayList<>(2);
        if (reply != null && !reply.isEmpty()) {
            notes.add(new Note(replyBy == null ? CommonComponents.EMPTY : replyBy, REPLY_COLOUR,
                font.split(FormattedText.of(reply), textWidth)));
        }
        if (translatorNote != null && !translatorNote.isEmpty()) {
            notes.add(new Note(translatorNoteBy == null ? CommonComponents.EMPTY : translatorNoteBy,
                TRANSLATOR_NOTE_COLOUR, font.split(FormattedText.of(translatorNote), textWidth)));
        }
        return new TranslationSourcePane(font, width, heading, headingColour,
            font.split(source, textWidth), notes);
    }

    private TranslationSourcePane(Font font, int width, Component heading, int headingColour,
                                  List<FormattedCharSequence> sourceLines, List<Note> notes) {
        super(0, 0, width, font.lineHeight, heading);
        this.font = font;
        this.heading = heading;
        this.headingColour = headingColour;
        this.sourceLines = List.copyOf(sourceLines);
        this.notes = List.copyOf(notes);
        this.contentHeight = TranslationSourceLayout.contentHeight(font.lineHeight, GAP,
            this.sourceLines.size(), this.notes.stream().mapToInt(n -> n.lines().size()).toArray());
    }

    /**
     * Keep {@code pixels} of the heading row free at the right, for the screen's source link.
     *
     * <p>The heading is truncated to what is left rather than drawn under the button: on a narrow
     * window "English — current translation is AI, unreviewed" is wider than the row, and text
     * running beneath a button reads as a rendering fault.</p>
     */
    public void reserveHeading(int pixels) {
        this.headingReserve = Math.max(0, pixels);
    }

    /** How tall the wrapped text wants to be, before any cap is applied. */
    public int contentHeight() {
        return contentHeight;
    }

    /** Place the pane once the screen has worked out how much room it can spare. */
    public void place(int x, int y, int height) {
        setX(x);
        setY(y);
        setHeight(Math.max(headerHeight(), height));
        scroll = Mth.clamp(scroll, 0, maxScroll());
    }

    /**
     * The heading is not part of what scrolls. "English — current translation is AI, unreviewed"
     * is the reason the string is in the queue, and it would be the first thing to slide out of
     * sight on exactly the long text that needs scrolling.
     */
    private int headerHeight() {
        return font.lineHeight + GAP;
    }

    private int bodyY() {
        return getY() + headerHeight();
    }

    private int bodyHeight() {
        return Math.max(0, height - headerHeight());
    }

    private int maxScroll() {
        return TranslationSourceLayout.maxScroll(
            contentHeight - headerHeight(), bodyHeight());
    }

    @Override
    protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        int headingWidth = Math.max(0, width - headingReserve);
        g.drawString(font, font.plainSubstrByWidth(heading.getString(), headingWidth),
            getX(), getY(), headingColour, false);
        g.enableScissor(getX(), bodyY(), getX() + width, getY() + height);
        int y = bodyY() - scroll;
        for (FormattedCharSequence line : sourceLines) {
            g.drawString(font, line, getX(), y, SOURCE_COLOUR, false);
            y += font.lineHeight;
        }
        for (Note note : notes) {
            y += GAP;
            g.drawString(font, note.by(), getX(), y, note.colour(), false);
            y += font.lineHeight;
            for (FormattedCharSequence line : note.lines()) {
                g.drawString(font, line, getX(), y, note.colour() == REPLY_COLOUR
                    ? SOURCE_COLOUR : note.colour(), false);
                y += font.lineHeight;
            }
        }
        g.disableScissor();
        scrollbar.render(g, getX(), bodyY(), width, bodyHeight(), contentHeight - headerHeight(),
            scroll, maxScroll());

        // Outside the scissor, so a tooltip on the last visible line is not clipped by the pane
        // it belongs to.
        Style hovered = styleAt(mouseX, mouseY);
        if (hovered != null && hovered.getHoverEvent() != null) {
            g.renderComponentHoverEffect(font, hovered, mouseX, mouseY);
        }
    }

    /**
     * The {@link Style} under the mouse within the English, or null — how an underlined
     * placeholder finds its tooltip. Scroll-aware, and bounded by the visible body, so a line
     * scrolled out of sight cannot be hovered through the heading.
     *
     * <p>The same shape as {@code SupportScreen.styleAt} and {@code CreditsScreen}: locate the
     * line by height, reject anything past the end of the drawn text, then ask the splitter which
     * style sits at that width.</p>
     */
    private Style styleAt(double mouseX, double mouseY) {
        if (mouseY < bodyY() || mouseY >= getY() + height) {
            return null;
        }
        int y = bodyY() - scroll;
        for (FormattedCharSequence line : sourceLines) {
            if (mouseY >= y && mouseY < y + font.lineHeight) {
                if (mouseX < getX() || mouseX >= getX() + font.width(line)) {
                    return null;
                }
                return font.getSplitter().componentStyleAtWidth(line, (int) (mouseX - getX()));
            }
            y += font.lineHeight;
        }
        return null;
    }

    /**
     * Only the bar is clickable. There are no rows here to select, so a press anywhere else is
     * left to fall through to the screen rather than swallowed.
     */
    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (!visible || button != 0 || !isMouseOver(mouseX, mouseY) || maxScroll() == 0
            || !scrollbar.isOverTrack(mouseX, getX(), width)) {
            return false;
        }
        scrollbar.begin();
        scroll = scrollbar.scrollFor(mouseY, bodyY(), bodyHeight(), contentHeight - headerHeight(),
            maxScroll());
        return true;
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX,
                                double dragY) {
        if (!scrollbar.isDragging()) {
            return super.mouseDragged(mouseX, mouseY, button, dragX, dragY);
        }
        scroll = scrollbar.scrollFor(mouseY, bodyY(), bodyHeight(), contentHeight - headerHeight(),
            maxScroll());
        return true;
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        scrollbar.end();
        return super.mouseReleased(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (!visible || !isMouseOver(mouseX, mouseY) || maxScroll() == 0) {
            return false;
        }
        scroll = Mth.clamp(scroll - (int) (scrollY * font.lineHeight * 3), 0, maxScroll());
        return true;
    }

    /** Nothing here to type into, so Tab passes straight over it to the edit box. */
    @Override
    public ComponentPath nextFocusPath(FocusNavigationEvent event) {
        return null;
    }

    /**
     * Read it out in full, however long it is. A narrator that stopped where the old six-line cap
     * did would reproduce the bug this pane exists to fix.
     */
    @Override
    protected void updateWidgetNarration(NarrationElementOutput output) {
        StringBuilder text = new StringBuilder(heading.getString());
        appendAll(text, sourceLines);
        for (Note note : notes) {
            text.append(". ").append(note.by().getString());
            appendAll(text, note.lines());
        }
        output.add(NarratedElementType.TITLE, Component.literal(text.toString()));
    }

    private static void appendAll(StringBuilder text, List<FormattedCharSequence> lines) {
        for (FormattedCharSequence line : lines) {
            text.append(' ');
            line.accept((index, style, codePoint) -> {
                text.appendCodePoint(codePoint);
                return true;
            });
        }
    }
}
