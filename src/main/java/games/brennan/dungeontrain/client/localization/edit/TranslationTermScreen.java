package games.brennan.dungeontrain.client.localization.edit;

import games.brennan.dungeontrain.client.localization.glossary.GlossaryTerms;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * One glossary term: every form this language fills, one box each, saved together.
 *
 * <p>This is the "translate it once" screen. A word typed here reaches every line linked to the
 * term ({@code {{drifting_carriage:loc}}}) the moment it is saved, through the same override layer
 * as any other edit, and is submitted, reviewed and credited like any other line.</p>
 *
 * <p>Basic and Plural for every language; the extra forms only for languages that add them
 * ({@code glossary/forms.json}). An extra form left empty reads as Basic, so a translator can
 * start with Basic alone and add forms when a sentence needs one. The rows scroll: Polish fills
 * eleven, more than the smallest window shows.</p>
 */
public final class TranslationTermScreen extends Screen {

    private static final int MARGIN = 16;
    private static final int ROW_H = 20;
    private static final int GAP = 4;
    private static final int LABEL_COLOUR = 0xFFA0A0A0;
    private static final int ABOUT_COLOUR = 0xFFFFFFFF;
    private static final int NOTE_COLOUR = 0xFFD8A657;
    private static final int HEAD_COLOUR = 0xFF5B9BD5;

    private final Screen parent;
    private final String locale;
    private final GlossaryTerms.Term term;
    private final Runnable onSaved;
    private final Runnable onShowLines;

    /** One form's row: its key, the label beside the box, and the box. */
    private record Row(String key, Component label, EditBox box) {}

    private final List<Row> rows = new ArrayList<>();
    /** What each box held when the screen opened or last re-laid out, by key. */
    private final Map<String, String> typed = new java.util.HashMap<>();
    private List<FormattedCharSequence> header = List.of();
    private int rowsTop;
    private int rowsBottom;
    private int labelWidth;
    private int scroll;

    /**
     * @param onSaved     called after the words are stored, so the list behind can refresh
     * @param onShowLines called (instead of returning) when the translator asks for the term's lines
     */
    public TranslationTermScreen(Screen parent, String locale, GlossaryTerms.Term term,
                                 Runnable onSaved, Runnable onShowLines) {
        super(Component.literal(term.englishName()));
        this.parent = parent;
        this.locale = locale;
        this.term = term;
        this.onSaved = onSaved;
        this.onShowLines = onShowLines;
    }

    @Override
    protected void init() {
        rememberTyped();
        rows.clear();
        int contentWidth = width - MARGIN * 2;
        header = buildHeader(contentWidth);
        rowsTop = 22 + header.size() * (font.lineHeight + 1) + GAP;
        int bottomRow = height - MARGIN - ROW_H;
        rowsBottom = bottomRow - GAP;

        Map<String, String> shipped = TranslationCatalog.readLang("dungeontrain", locale);
        Map<String, String> edits = TranslationOverrides.mergedFor(locale).lang();
        List<GlossaryTerms.Form> forms = GlossaryTerms.index().formsFor(locale);
        labelWidth = 0;
        List<Component> labels = new ArrayList<>();
        for (GlossaryTerms.Form form : forms) {
            Component label = labelFor(form);
            labels.add(label);
            labelWidth = Math.max(labelWidth, font.width(label));
        }
        labelWidth = Math.min(labelWidth + GAP * 2, contentWidth / 2);
        for (int i = 0; i < forms.size(); i++) {
            GlossaryTerms.Form form = forms.get(i);
            String key = GlossaryTerms.keyFor(term.id(), form.id());
            EditBox box = new EditBox(font, MARGIN + labelWidth, 0, contentWidth - labelWidth, ROW_H - 2,
                labels.get(i));
            box.setMaxLength(200);
            if (!form.id().isEmpty()) {
                box.setHint(Component.translatable("gui.dungeontrain.translate.term.uses_basic")
                    .withColor(LABEL_COLOUR));
            }
            String edited = edits.get(key);
            box.setValue(typed.containsKey(key) ? typed.get(key)
                : edited != null ? edited : shipped.getOrDefault(key, ""));
            addRenderableWidget(box);
            rows.add(new Row(key, labels.get(i), box));
        }
        scroll = Math.max(0, Math.min(scroll, maxScroll()));
        placeRows();
        if (!rows.isEmpty()) {
            setInitialFocus(rows.get(0).box());
        }

        int buttonWidth = (contentWidth - GAP * 2) / 3;
        addRenderableWidget(Button.builder(Component.translatable("gui.dungeontrain.translate.edit.save"),
            b -> save()).bounds(MARGIN, bottomRow, buttonWidth, ROW_H).build());
        addRenderableWidget(Button.builder(Component.translatable("gui.dungeontrain.translate.term.show_lines"),
            b -> showLines()).bounds(MARGIN + buttonWidth + GAP, bottomRow, buttonWidth, ROW_H).build());
        addRenderableWidget(Button.builder(CommonComponents.GUI_CANCEL, b -> onClose())
            .bounds(MARGIN + (buttonWidth + GAP) * 2, bottomRow, buttonWidth, ROW_H).build());
    }

    /** The English, then About and the note, wrapped: the reference a translator works from. */
    private List<FormattedCharSequence> buildHeader(int contentWidth) {
        List<FormattedCharSequence> out = new ArrayList<>();
        Map<String, String> english = TranslationCatalog.readLang("dungeontrain", "en_us");
        String basic = english.getOrDefault(
            games.brennan.dungeontrain.client.localization.glossary.GlossaryCatalog.basicKeyOf(term),
            term.englishName());
        String plural = english.get(
            games.brennan.dungeontrain.client.localization.glossary.TermTemplate.formKey(term.id(),
                GlossaryTerms.PLURAL));
        Component englishLine = Component.translatable("gui.dungeontrain.translate.term.english")
            .withColor(HEAD_COLOUR).append(" ")
            .append(Component.literal(plural == null ? basic : basic + " / " + plural).withColor(ABOUT_COLOUR));
        out.addAll(font.split(englishLine, contentWidth));
        if (!term.about().isEmpty()) {
            out.addAll(font.split(Component.literal(term.about()).withColor(LABEL_COLOUR), contentWidth));
        }
        if (!term.notes().isEmpty()) {
            out.addAll(font.split(Component.literal(term.notes()).withColor(NOTE_COLOUR), contentWidth));
        }
        return out;
    }

    private Component labelFor(GlossaryTerms.Form form) {
        if (form.id().isEmpty()) {
            return Component.translatable("gui.dungeontrain.translate.term.basic");
        }
        if (GlossaryTerms.PLURAL.equals(form.id())) {
            return Component.translatable("gui.dungeontrain.translate.term.plural");
        }
        return Component.literal(form.label().isEmpty() ? form.id() : form.label());
    }

    private int maxScroll() {
        int visible = Math.max(1, (rowsBottom - rowsTop) / ROW_H);
        return Math.max(0, rows.size() - visible);
    }

    /** Show the rows from {@link #scroll} down that fit; hide the rest. */
    private void placeRows() {
        int y = rowsTop;
        for (int i = 0; i < rows.size(); i++) {
            EditBox box = rows.get(i).box();
            boolean shown = i >= scroll && y + ROW_H <= rowsBottom + 1;
            box.visible = shown;
            box.active = shown;
            if (shown) {
                box.setY(y + 1);
                y += ROW_H;
            }
        }
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (mouseY >= rowsTop && mouseY <= rowsBottom && maxScroll() > 0) {
            scroll = Math.max(0, Math.min(maxScroll(), scroll - (int) Math.signum(scrollY)));
            placeRows();
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    private void rememberTyped() {
        for (Row row : rows) {
            typed.put(row.key(), row.box().getValue());
        }
    }

    /**
     * Store every form. A word equal to what the jar ships is stored as no edit at all, so a form
     * typed back to its shipped word does not show up as a change to submit.
     */
    private void save() {
        Map<String, String> shipped = TranslationCatalog.readLang("dungeontrain", locale);
        Map<String, String> edits = TranslationOverrides.mergedFor(locale).lang();
        for (Row row : rows) {
            String value = TranslationEdits.normalizeValue(row.box().getValue()).strip();
            String current = edits.getOrDefault(row.key(), shipped.getOrDefault(row.key(), ""));
            if (value.equals(current)) {
                continue;
            }
            TranslationOverrides.setLangFor(locale, row.key(),
                value.equals(shipped.getOrDefault(row.key(), "")) ? "" : value);
        }
        onSaved.run();
        minecraft.setScreen(parent);
    }

    private void showLines() {
        onShowLines.run();
    }

    @Override
    public void onClose() {
        minecraft.setScreen(parent);
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        InWorldBackdrop.render(this, g, () -> super.renderBackground(g, mouseX, mouseY, partialTick));
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        g.drawCenteredString(font, title, width / 2, 8, 0xFFFFFFFF);
        int y = 22;
        for (FormattedCharSequence line : header) {
            g.drawString(font, line, MARGIN, y, 0xFFFFFFFF, false);
            y += font.lineHeight + 1;
        }
        for (Row row : rows) {
            if (row.box().visible) {
                g.drawString(font, row.label(), MARGIN, row.box().getY() + (ROW_H - 2 - font.lineHeight) / 2,
                    LABEL_COLOUR, false);
            }
        }
        if (maxScroll() > 0) {
            String more = (scroll + 1) + "-" + Math.min(rows.size(), scroll + (rowsBottom - rowsTop) / ROW_H)
                + " / " + rows.size();
            g.drawString(font, more, width - MARGIN - font.width(more), rowsTop - font.lineHeight - 2,
                LABEL_COLOUR, false);
        }
    }
}
