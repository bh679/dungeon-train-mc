package games.brennan.dungeontrain.client.localization.edit;

import games.brennan.dungeontrain.client.localization.glossary.GlossaryTerms;
import games.brennan.dungeontrain.client.localization.glossary.TermTemplate;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * The term picker over the line editor: choose a term, then the form the sentence needs, and its
 * token goes in at the cursor.
 *
 * <p>A popup on the same screen rather than a screen of its own, for one reason: leaving the edit
 * screen rebuilds its edit box, which puts the cursor back at the end — and a term belongs where
 * the translator's cursor was, mid-sentence. The popup's buttons are drawn and clicked by the
 * screen only while it is open; nothing under it can be clicked meanwhile.</p>
 *
 * <p>Each form button shows the word this language uses today ("on / in: dryfującym wagonie"), so
 * the translator picks by the word that fits rather than by a grammar label. A form not yet filled
 * says it reads as Basic.</p>
 */
final class TermInsertPopup {

    private static final int ROW_H = 20;
    private static final int GAP = 4;
    private static final int PAD = 6;
    private static final int PANEL_COLOUR = 0xF0100018;
    private static final int BORDER_COLOUR = 0xFF5000FF;
    private static final int LABEL_COLOUR = 0xFFA0A0A0;

    private final Font font;
    private final String locale;
    private final List<GlossaryTerms.Term> terms;
    private final Consumer<String> onInsert;
    private final Consumer<GlossaryTerms.Term> onEditTerm;
    private final Runnable onClose;

    private final List<Button> buttons = new ArrayList<>();
    private Component heading = Component.empty();
    private int x;
    private int y;
    private int w;
    private int h;

    /**
     * @param terms      the terms to offer: those the English uses, or every term when it uses none
     * @param onInsert   receives the token to type in
     * @param onEditTerm opens a term's screen
     */
    TermInsertPopup(Font font, String locale, List<GlossaryTerms.Term> terms,
                    Consumer<String> onInsert, Consumer<GlossaryTerms.Term> onEditTerm, Runnable onClose) {
        this.font = font;
        this.locale = locale;
        this.terms = List.copyOf(terms);
        this.onInsert = onInsert;
        this.onEditTerm = onEditTerm;
        this.onClose = onClose;
    }

    /** Lay out for a screen of this size: straight to the forms when there is only one term. */
    void layout(int screenWidth, int screenHeight) {
        if (terms.size() == 1) {
            showForms(terms.get(0), screenWidth, screenHeight);
        } else {
            showTerms(screenWidth, screenHeight);
        }
    }

    private void showTerms(int screenWidth, int screenHeight) {
        buttons.clear();
        heading = Component.translatable("gui.dungeontrain.translate.term.pick_term");
        List<Component> labels = new ArrayList<>();
        for (GlossaryTerms.Term term : terms) {
            labels.add(Component.literal(term.englishName()));
        }
        place(labels, screenWidth, screenHeight, i -> showForms(terms.get(i), screenWidth, screenHeight));
    }

    private void showForms(GlossaryTerms.Term term, int screenWidth, int screenHeight) {
        buttons.clear();
        heading = Component.translatable("gui.dungeontrain.translate.term.pick_form", term.englishName());
        TermTemplate.Words words = TranslationOverrides.wordsFor(locale);
        List<GlossaryTerms.Form> forms = GlossaryTerms.index().formsFor(locale);
        List<Component> labels = new ArrayList<>();
        for (GlossaryTerms.Form form : forms) {
            String word = words.word(term.id(), form.id());
            String label = form.id().isEmpty()
                ? Component.translatable("gui.dungeontrain.translate.term.basic").getString()
                : GlossaryTerms.PLURAL.equals(form.id())
                    ? Component.translatable("gui.dungeontrain.translate.term.plural").getString()
                    : form.label().isEmpty() ? form.id() : form.label();
            labels.add(word == null || word.isBlank()
                ? Component.literal(label + ": ").append(
                    Component.translatable("gui.dungeontrain.translate.term.uses_basic"))
                : Component.literal(label + ": " + word));
        }
        labels.add(Component.translatable("gui.dungeontrain.translate.term.edit"));
        int edit = labels.size() - 1;
        place(labels, screenWidth, screenHeight, i -> {
            if (i == edit) {
                onEditTerm.accept(term);
            } else {
                onInsert.accept(TermTemplate.Token.write(term.id(), forms.get(i).id(), false));
            }
        });
    }

    /** Buttons in one column, or two when one would not fit the window. */
    private void place(List<Component> labels, int screenWidth, int screenHeight,
                       java.util.function.IntConsumer onPick) {
        int maxRows = Math.max(1, (screenHeight - 40 - font.lineHeight - PAD * 3) / ROW_H);
        int columns = labels.size() > maxRows ? 2 : 1;
        int rowsNeeded = (labels.size() + columns - 1) / columns;
        int widest = font.width(heading);
        for (Component label : labels) {
            widest = Math.max(widest, font.width(label) + 8);
        }
        int columnWidth = Math.min(widest, (screenWidth - 40 - PAD * 2 - GAP) / columns);
        w = columnWidth * columns + GAP * (columns - 1) + PAD * 2;
        h = font.lineHeight + PAD * 3 + rowsNeeded * ROW_H;
        x = (screenWidth - w) / 2;
        y = Math.max(20, (screenHeight - h) / 2);
        for (int i = 0; i < labels.size(); i++) {
            int col = i / rowsNeeded;
            int row = i % rowsNeeded;
            int index = i;
            buttons.add(Button.builder(labels.get(i), b -> onPick.accept(index))
                .bounds(x + PAD + col * (columnWidth + GAP), y + PAD * 2 + font.lineHeight + row * ROW_H,
                    columnWidth, ROW_H - 2)
                .build());
        }
    }

    void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        g.pose().pushPose();
        g.pose().translate(0, 0, 400);
        g.fill(x - 1, y - 1, x + w + 1, y + h + 1, BORDER_COLOUR);
        g.fill(x, y, x + w, y + h, PANEL_COLOUR);
        g.drawString(font, heading, x + PAD, y + PAD, LABEL_COLOUR, false);
        for (Button button : buttons) {
            button.render(g, mouseX, mouseY, partialTick);
        }
        g.pose().popPose();
    }

    /** Clicks go to the popup's buttons; a click outside it closes it. Always consumed. */
    boolean mouseClicked(double mouseX, double mouseY, int button) {
        for (Button b : buttons) {
            if (b.mouseClicked(mouseX, mouseY, button)) {
                return true;
            }
        }
        if (mouseX < x || mouseX > x + w || mouseY < y || mouseY > y + h) {
            onClose.run();
        }
        return true;
    }
}
