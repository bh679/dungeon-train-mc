package games.brennan.dungeontrain.client.localization.edit;

import games.brennan.dungeontrain.client.localization.glossary.GlossaryCatalog;
import games.brennan.dungeontrain.client.localization.glossary.GlossaryTerms;
import games.brennan.dungeontrain.client.localization.glossary.TermTemplate;

import games.brennan.dungeontrain.client.menu.ItemIconButton;
import net.minecraft.Util;

import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.MultiLineEditBox;
import net.minecraft.client.gui.components.PlainTextButton;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.ConfirmLinkScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.util.Mth;

import java.net.URI;
import java.util.List;

/**
 * Edits one translation unit: the English above, the translation below, and nothing else.
 *
 * <p>Saving applies immediately — {@link TranslationOverrides#setLang} reinstalls the language
 * overlay before this screen closes, so a player editing a title-screen string watches it change
 * behind them. Book fields save the same way but only take effect on an integrated server, which
 * the screen says outright rather than leaving the player to wonder why the prose is unchanged.
 * </p>
 */
public final class TranslationEditScreen extends Screen {

    private static final int MARGIN = 16;
    private static final int ROW_H = 20;
    private static final int GAP = 4;
    private static final int TOP = 30;
    private static final int LABEL_COLOUR = 0xFFA0A0A0;
    /** How far below its box MultiLineEditBox draws its character count. */
    private static final int EDITOR_COUNT_DROP = 4;
    private static final int NOTE_COLOUR = 0xFFD8A657;
    /** The soft red this package already uses for errors (TranslationScreen.STATUS_ERROR). */
    private static final int ERROR_COLOUR = 0xFFDD7F7F;
    private static final int AI_COLOUR = 0xFF5B9BD5;
    /** The list widget's ↻ amber: the English moved on after this line was translated. */
    private static final int STALE_COLOUR = 0xFFE8A33D;
    /** The gap between the English and the edit box, which is also the divider's grab area. */
    private static final int SPLITTER_H = GAP * 3;
    /** The set readout's colour — the same blue the AI badge and the AI heading use. */
    private static final int GROUP_COLOUR = AI_COLOUR;

    /**
     * The height the translator last dragged the English to, or null while they never have.
     *
     * <p>Static on purpose, and only for as long as the game is running: having to re-drag the
     * divider on every string would make dragging it not worth doing. Re-clamped on every
     * {@code init}, so a resized window or a shorter string cannot strand it out of range.</p>
     */
    private static Integer preferredPaneHeight;
    /**
     * The height the translator last dragged the note box to, or null while they never have; 0
     * when they dragged it shut. Kept for the same reason, and re-clamped the same way, as
     * {@link #preferredPaneHeight}.
     */
    private static Integer preferredNoteBoxHeight;

    private final TranslationScreen parent;
    private final String locale;
    private final TranslationUnit unit;
    /**
     * The other variations of this same string, in catalog order — empty when there are none.
     *
     * <p>Handed in rather than derived here: {@link TranslationScreen} already holds the catalog's
     * group index, and a second derivation is a second answer waiting to disagree with the first.
     * </p>
     */
    private final List<TranslationUnit> groupMembers;

    private MultiLineEditBox editor;
    /** The translator's own note on this line (TranslatorNoteDrafts), sent with it. */
    private MultiLineEditBox noteBox;
    /** The handle between the edit box and the note box; dragging it trades height between them. */
    private TranslationPaneSplitter noteSplitter;
    /** What they have typed in {@link #noteBox}, or null until they type — kept across rebuilds. */
    private String typedNote;
    /** The English, and any reviewer's reply about it — the whole of it, scrolled if need be. */
    private TranslationSourcePane sourcePane;
    /** Null when the English already fits and there is nothing to trade between the two. */
    private TranslationPaneSplitter splitter;
    /** Flips between "good as is" and "put it back"; relabelled in place, never rebuilt. */
    private Button dismissButton;
    /** The set readout drawn in the strip, or null when this string is not one of a set. */
    private Component setReadout;
    /** The way on to the next variation; relabelled in place, like the dismiss button beside it. */
    private Button nextButton;

    /**
     * What the translator has typed, or null until they type anything. Kept across rebuilds — the
     * preview, a resize and the unsaved-changes prompt all re-run {@link #init} on return, and the
     * box must come back holding their words rather than the stored value.
     */
    private String typed;
    /** Where this string shows up in game, which picks the Preview button (or none). */
    private TranslationPreviewKind previewKind = TranslationPreviewKind.NONE;
    /** Every place this string is known to be read; the preview's switch cycles these. */
    private List<TranslationPreviewKind> previewViews = List.of();

    /** The term picker, while open; null otherwise. See {@link TermInsertPopup}. */
    private TermInsertPopup termPopup;

    /** Why the typed text will not render, or null. Recomputed on every keystroke. */
    private TranslationFormatCheck.Problem formatProblem;
    private Button saveButton;
    /** The shipped note on this line (TranslatorNoteRegistry), or null. Read on every init. */
    private TranslatorNoteRegistry.Entry shippedNote;

    public TranslationEditScreen(TranslationScreen parent, String locale, TranslationUnit unit,
                                 List<TranslationUnit> groupMembers) {
        super(Component.literal(unit.label()));
        this.parent = parent;
        this.locale = locale;
        this.unit = unit;
        this.groupMembers = groupMembers == null ? List.of() : groupMembers;
    }

    /** Where the source pane starts — {@link #TOP}, or a row lower when the set strip is there. */
    private int contentTop() {
        return inSet() ? TOP + ROW_H + GAP : TOP;
    }

    private boolean inSet() {
        return groupMembers.size() > 1;
    }

    @Override
    protected void init() {
        int contentWidth = width - MARGIN * 2;
        int contentTop = contentTop();
        addSetStrip(contentWidth);

        // A reviewer's reply about this exact string, if there is one. It goes ABOVE the box the
        // player is about to type in, because it is the reason they are here — a rejection they
        // could not otherwise explain (see TranslationReviewNotes).
        TranslationSubmissionsClient.ReviewNote reply = TranslationReviewNotes.forUnit(unit);
        // An earlier translator's note on the line as it ships, so its reasoning is not lost on the
        // next person to touch it. Shown under the reply, in gold (TranslationSourcePane).
        shippedNote = TranslatorNoteRegistry.forUnit(locale, unit);
        Component replyBy = reply == null ? CommonComponents.EMPTY
            : Component.translatable("gui.dungeontrain.translate.edit.reply",
                reply.noteBy() == null || reply.noteBy().isBlank() ? "admin" : reply.noteBy());
        // Stale outranks AI in the heading: "the English changed under this" is the fact the
        // translator has to act on, whoever wrote the current line. The list row carries both.
        Component heading = unit.sourceChanged()
            ? Component.translatable("gui.dungeontrain.translate.edit.source_changed")
            : unit.aiUnreviewed()
                ? Component.translatable("gui.dungeontrain.translate.edit.source_ai")
                : Component.translatable("gui.dungeontrain.translate.edit.source");
        sourcePane = TranslationSourcePane.wrap(font, contentWidth, heading,
            unit.sourceChanged() ? STALE_COLOUR : unit.aiUnreviewed() ? AI_COLOUR : LABEL_COLOUR,
            // Styled, not flat: every %s in the English is underlined and hovers what the game
            // actually puts there. A translator who cannot tell a placeholder from prose moves it
            // into a slot the real value does not fit — the commonest way a translation breaks.
            unit.source().isEmpty()
                ? FormattedText.of(
                    Component.translatable("gui.dungeontrain.translate.no_source").getString())
                : TranslationVariableText.decorate(unit.id(), unit.source(), locale),
            replyBy, reply == null ? "" : reply.note(),
            shippedNoteBy(), shippedNote == null ? "" : shippedNote.note());

        int bottomRow = height - MARGIN - ROW_H;
        int noteHeight = noteHeight();
        // What is left for the English once the box the translator types in keeps its two rows.
        int available = bottomRow - GAP - noteHeight - ROW_H * 2 - SPLITTER_H - contentTop;
        int content = sourcePane.contentHeight();
        int paneHeight = preferredPaneHeight == null
            ? TranslationSourceLayout.viewportHeight(content, height, available, font.lineHeight)
            : TranslationSourceLayout.draggedHeight(
                preferredPaneHeight, content, available, font.lineHeight);
        sourcePane.place(MARGIN, contentTop, paneHeight);
        addRenderableWidget(sourcePane);
        addHeadingLinks(contentWidth);

        // Only where there is something to trade. A short string whose English already fits has
        // no room to give the edit box, so it gets a plain gap rather than a handle that does
        // nothing when pulled.
        if (TranslationSourceLayout.isResizable(content, available, font.lineHeight)) {
            splitter = addRenderableWidget(new TranslationPaneSplitter(
                MARGIN, contentTop + paneHeight, contentWidth, SPLITTER_H, this::onSplitterDragged));
            splitter.setTooltip(Tooltip.create(
                Component.translatable("gui.dungeontrain.translate.edit.resize.tip")));
        } else {
            splitter = null;
        }

        int editorTop = contentTop + paneHeight + SPLITTER_H;
        int editorHeight = Math.max(ROW_H * 2, bottomRow - GAP - noteHeight - editorTop);

        editor = new MultiLineEditBox(font, MARGIN, editorTop, contentWidth, editorHeight,
            Component.translatable("gui.dungeontrain.translate.edit.hint"),
            Component.translatable("gui.dungeontrain.translate.edit.label"));
        editor.setCharacterLimit(TranslationEdits.MAX_VALUE_CHARS);
        editor.setValue(typed != null ? typed : currentValue());
        editor.setValueListener(value -> {
            typed = value;
            revalidate();
        });
        addRenderableWidget(editor);
        setInitialFocus(editor);
        addNoteBox(contentWidth, bottomRow);

        // Four now: the fourth is the answer this screen never had for the commonest case, which
        // is a machine translation that is already correct. Without it the only way out of the
        // AI queue was to rewrite a line that needed nothing. A fifth, Preview, only for strings whose
        // place in the game is certain — a preview in the wrong setting would mislead. It is a square
        // icon, what it previews as an item, so the four words keep their width.
        previewViews = TranslationPreviewKind.viewsOf(unit, ClientPreviewEvidence.INSTANCE);
        previewKind = previewViews.isEmpty() ? TranslationPreviewKind.NONE : previewViews.get(0);
        boolean hasPreview = previewKind != TranslationPreviewKind.NONE;
        int iconRoom = hasPreview ? ROW_H + GAP : 0;
        int buttonWidth = (contentWidth - iconRoom - GAP * 3) / 4;
        int x = MARGIN;
        saveButton = addRenderableWidget(Button.builder(
            Component.translatable("gui.dungeontrain.translate.edit.save"), b -> save())
            .bounds(x, bottomRow, buttonWidth, ROW_H).build());
        x += buttonWidth + GAP;
        addRenderableWidget(Button.builder(
            Component.translatable("gui.dungeontrain.translate.edit.revert"), b -> revert())
            .bounds(x, bottomRow, buttonWidth, ROW_H).build());
        x += buttonWidth + GAP;
        dismissButton = addRenderableWidget(Button.builder(dismissLabel(), b -> toggleDismissed())
            .bounds(x, bottomRow, buttonWidth, ROW_H).build());
        dismissButton.setTooltip(Tooltip.create(
            Component.translatable("gui.dungeontrain.translate.edit.good_as_is.tip")));
        x += buttonWidth + GAP;
        if (hasPreview) {
            Component label = Component.translatable(previewKind.buttonKey());
            Button preview = addRenderableWidget(new ItemIconButton(x, bottomRow, ROW_H,
                previewIcon(previewKind), label, b -> openPreview()));
            preview.setTooltip(Tooltip.create(label.copy().append("\n").append(
                Component.translatable(previewKind.buttonKey() + ".tip").withStyle(ChatFormatting.GRAY))));
            x += ROW_H + GAP;
        }
        addRenderableWidget(Button.builder(CommonComponents.GUI_CANCEL, b -> onClose())
            .bounds(x, bottomRow, buttonWidth, ROW_H).build());

        // Once up front, not only on edit: an override stored before this check existed — or one
        // pulled down from the relay — can already be broken when the screen opens.
        revalidate();
    }

    /**
     * The note box under the edit box, with the handle between them. Its label is drawn in
     * {@link #render}, at its left; its count is the box's own, drawn under it like the edit box's.
     */
    private void addNoteBox(int contentWidth, int bottomRow) {
        Component label = Component.translatable("gui.dungeontrain.translate.edit.translator_note");
        int labelWidth = font.width(label) + GAP;
        noteSplitter = addRenderableWidget(new TranslationPaneSplitter(
            MARGIN, 0, contentWidth, SPLITTER_H, this::onNoteSplitterDragged));
        noteSplitter.setTooltip(Tooltip.create(
            Component.translatable("gui.dungeontrain.translate.edit.translator_note.resize.tip")));
        noteBox = new MultiLineEditBox(font, MARGIN + labelWidth, 0,
            Math.max(ROW_H * 2, contentWidth - labelWidth), ROW_H,
            Component.translatable("gui.dungeontrain.translate.edit.translator_note.hint")
                .withStyle(ChatFormatting.DARK_GRAY),
            label);
        noteBox.setCharacterLimit(TranslatorNoteDrafts.MAX_NOTE_CHARS);
        noteBox.setValue(typedNote != null ? typedNote : TranslatorNoteDrafts.get(locale, unit));
        noteBox.setTooltip(Tooltip.create(
            Component.translatable("gui.dungeontrain.translate.edit.translator_note.tip")));
        noteBox.setValueListener(value -> typedNote = value);
        addRenderableWidget(noteBox);
        placeNoteBox(bottomRow);
    }

    /** Where the note area ends: above the warning row, which sits above the buttons. */
    private int noteAreaBottom(int bottomRow) {
        return bottomRow - GAP - font.lineHeight - GAP;
    }

    /** The bottom edge of an open note box: its own count line sits between it and the area's end. */
    private int noteBoxBottom(int bottomRow) {
        return noteAreaBottom(bottomRow) - font.lineHeight - EDITOR_COUNT_DROP;
    }

    /** True while the translator has dragged the note box shut. */
    private boolean noteCollapsed() {
        return preferredNoteBoxHeight != null && preferredNoteBoxHeight == 0;
    }

    /**
     * The note box's height: one line until the translator drags it taller, 0 once they drag it
     * shut. Clamped so that, in this window, the English keeps two lines and the edit box two rows
     * above it.
     */
    private int noteBoxHeight() {
        if (preferredNoteBoxHeight == null) {
            return ROW_H;
        }
        if (noteCollapsed()) {
            return 0;
        }
        int bottomRow = height - MARGIN - ROW_H;
        int countLine = font.lineHeight + EDITOR_COUNT_DROP;
        int largest = noteBoxBottom(bottomRow) - SPLITTER_H - countLine - ROW_H * 2 - SPLITTER_H
            - font.lineHeight * 2 - contentTop();
        return Math.max(ROW_H, Math.min(largest, preferredNoteBoxHeight));
    }

    /**
     * Follow the note handle. The note box grows upward and the edit box gives up the height; the
     * edit box never drops below two rows. Pulled below half of the box's one-row height, the box
     * shuts completely and only the handle is left, to be pulled up again.
     */
    private void onNoteSplitterDragged(double mouseY) {
        int bottomRow = height - MARGIN - ROW_H;
        int boxBottom = noteBoxBottom(bottomRow);
        int editorTop = editor.getY();
        int largest = boxBottom - SPLITTER_H - font.lineHeight - EDITOR_COUNT_DROP - ROW_H * 2
            - editorTop;
        int wanted = boxBottom - ((int) Math.round(mouseY) + SPLITTER_H / 2);
        preferredNoteBoxHeight = wanted < ROW_H / 2 ? 0 : Math.max(ROW_H, Math.min(largest, wanted));
        layoutBelowEditor(bottomRow, editorTop);
    }

    /** Re-places the edit box's bottom edge, the note handle and the note box for the note height. */
    private void layoutBelowEditor(int bottomRow, int editorTop) {
        placeNoteBox(bottomRow);
        editor.setHeight(Math.max(ROW_H * 2, bottomRow - GAP - noteHeight() - editorTop));
    }

    /**
     * Puts the note handle and box where the note height says. Shut, the box is hidden (so it
     * takes no clicks or Tab focus) and the handle drops to the bottom of the note area.
     */
    private void placeNoteBox(int bottomRow) {
        int boxHeight = noteBoxHeight();
        boolean open = boxHeight > 0;
        noteBox.visible = open;
        if (open) {
            int boxTop = noteBoxBottom(bottomRow) - boxHeight;
            noteBox.setY(boxTop);
            noteBox.setHeight(boxHeight);
            noteSplitter.setY(boxTop - SPLITTER_H);
        } else {
            noteSplitter.setY(noteAreaBottom(bottomRow) - SPLITTER_H);
            if (getFocused() == noteBox) {
                setFocused(editor);
            }
        }
    }

    /** The byline over a shipped note: who wrote it, when they asked to be credited. */
    private Component shippedNoteBy() {
        if (shippedNote == null) {
            return CommonComponents.EMPTY;
        }
        return shippedNote.by().isBlank()
            ? Component.translatable("gui.dungeontrain.translate.edit.translator_note.shipped_anon")
            : Component.translatable("gui.dungeontrain.translate.edit.translator_note.shipped",
                shippedNote.by());
    }

    /** True when the note box holds something other than what is stored. */
    private boolean noteChanged() {
        return noteBox != null && !TranslatorNoteDrafts.clean(noteBox.getValue())
            .equals(TranslatorNoteDrafts.get(locale, unit));
    }

    /** What the Preview button shows: the thing the text will be seen on. */
    private static ItemStack previewIcon(TranslationPreviewKind kind) {
        return new ItemStack(switch (kind) {
            case BOOK -> Items.BOOK;
            case DEATH_SCREEN -> Items.SKELETON_SKULL;
            case ITEM -> Items.ITEM_FRAME;
            case ADVANCEMENT -> Items.KNOWLEDGE_BOOK;
            case BUTTON -> Items.STONE_BUTTON;
            case TOOLTIP -> Items.NAME_TAG;
            case ACTION_BAR -> Items.CLOCK;
            default -> Items.OAK_SIGN;
        });
    }

    /**
     * Show what is in the box — saved or not — where the game will show it.
     *
     * <p>Placeholders in a lang string are filled with this locale's curated examples, so the
     * preview is as long as the line a player will actually read; a slot with no example keeps its
     * token. Narrative book prose is not a format string ({@link #problemWith}) and goes as typed.</p>
     */
    private void openPreview() {
        String value = editor.getValue();
        String shown = value;
        if (unit.type() == TranslationUnit.Type.LANG) {
            TranslationExampleValues examples = TranslationExampleValues.forLocale(locale);
            shown = TranslationPreviewText.fill(value,
                TranslationVariableScanner.scan(unit.id(), value),
                variable -> variable.hasExamples()
                    ? examples.render(variable.examples().get(0)).localized()
                    : null);
        }
        minecraft.setScreen(new TranslationPreviewScreen(this, previewKind, previewViews, shown,
            ButtonKeyRecorder.widthOf(unit.id()), unit, locale, value));
    }

    /**
     * The strip above the English: which variation of the set this is, and the way on to the next
     * one that still wants a human.
     *
     * <p>Above rather than in the button row, because it is context for what is being read, not a
     * fifth thing to do to it — and the row below is already four buttons wide.</p>
     */
    private void addSetStrip(int contentWidth) {
        setReadout = null;
        if (!inSet()) {
            return;
        }
        Component label = Component.translatable("gui.dungeontrain.translate.group.next");
        int buttonWidth = Math.min(contentWidth / 3, font.width(label) + ROW_H);
        nextButton = addRenderableWidget(Button.builder(label, b -> goToNext())
            .bounds(MARGIN + contentWidth - buttonWidth, TOP, buttonWidth, ROW_H).build());
        refreshSetStrip();
    }

    /**
     * Recompute what the strip says. Called on layout and again whenever this string's own standing
     * changes under it — marking it good as is takes it off the set's tally, and a strip still
     * counting it would be reporting work that is no longer there.
     */
    private void refreshSetStrip() {
        if (!inSet()) {
            return;
        }
        int position = TranslationGroups.indexIn(groupMembers, unit) + 1;
        int waiting = TranslationGroups.needingReview(groupMembers,
            TranslationOverrides.approvedFor(locale), this::isDismissed);
        setReadout = waiting == 0
            ? Component.translatable("gui.dungeontrain.translate.group.position",
                position, groupMembers.size())
            : Component.translatable("gui.dungeontrain.translate.group.position.needs",
                position, groupMembers.size(), waiting);

        // Everything else in the set has been seen to, so there is nowhere for this to go. Greyed
        // rather than removed: a control that vanishes as you work reads as a bug.
        TranslationUnit target = nextInSet();
        nextButton.active = target != null;
        nextButton.setTooltip(Tooltip.create(target == null
            ? Component.translatable("gui.dungeontrain.translate.group.next.none")
            : Component.translatable("gui.dungeontrain.translate.group.next.tip", waiting)));
    }

    private boolean isDismissed(TranslationUnit other) {
        return TranslationDismissals.isDismissed(locale, other);
    }

    private TranslationUnit nextInSet() {
        return TranslationGroups.nextNeedingReview(groupMembers, unit,
            TranslationOverrides.approvedFor(locale), this::isDismissed);
    }

    /**
     * Move on to the next variation that still needs a human, asking first if there is typing in
     * the box that would be lost.
     *
     * <p>Asking rather than choosing for them: saving silently would put text into a submission the
     * translator never decided to send, and discarding silently would throw away the work they came
     * here to do. Neither is ours to pick.</p>
     */
    private void goToNext() {
        TranslationUnit target = nextInSet();
        if (target == null) {
            return;
        }
        leaveFor(() -> openInSet(target));
    }

    /**
     * Open another member of the same set, keeping the list behind us as it was.
     *
     * <p>The list is told what changed first: the row we are leaving may have just dropped out of
     * the queue, and it should say so by the time the translator returns to it.</p>
     */
    private void openInSet(TranslationUnit target) {
        parent.onEditsChanged();
        minecraft.setScreen(new TranslationEditScreen(parent, locale, target, groupMembers));
    }

    /**
     * The links at the right of the heading row: who this string's character is, then where it
     * lives in the repo.
     *
     * <p>That row is the one part of the pane that does not scroll, so the links stay put while
     * long English scrolls under them. Only Dungeon Train's own strings get a source link — see
     * {@link TranslationSourceLink#available} — and only strings tied to a character get the
     * character link ({@link TranslationCharacters#forUnit}).</p>
     */
    private void addHeadingLinks(int contentWidth) {
        // Never let the links eat more than half the row between them: long translated labels
        // would otherwise squeeze the heading out of existence on a narrow window.
        int budget = contentWidth / 2;
        int right = MARGIN + contentWidth;
        if (offersTerms()) {
            Component label = Component.translatable("gui.dungeontrain.translate.edit.terms");
            int linkWidth = Mth.clamp(font.width(label), 0, budget);
            right -= linkWidth;
            budget -= linkWidth;
            PlainTextButton link = new PlainTextButton(right, contentTop(), linkWidth,
                font.lineHeight, label, b -> openTermPopup(), font);
            link.setTooltip(Tooltip.create(
                Component.translatable("gui.dungeontrain.translate.edit.terms.tip")));
            addRenderableWidget(link);
            right -= GAP * 3;
        }
        if (TranslationSourceLink.available(unit)) {
            Component label = Component.translatable("gui.dungeontrain.translate.edit.source_link");
            int linkWidth = Mth.clamp(font.width(label), 0, budget);
            right -= linkWidth;
            budget -= linkWidth;
            PlainTextButton link = new PlainTextButton(right, contentTop(), linkWidth,
                font.lineHeight, label, b -> openSource(), font);
            link.setTooltip(Tooltip.create(
                Component.translatable("gui.dungeontrain.translate.edit.source_link.tip")));
            addRenderableWidget(link);
        }
        TranslationCharacters.Character character = TranslationCharacters.forUnit(unit).orElse(null);
        if (character != null) {
            // Two links read as one if they touch, so the second keeps a wider gap than the heading.
            int gap = right < MARGIN + contentWidth ? GAP * 3 : 0;
            // The name when it fits — "About Della Aaro" says what the link is for before it is
            // hovered — and the bare word when it does not. Source keeps its place either way, and
            // on a window too narrow for even the bare word the character link is what gives way.
            Component label = Component.translatable(
                "gui.dungeontrain.translate.edit.character", character.name());
            if (font.width(label) + gap > budget) {
                label = Component.translatable("gui.dungeontrain.translate.edit.character.short");
            }
            if (font.width(label) + gap <= budget) {
                int linkWidth = font.width(label);
                right -= gap + linkWidth;
                PlainTextButton link = new PlainTextButton(right, contentTop(), linkWidth,
                    font.lineHeight, label, b -> openCharacter(character), font);
                link.setTooltip(Tooltip.create(Component.translatable(
                    "gui.dungeontrain.translate.edit.character.tip", character.name())));
                addRenderableWidget(link);
            }
        }
        int used = MARGIN + contentWidth - right;
        sourcePane.reserveHeading(used == 0 ? 0 : used + GAP);
    }

    /**
     * The character card, then back to this screen with the edit box as it was — or, if the
     * translator asks to see every line of theirs, on to the list filtered to them.
     */
    private void openCharacter(TranslationCharacters.Character character) {
        minecraft.setScreen(new TranslationCharacterScreen(character, choice -> {
            if (choice == TranslationCharacterScreen.Choice.SHOW_LINES) {
                leaveFor(() -> {
                    parent.showCharacter(character.id());
                    close();
                });
            } else {
                minecraft.setScreen(this);
            }
        }));
    }

    /**
     * Leave this string for somewhere else, asking first if there is typing in the box that would
     * be lost — the same three answers {@link #goToNext} offers, for the same reason.
     */
    private void leaveFor(Runnable go) {
        if (editor.getValue().equals(currentValue()) && !noteChanged()) {
            go.run();
            return;
        }
        minecraft.setScreen(new TranslationUnsavedScreen(choice -> {
            switch (choice) {
                case SAVE -> {
                    if (formatProblem != null) {
                        minecraft.setScreen(this);   // cannot save this; stay and show why
                        return;
                    }
                    store(editor.getValue());
                    go.run();
                }
                case DISCARD -> go.run();
                case STAY -> minecraft.setScreen(this);
            }
        }));
    }

    /** Standard external-link confirm, then back to this screen with the edit box as it was. */
    private void openSource() {
        String url = TranslationSourceLink.urlFor(unit);
        minecraft.setScreen(new ConfirmLinkScreen(yes -> {
            if (yes) {
                Util.getPlatform().openUri(URI.create(url));
            }
            minecraft.setScreen(this);
        }, url, true));
    }

    /**
     * Give the keyboard back after a drag or a scroll.
     *
     * <p>Clicking the divider or the source scrollbar makes it the focused child, which silently
     * leaves the translator typing into nothing. Handing focus back has to wait for the release —
     * moving it mid-drag would end the drag it is meant to be following.</p>
     */
    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        boolean handled = super.mouseReleased(mouseX, mouseY, button);
        if (getFocused() == splitter || getFocused() == sourcePane) {
            setFocused(editor);
        } else if (noteSplitter != null && getFocused() == noteSplitter) {
            setFocused(noteBox.visible ? noteBox : editor);
        }
        return handled;
    }

    /**
     * Follow the divider. The widgets are moved where they stand rather than rebuilt: a rebuild
     * would throw away what the translator has typed and where their cursor is, which is a high
     * price for dragging a line.
     */
    private void onSplitterDragged(double mouseY) {
        int bottomRow = height - MARGIN - ROW_H;
        int noteHeight = noteHeight();
        int contentTop = contentTop();
        int available = bottomRow - GAP - noteHeight - ROW_H * 2 - SPLITTER_H - contentTop;
        int paneHeight = TranslationSourceLayout.draggedHeight((int) Math.round(mouseY) - contentTop,
            sourcePane.contentHeight(), available, font.lineHeight);
        preferredPaneHeight = paneHeight;

        sourcePane.place(MARGIN, contentTop, paneHeight);
        splitter.setY(contentTop + paneHeight);
        int editorTop = contentTop + paneHeight + SPLITTER_H;
        editor.setY(editorTop);
        layoutBelowEditor(bottomRow, editorTop);
    }

    /**
     * What sits between the edit box and the buttons: the edit box's count, the note handle, the
     * note box and its count, then the one-line warning row.
     *
     * <p>The warning row is always reserved, including for an ordinary lang string in a live locale
     * that has nothing to say today. A format error appears and disappears as the translator types,
     * and a row that only exists while the text is wrong would resize the edit box under their
     * cursor — so the space is held whether or not it is used.</p>
     */
    private int noteHeight() {
        // Each box draws its own character count just under its bottom edge (vanilla puts it 4 px
        // down), so a line is kept clear under each, or a count lands on whatever is below.
        int countLine = font.lineHeight + EDITOR_COUNT_DROP;
        int boxHeight = noteBoxHeight();
        int noteBox = boxHeight > 0 ? boxHeight + countLine : 0;
        return countLine + SPLITTER_H + noteBox + GAP + font.lineHeight + GAP;
    }

    private boolean isDismissed() {
        return TranslationDismissals.isDismissed(locale, unit);
    }

    private Component dismissLabel() {
        return Component.translatable(isDismissed()
            ? "gui.dungeontrain.translate.edit.good_as_is.undo"
            : "gui.dungeontrain.translate.edit.good_as_is");
    }

    /**
     * Mark this string good as is, or put it back in the queue.
     *
     * <p>Stays on the screen rather than closing: dismissing is not a decision about the text in
     * the box, and a player who mis-clicks has to be able to undo it where they did it. The relay
     * is told only when the stored state actually changed, and only for a dismissal — un-dismissing
     * is this client's business alone.</p>
     */
    private void toggleDismissed() {
        boolean next = !isDismissed();
        if (TranslationDismissals.set(locale, unit, next) && next) {
            TranslationDismissClient.send(locale, unit);
        }
        dismissButton.setMessage(dismissLabel());
        refreshSetStrip();
        parent.onEditsChanged();
    }

    /**
     * What the box opens with: this player's override if any, else the shipped translation — as
     * its glossary-linked template when the jar links it, so the terms stay linked.
     */
    private String currentValue() {
        String override = TranslationScreen.overrideOf(unit, TranslationOverrides.mergedFor(locale));
        if (override != null) {
            return override;
        }
        String template = shippedTemplate();
        return template != null ? template : unit.shipped();
    }

    private String shippedTemplate() {
        return unit.type() == TranslationUnit.Type.LANG
            ? TranslationOverrides.shippedTemplateFor(locale, unit.id()) : null;
    }

    /** Lang lines only, never a glossary word itself, and only once there is a glossary. */
    private boolean offersTerms() {
        return unit.type() == TranslationUnit.Type.LANG
            && !GlossaryTerms.index().byId().isEmpty()
            && !GlossaryCatalog.isTermKey(GlossaryTerms.index(), unit.id());
    }

    /** The terms this line's English uses, or every term when it names none. */
    private List<GlossaryTerms.Term> termsForLine() {
        List<GlossaryTerms.Term> used = GlossaryTerms.index().usedIn(unit.source());
        return used.isEmpty() ? GlossaryTerms.index().sorted() : used;
    }

    private void openTermPopup() {
        termPopup = new TermInsertPopup(font, locale, termsForLine(), this::insertTerm,
            this::openTerm, () -> termPopup = null);
        termPopup.layout(width, height);
    }

    /** Type {@code token} in at the cursor, as if the translator had typed it. */
    private void insertTerm(String token) {
        termPopup = null;
        setFocused(editor);
        editor.setFocused(true);
        for (int i = 0; i < token.length(); i++) {
            editor.charTyped(token.charAt(i), 0);
        }
    }

    /** A term's screen, then back here — or on to the list filtered to its lines. */
    private void openTerm(GlossaryTerms.Term term) {
        termPopup = null;
        minecraft.setScreen(new TranslationTermScreen(this, locale, term, parent::onEditsChanged,
            () -> leaveFor(() -> {
                parent.showTerm(term);
                close();
            })));
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (termPopup != null) {
            return termPopup.mouseClicked(mouseX, mouseY, button);
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (termPopup != null) {
            if (keyCode == org.lwjgl.glfw.GLFW.GLFW_KEY_ESCAPE) {
                termPopup = null;
            }
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean charTyped(char c, int modifiers) {
        return termPopup == null && super.charTyped(c, modifiers);
    }

    /**
     * Re-check the typed text and grey out Save when it will not render.
     *
     * <p>Greyed rather than silently accepted: the translator finds out now, with the text in
     * front of them, instead of after the relay has approved it and the weekly import has set it
     * aside — which is what happened to a Russian translation of {@code clear_backups.confirm.both}
     * that had lost one of its two {@code %s}.</p>
     */
    private void revalidate() {
        formatProblem = problemWith(editor.getValue());
        if (saveButton == null) {
            return;
        }
        saveButton.active = formatProblem == null;
        saveButton.setTooltip(formatProblem == null ? null
            : Tooltip.create(formatMessage(formatProblem)));
    }

    /**
     * What is wrong with {@code typed}, or null.
     *
     * <p>Books are asked a different question, not spared one. Their prose is rendered with
     * {@code Component.literal} ({@code narrative/BookFactory}) and never reaches the format
     * parser, so a {@code %} in a story is just a percent sign — but it writes its figures as
     * {@code {deaths}} instead, and losing one of those costs the sentence its number just as
     * surely.</p>
     */
    private TranslationFormatCheck.Problem problemWith(String typed) {
        if (unit.type() == TranslationUnit.Type.BOOK) {
            return TranslationFormatCheck.checkBookTyped(unit.source(), typed);
        }
        TranslationFormatCheck.Problem format = TranslationFormatCheck.checkTyped(unit.source(), typed);
        if (format != null) {
            return format;
        }
        return TranslationFormatCheck.checkTerms(typed, GlossaryTerms.index().byId().keySet(),
            GlossaryTerms.index().formsFor(locale).stream().map(GlossaryTerms.Form::id).toList());
    }

    /** "Players see: …" for a line that links terms, filled with this language's words; else null. */
    private Component playersSee() {
        String value = editor == null ? null : editor.getValue();
        if (value == null || !TermTemplate.hasTokens(value)) {
            return null;
        }
        String filled = TermTemplate.fill(value, TranslationOverrides.wordsFor(locale))
            .replace('\n', ' ');
        return Component.translatable("gui.dungeontrain.translate.edit.players_see", filled);
    }

    private Component formatMessage(TranslationFormatCheck.Problem problem) {
        return Component.translatable(problem.messageKey(), problem.tokens());
    }

    private void save() {
        if (formatProblem != null) {
            return;     // the button is disabled; this guards the keyboard path to it
        }
        store(editor.getValue());
        close();
    }

    private void revert() {
        store(unit.shipped());
        // Back to the shipped line: a note explaining a change that is no longer there goes too.
        TranslatorNoteDrafts.set(locale, unit, "");
        close();
    }

    /**
     * Write {@code value} to this unit's override layer — the one place Save, Use Shipped and
     * Save-and-continue all go through, so they cannot drift apart.
     *
     * <p>Storing text identical to the shipped translation is a revert, not an override: keeping it
     * would put the key in the submission and in the "edited" filter for no reason.</p>
     */
    private void store(String value) {
        String template = shippedTemplate();
        String toStore = value.equals(unit.shipped()) || value.equals(template) ? "" : value;
        // The note goes with the line it explains, and only while there is an edit to explain.
        TranslatorNoteDrafts.set(locale, unit, toStore.isEmpty() || noteBox == null ? "" : noteBox.getValue());
        if (unit.type() == TranslationUnit.Type.BOOK) {
            TranslationOverrides.setBookFor(locale, unit.id(), toStore);
        } else {
            TranslationOverrides.setLangFor(locale, unit.id(), toStore);
        }
    }

    private void close() {
        parent.onEditsChanged();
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
        if (setReadout != null) {
            g.drawString(font, setReadout, MARGIN, TOP + (ROW_H - font.lineHeight) / 2,
                GROUP_COLOUR, false);
        }

        if (noteBox != null && noteBox.visible) {
            int rowY = noteBox.getY() + (ROW_H - font.lineHeight) / 2;
            g.drawString(font, Component.translatable("gui.dungeontrain.translate.edit.translator_note"),
                MARGIN, rowY, LABEL_COLOUR, false);
        }

        Component note = null;
        int noteColour = NOTE_COLOUR;
        if (formatProblem != null) {
            // Takes the line: a translation that will not render is more urgent than either of
            // the informational notes, and both cannot be shown in one reserved row.
            note = formatMessage(formatProblem);
            noteColour = ERROR_COLOUR;
        } else if (playersSee() != null) {
            note = playersSee();
            noteColour = 0xFFFFFFFF;
        } else if (!TranslationOverrides.isLive(locale)) {
            // Nothing on screen will change when this saves — the game is rendering another
            // language entirely.
            note = Component.literal("Dev: editing " + locale
                + " while the game runs in English — saving won't change anything on screen.");
        } else if (unit.type() == TranslationUnit.Type.BOOK) {
            note = Component.translatable("gui.dungeontrain.translate.edit.book_note");
        }
        if (note != null) {
            int noteWidth = width - MARGIN * 2;
            net.minecraft.util.FormattedCharSequence line = font.width(note) <= noteWidth
                ? note.getVisualOrderText()
                : net.minecraft.locale.Language.getInstance().getVisualOrder(
                    font.substrByWidth(note, noteWidth - font.width("...")));
            g.drawString(font, line, MARGIN, height - MARGIN - ROW_H - GAP - font.lineHeight,
                noteColour, false);
        }
        if (termPopup != null) {
            termPopup.render(g, mouseX, mouseY, partialTick);
        }
    }

    @Override
    public void onClose() {
        minecraft.setScreen(parent);
    }
}
