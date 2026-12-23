package games.brennan.dungeontrain.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.options.OptionsScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.Difficulty;

import java.util.ArrayList;
import java.util.List;

/**
 * "Change difficulty to X?" — shown before a difficulty change commits (see
 * {@code DifficultyChangeConfirmEvents}).
 *
 * <p>In a singleplayer run it offers <b>Save for next run</b> and <b>Abandon this run</b>
 * ({@link DifficultyChangeConfirmClient}). On a dedicated server it offers <b>Change at next
 * restart</b>: the run in progress never changes difficulty. Only the Train Editor, which is not a run,
 * still offers <b>Change difficulty</b> in place. With {@code difficultyIsolatedStash} on, the loss
 * lines say what switching profiles costs.</p>
 *
 * <p>Drawn with the same vanilla tooltip frame as {@link FreePlayConfirmScreen} so the two
 * confirmations read as one family of prompt. Cancel (or ESC) returns to {@link #parent()} — for the
 * Options screen that re-runs its {@code init()}, which rebuilds the Difficulty button from the
 * level's real difficulty, so a cancelled change visually snaps back on its own.</p>
 */
public final class DifficultyChangeConfirmScreen extends Screen {

    // Vanilla tooltip palette (matches FreePlayConfirmScreen's frame).
    private static final int FRAME_BG = 0xF0100010;
    private static final int FRAME_BORDER_TOP = 0x505000FF;
    private static final int FRAME_BORDER_BOTTOM = 0x5028007F;

    private static final int TITLE_WARN = 0xFFFF7B5B;
    private static final int COLOUR_BODY = 0xFFE0E0E0;
    private static final int COLOUR_LOSS = 0xFFFF7B5B;
    private static final int COLOUR_NOTE = 0xFFB8B8B8;
    private static final int COLOUR_SEPARATOR = 0x40FFFFFF;

    /** Wide enough that the longest translation still fits a 240-high screen, the default window's. */
    private static final int MAX_PANEL_W = 300;
    private static final int PADDING = 12;
    private static final int LINE_GAP = 1;
    private static final int SECTION_GAP = 7;
    private static final int TITLE_SEP_GAP = 6;
    private static final int BUTTON_H = 20;
    private static final int BUTTON_GAP = 4;

    private final Screen parent;
    private final Difficulty from;
    private final Difficulty to;
    private final boolean targetEmpty;
    private final boolean isolated;
    /** A singleplayer run: abandoning is on offer and "change in place" is not. */
    private final boolean runWorld;
    /** An integrated server: this client creates the next world, so "save for next run" means something. */
    private final boolean singleplayer;
    private boolean responded = false;

    // Layout, computed in init() and reused by render().
    private int panelX, panelY, panelW, panelH;
    private int titleRelY, bodyRelY, lossRelY, noteRelY;
    private List<FormattedCharSequence> bodyLines = List.of();
    private List<FormattedCharSequence> lossLines = List.of();
    private List<FormattedCharSequence> noteLines = List.of();

    public DifficultyChangeConfirmScreen(Screen parent, Difficulty from, Difficulty to, boolean targetEmpty,
                                         boolean isolated, boolean runWorld, boolean singleplayer) {
        super(Component.translatable("gui.dungeontrain.difficulty_confirm.title", to.getDisplayName()));
        this.parent = parent;
        this.from = from;
        this.to = to;
        this.targetEmpty = targetEmpty;
        this.isolated = isolated;
        this.runWorld = runWorld;
        this.singleplayer = singleplayer;
    }

    /** One answer: its label, what it does, and whether this world keeps its difficulty. */
    private record Choice(String key, Runnable action, boolean declines) {}

    /** The answers on offer here, in button order (Cancel is always added last). */
    private List<Choice> choices() {
        List<Choice> out = new ArrayList<>();
        if (!singleplayer) {
            // A dedicated server: nothing changes in this run; the server takes it at its next restart.
            out.add(new Choice("gui.dungeontrain.difficulty_confirm.next_restart",
                    () -> DifficultyChangeConfirmClient.queueForRestart(), true));
            return out;
        }
        out.add(new Choice("gui.dungeontrain.difficulty_confirm.next_run",
                () -> DifficultyChangeConfirmClient.saveForNextRun(to), true));
        if (runWorld) {
            out.add(new Choice("gui.dungeontrain.difficulty_confirm.abandon",
                    () -> DifficultyChangeConfirmClient.abandonFor(to, this), true));
        } else {
            // The Train Editor: not a run, so it may still change in place.
            out.add(new Choice("gui.dungeontrain.difficulty_confirm.change",
                    () -> DifficultyChangeConfirmClient.applyNow(to), false));
        }
        return out;
    }

    /** The screen the prompt was opened over — restored when it closes. */
    public Screen parent() {
        return parent;
    }

    @Override
    protected void init() {
        panelW = Math.min(MAX_PANEL_W, this.width - 40);
        int innerW = panelW - 2 * PADDING;
        int lh = this.font.lineHeight;

        bodyLines = this.font.split(Component.translatable(!singleplayer
                ? "gui.dungeontrain.difficulty_confirm.body_server"
                : runWorld
                ? "gui.dungeontrain.difficulty_confirm.body_run"
                : "gui.dungeontrain.difficulty_confirm.body"), innerW);

        // Perks are only named while they are on (PerksGate), and so is the Dungeon Chest, which needs them.
        String perks = games.brennan.dungeonperks.perks.PerksGate.isOnClient() ? "_perks" : "";
        List<FormattedCharSequence> loss = new ArrayList<>();
        if (!singleplayer) {
            if (isolated) {
                loss.addAll(this.font.split(Component.translatable(
                    "gui.dungeontrain.difficulty_confirm.loss_server" + perks, to.getDisplayName(), from.getDisplayName()), innerW));
            }
        } else if (runWorld) {
            // Abandoning ends this run for real: say so before anything about gear.
            loss.addAll(this.font.split(Component.translatable(
                "gui.dungeontrain.difficulty_confirm.abandon_dies", from.getDisplayName(), to.getDisplayName()), innerW));
            if (isolated) {
                loss.addAll(this.font.split(
                    Component.translatable("gui.dungeontrain.difficulty_confirm.loss_run" + perks), innerW));
                if (targetEmpty) {
                    loss.addAll(this.font.split(Component.translatable(
                        "gui.dungeontrain.difficulty_confirm.empty", to.getDisplayName()), innerW));
                }
            }
        } else if (isolated) {
            // The Train Editor, changed in place: the Ender Chest swaps, and this world's loot goes too
            // (DifficultyWorldLootEvents). Carried gear stays on the player.
            loss.addAll(this.font.split(Component.translatable("gui.dungeontrain.difficulty_confirm.loss" + perks), innerW));
            loss.addAll(this.font.split(
                Component.translatable("gui.dungeontrain.difficulty_confirm.world_loot"), innerW));
        }
        lossLines = List.copyOf(loss);

        noteLines = isolated && singleplayer && runWorld
            ? this.font.split(
                Component.translatable("gui.dungeontrain.difficulty_confirm.kept" + perks, from.getDisplayName()), innerW)
            : this.font.split(Component.translatable("gui.dungeontrain.difficulty_confirm.stats" + perks), innerW);
        List<Choice> choices = choices();

        int y = PADDING;
        titleRelY = y;   y += lh + TITLE_SEP_GAP;
        bodyRelY = y;    y += bodyLines.size() * (lh + LINE_GAP) + SECTION_GAP;
        lossRelY = y;    y += lossLines.size() * (lh + LINE_GAP) + SECTION_GAP;
        noteRelY = y;    y += noteLines.size() * (lh + LINE_GAP) + SECTION_GAP;
        int buttonsRelY = y;
        y += (choices.size() + 1) * (BUTTON_H + BUTTON_GAP) - BUTTON_GAP + PADDING;
        panelH = y;

        panelX = (this.width - panelW) / 2;
        panelY = (this.height - panelH) / 2;

        int by = panelY + buttonsRelY;
        for (Choice choice : choices) {
            addRenderableWidget(Button.builder(Component.translatable(choice.key()), b -> respond(choice))
                .bounds(panelX + PADDING, by, innerW, BUTTON_H).build());
            by += BUTTON_H + BUTTON_GAP;
        }
        addRenderableWidget(Button.builder(
                Component.translatable("gui.dungeontrain.difficulty_confirm.cancel"), b -> onClose())
            .bounds(panelX + PADDING, by, innerW, BUTTON_H).build());
    }

    /**
     * Act, then go back to the screen the prompt opened over — acting first so that screen shows
     * the remembered difficulty. "Abandon this run" opens its own confirmation, and that is left be.
     */
    private void respond(Choice choice) {
        if (responded) return;
        responded = true;
        choice.action().run();
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen == this) {
            if (choice.declines()) resyncVanillaButton();
            mc.setScreen(parent);
        }
    }

    /**
     * Showing a screen again does not re-run its {@code init()} in 1.21 — {@code Screen#init} only
     * repositions — so the vanilla Options screen's Difficulty button would keep the value the player
     * cycled to. When this world keeps its difficulty, put the button back on the one in force.
     * (Dungeon Train's own Options row rebuilds itself on return; see its {@code onReturn}.)
     */
    void resyncVanillaButton() {
        Minecraft mc = Minecraft.getInstance();
        if (!(parent instanceof OptionsScreen) || mc.level == null) return;
        for (GuiEventListener child : parent.children()) {
            if (child instanceof CycleButton<?> button && button.getValue() instanceof Difficulty) {
                @SuppressWarnings("unchecked")
                CycleButton<Difficulty> difficulty = (CycleButton<Difficulty>) button;
                difficulty.setValue(mc.level.getDifficulty());
            }
        }
    }

    @Override
    public void onClose() {
        if (!responded) {
            responded = true;
            DifficultyChangeConfirmClient.cancel();
            resyncVanillaButton();
        }
        // Back to where the player was, its Difficulty control showing what is actually in force.
        Minecraft.getInstance().setScreen(parent);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        drawFrame(g, panelX, panelY, panelX + panelW, panelY + panelH);

        int cx = panelX + panelW / 2;
        int lh = this.font.lineHeight;

        g.drawCenteredString(this.font, this.title, cx, panelY + titleRelY, TITLE_WARN);
        int sepY = panelY + titleRelY + lh + 2;
        g.fill(panelX + 10, sepY, panelX + panelW - 10, sepY + 1, COLOUR_SEPARATOR);

        int y = panelY + bodyRelY;
        for (FormattedCharSequence line : bodyLines) { g.drawCenteredString(this.font, line, cx, y, COLOUR_BODY); y += lh + LINE_GAP; }
        y = panelY + lossRelY;
        for (FormattedCharSequence line : lossLines) { g.drawCenteredString(this.font, line, cx, y, COLOUR_LOSS); y += lh + LINE_GAP; }
        y = panelY + noteRelY;
        for (FormattedCharSequence line : noteLines) { g.drawCenteredString(this.font, line, cx, y, COLOUR_NOTE); y += lh + LINE_GAP; }
    }

    /** Vanilla tooltip-style frame: dark fill + purple gradient border. */
    private static void drawFrame(GuiGraphics g, int x0, int y0, int x1, int y1) {
        g.fill(x0, y0, x1, y1, FRAME_BG);
        g.fill(x0, y0, x1, y0 + 1, FRAME_BORDER_TOP);
        g.fill(x0, y1 - 1, x1, y1, FRAME_BORDER_BOTTOM);
        g.fillGradient(x0, y0 + 1, x0 + 1, y1 - 1, FRAME_BORDER_TOP, FRAME_BORDER_BOTTOM);
        g.fillGradient(x1 - 1, y0 + 1, x1, y1 - 1, FRAME_BORDER_TOP, FRAME_BORDER_BOTTOM);
    }
}
