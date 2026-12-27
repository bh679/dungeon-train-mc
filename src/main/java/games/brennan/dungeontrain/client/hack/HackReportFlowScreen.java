package games.brennan.dungeontrain.client.hack;

import games.brennan.discordpresence.survey.SurveyKeys;
import games.brennan.dungeontrain.command.ReportHackCommand;
import games.brennan.dungeontrain.hack.HackFound;
import games.brennan.dungeontrain.hack.HackReports;
import games.brennan.dungeontrain.net.DungeonTrainNet;
import games.brennan.dungeontrain.net.HackReportPacket;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

import java.util.List;

/**
 * The hack report form: what kind of hack, then for a hacked item how it was found and (drifting carriage or
 * echo) when, then a comment, which every report needs. A hacked item goes on to the item picker
 * ({@link HackReportPickerScreen}); anything else is sent from here. Laid out like Discord Presence's survey
 * screen, which {@code /reporthack} used before; that screen cannot skip a step by an earlier answer.
 *
 * <p>Opened by {@code /reporthack} ({@code net.HackReportOpenPacket}), the chat prompt's [Report]
 * ({@link HackReportPrompt}), and a "Hack" answer to the bug question ({@link HackReportSubmit}). The step
 * order lives in {@link HackReportFlow}.</p>
 */
public final class HackReportFlowScreen extends Screen {

    private static final int CONTENT_WIDTH = 280;
    private static final int OPTION_H = 20;
    private static final int OPTION_GAP = 2;
    private static final int BACK_W = 70;
    private static final int NEXT_W = 150;
    private static final int BUTTON_GAP = 8;
    private static final int SELECT_COLOR = 0xFF55FF55;
    private static final int NOTE_COLOR = 0xFFFF55;
    private static final int REQUIRED_COLOR = 0xFF5555;

    private final Screen parent;
    private final boolean askCategory;
    private HackReportFlow flow;
    private HackReportFlow.Step step;
    private Button[] options = new Button[0];
    private List<String> tokens = List.of();
    private EditBox commentBox;
    private Button nextButton;

    private HackReportFlowScreen(Screen parent, HackReportFlow flow, boolean askCategory) {
        super(Component.translatable("screen.dungeontrain.hack_report.title"));
        this.parent = parent;
        this.flow = flow;
        this.askCategory = askCategory;
        this.step = flow.first(askCategory);
    }

    /**
     * Open the form on the next frame. {@code category} "" asks what kind of hack first; {@code slots} are the
     * inventory slots the picker starts with ticked (none: the held item); {@code parent} is shown again after.
     */
    public static void open(Screen parent, String category, String comment, String source, List<Integer> slots) {
        Minecraft mc = Minecraft.getInstance();
        Screen form = screen(parent, category, comment, source, slots);
        mc.tell(() -> {
            if (mc.player == null) return;
            mc.setScreen(form);
        });
    }

    /** The form itself, as {@link #open} would show it, for a caller that sets its own screen. */
    public static Screen screen(Screen parent, String category, String comment, String source, List<Integer> slots) {
        HackReportFlow flow = HackReportFlow.start(category, comment, source, slots);
        return new HackReportFlowScreen(parent, flow, category == null || category.isEmpty());
    }

    private int promptTop() {
        return Math.max(36, this.height / 2 - 70);
    }

    private Component prompt() {
        return switch (step) {
            case CATEGORY -> Component.translatableWithFallback(
                SurveyKeys.promptKey(ReportHackCommand.HACK_REPORT_ID), ReportHackCommand.PROMPT);
            case FOUND -> Component.translatable("screen.dungeontrain.hack_report.found");
            case WHEN -> Component.translatable("screen.dungeontrain.hack_report.when");
            case COMMENT -> Component.translatable("screen.dungeontrain.hack_report.comment");
        };
    }

    @Override
    protected void init() {
        int centerX = this.width / 2;
        int left = centerX - CONTENT_WIDTH / 2;
        int lines = this.font.split(prompt(), CONTENT_WIDTH).size();
        int y = promptTop() + lines * (this.font.lineHeight + 2) + 12;

        tokens = switch (step) {
            case CATEGORY -> ReportHackCommand.CATEGORIES;
            case FOUND -> HackFound.HOW;
            case WHEN -> HackFound.WHEN;
            case COMMENT -> List.of();
        };
        options = new Button[tokens.size()];
        for (int i = 0; i < tokens.size(); i++) {
            String token = tokens.get(i);
            Button b = Button.builder(optionLabel(i, token), btn -> pick(token))
                .bounds(left, y, CONTENT_WIDTH, OPTION_H)
                .build();
            options[i] = b;
            addRenderableWidget(b);
            y += OPTION_H + OPTION_GAP;
        }
        if (step == HackReportFlow.Step.WHEN) y += this.font.lineHeight * 2 + 6; // room for the note

        commentBox = null;
        if (step == HackReportFlow.Step.COMMENT) {
            commentBox = new EditBox(this.font, left, y, CONTENT_WIDTH, 20,
                Component.translatable("screen.dungeontrain.hack_report.comment"));
            commentBox.setMaxLength(HackReports.MAX_COMMENT);
            commentBox.setValue(flow.comment());
            commentBox.setResponder(text -> {
                flow = flow.withComment(text);
                refreshNext();
            });
            addRenderableWidget(commentBox);
            setInitialFocus(commentBox);
            y += 28;
        } else {
            y += 10;
        }

        int rowX = centerX - (BACK_W + BUTTON_GAP + NEXT_W) / 2;
        addRenderableWidget(Button.builder(Component.translatable("screen.dungeontrain.hack_report.back"), b -> back())
            .bounds(rowX, y, BACK_W, 20)
            .build());
        nextButton = addRenderableWidget(Button.builder(nextLabel(), b -> forward())
            .bounds(rowX + BACK_W + BUTTON_GAP, y, NEXT_W, 20)
            .build());
        refreshNext();
    }

    private Component optionLabel(int index, String token) {
        return switch (step) {
            case CATEGORY -> Component.translatableWithFallback(
                SurveyKeys.optionKey(ReportHackCommand.HACK_REPORT_ID, index), ReportHackCommand.OPTIONS.get(index));
            case FOUND -> Component.translatable("screen.dungeontrain.hack_report.found." + token);
            case WHEN -> Component.translatable("screen.dungeontrain.hack_report.when." + token);
            case COMMENT -> Component.empty();
        };
    }

    /** "Next", or on the comment: "Pick items" for a hacked item, "Submit" for the rest. */
    private Component nextLabel() {
        if (step != HackReportFlow.Step.COMMENT) return Component.translatable("screen.dungeontrain.hack_report.next");
        return Component.translatable(flow.isItem()
            ? "screen.dungeontrain.hack_report.pick_items" : "screen.dungeontrain.hack_report.submit");
    }

    private void refreshNext() {
        if (nextButton != null) nextButton.active = flow.answered(step);
    }

    private void pick(String token) {
        flow = switch (step) {
            case CATEGORY -> flow.withCategory(token);
            case FOUND -> flow.withFound(token);
            case WHEN -> flow.withWhen(token);
            case COMMENT -> flow;
        };
        refreshNext();
    }

    private void forward() {
        if (!flow.answered(step)) return;
        HackReportFlow.Step next = flow.next(step);
        if (next != null) {
            go(next);
            return;
        }
        finish();
    }

    private void back() {
        HackReportFlow.Step prev = flow.prev(step, askCategory);
        if (prev == null) {
            onClose();
            return;
        }
        go(prev);
    }

    private void go(HackReportFlow.Step to) {
        step = to;
        rebuildWidgets();
    }

    /** A hacked item goes on to the picker; anything else is sent now. */
    private void finish() {
        String comment = flow.comment().trim();
        if (flow.isItem()) {
            HackReportPickerScreen.open(parent, flow.category(), comment, flow.found(), flow.when(), flow.source(),
                flow.slots());
            return;
        }
        // Items picked on /bug go with any kind of report; with none, it is about the held item.
        List<Integer> slots = flow.slots().isEmpty() ? List.of(HackReportPacket.HELD) : flow.slots();
        DungeonTrainNet.sendToServer(new HackReportPacket(flow.category(), comment, "", "", flow.source(), slots));
        onClose();
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        renderBackground(g, mouseX, mouseY, partialTick);
        super.render(g, mouseX, mouseY, partialTick);
        int ly = promptTop();
        for (FormattedCharSequence line : this.font.split(prompt(), CONTENT_WIDTH)) {
            g.drawCenteredString(this.font, line, this.width / 2, ly, 0xFFFFFF);
            ly += this.font.lineHeight + 2;
        }
        String picked = switch (step) {
            case CATEGORY -> flow.category();
            case FOUND -> flow.found();
            case WHEN -> flow.when();
            case COMMENT -> "";
        };
        int idx = tokens.indexOf(picked);
        if (idx >= 0 && idx < options.length) outline(g, options[idx]);
        if (step == HackReportFlow.Step.WHEN && options.length > 0) drawNote(g, options[options.length - 1]);
        if (commentBox != null && commentBox.getValue().isEmpty()) drawRequiredHint(g, commentBox);
    }

    /**
     * "How did you get it? (required)" in red inside the empty box. Drawn here rather than as the box's hint,
     * which vanilla hides while the box has focus, and the box opens focused.
     */
    private void drawRequiredHint(GuiGraphics g, EditBox box) {
        Component hint = Component.translatable(flow.isItem()
            ? "screen.dungeontrain.hack_report.comment.hint" : "screen.dungeontrain.hack_report.comment.hint_other");
        int y = box.getY() + (box.getHeight() - this.font.lineHeight) / 2 + 1;
        g.drawString(this.font, hint, box.getX() + 4 + this.font.width("_") + 2, y, REQUIRED_COLOR);
    }

    /** "All drifting carriage (echo) interactions are recorded, so we will verify this." under the options. */
    private void drawNote(GuiGraphics g, Button last) {
        String key = HackFound.ECHO.equals(flow.found())
            ? "screen.dungeontrain.hack_report.when.note.echo" : "screen.dungeontrain.hack_report.when.note.carriage";
        int y = last.getY() + last.getHeight() + 6;
        for (FormattedCharSequence line : this.font.split(Component.translatable(key), CONTENT_WIDTH)) {
            g.drawCenteredString(this.font, line, this.width / 2, y, NOTE_COLOR);
            y += this.font.lineHeight + 1;
        }
    }

    private static void outline(GuiGraphics g, Button b) {
        int x1 = b.getX() - 1;
        int y1 = b.getY() - 1;
        int x2 = b.getX() + b.getWidth() + 1;
        int y2 = b.getY() + b.getHeight() + 1;
        g.fill(x1, y1, x2, y1 + 1, SELECT_COLOR);
        g.fill(x1, y2 - 1, x2, y2, SELECT_COLOR);
        g.fill(x1, y1, x1 + 1, y2, SELECT_COLOR);
        g.fill(x2 - 1, y1, x2, y2, SELECT_COLOR);
    }

    @Override
    public void onClose() {
        if (this.minecraft != null) this.minecraft.setScreen(parent);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
