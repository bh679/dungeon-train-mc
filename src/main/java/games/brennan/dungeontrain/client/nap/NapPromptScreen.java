package games.brennan.dungeontrain.client.nap;

import games.brennan.dungeontrain.compat.BackpackContents;
import games.brennan.dungeontrain.net.DungeonTrainNet;
import games.brennan.dungeontrain.net.NapResponsePacket;
import games.brennan.dungeontrain.net.NapTryBackupPacket;
import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.tooltip.TooltipRenderUtil;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.ArrayList;
import java.util.List;

/**
 * "You feel comfortable here." The nap prompt a natural bed offers ({@code nap/NapBedEvents}), in its
 * daytime or night copy. Main Menu saves and quits, but asks once more first when the relay has no
 * backup of the player ({@link NapLeaveGate}); Stay awake / Wake up. (or Escape) carries on.
 *
 * <p>That confirmation says why (the relay can't be reached, or internet features are off), lays out
 * everything the player carries (inventory, armour, offhand) and offers Try Online Backup when one could
 * work, trying again quietly by itself too. Hovering its Back suggests an Ender Chest, the way to carry
 * things into the next life. Once the relay takes a backup it gives way to the success page: the same
 * items going green, until Continue leaves (or Escape goes back).</p>
 *
 * <p>The world fades out behind it over its first {@value #FADE_MS} ms, to 95% black, or fully black
 * when the player is already asleep. The final Main Menu hides the buttons and fades the rest of the
 * way to black over {@value #EXIT_FADE_MS} ms before the answer goes to the server.</p>
 */
public final class NapPromptScreen extends Screen {

    private static final int COLOUR_TITLE = 0xFFFFFFFF;
    private static final int COLOUR_BODY = 0xFFA0A0A0;
    private static final int COLOUR_WARNING = 0xFFFFC857;
    private static final int COLOUR_SUCCESS = 0xFF6FE36F;
    private static final int TEXT_WIDTH = 300;
    private static final int BUTTON_W = 150;
    /** The widest the whole button row gets. */
    private static final int ROW_WIDTH = 340;
    private static final int BUTTON_H = 20;
    private static final int BUTTON_GAP = 8;
    private static final int LINE_GAP = 2;
    private static final int SECTION_GAP = 14;
    /** The item grid: one inventory-sized slot per carried stack, at most this many across. */
    private static final int SLOT = 18;
    private static final int GRID_MAX_COLS = 12;
    private static final int COLOUR_SLOT = 0x60000000;
    private static final int COLOUR_SLOT_EDGE = 0x40FFFFFF;
    /** The Back hint's tooltip: an Ender Chest icon, then the line, padded like a vanilla tooltip. */
    private static final ItemStack ENDER_CHEST = new ItemStack(Items.ENDER_CHEST);
    private static final int HINT_PAD = 4, HINT_ICON = 16, HINT_ICON_GAP = 4, HINT_Z = 400;

    /** On the success page the slots go green one after another, each over GREEN_SLOT_MS, all within GREEN_MS. */
    private static final long GREEN_MS = 600L, GREEN_SLOT_MS = 150L;
    private static final int GREEN_RGB = 0x3FBF3F, GREEN_SLOT_ALPHA = 0xB0, GREEN_ITEM_ALPHA = 0x28;

    private static final long FADE_MS = 1000L;
    private static final float FADE_AWAKE = 0.95F;
    private static final float FADE_ASLEEP = 1.0F;
    private static final long EXIT_FADE_MS = 2000L;
    /** Black held after saying yes while the server saves; the screen gives up if no answer comes. */
    private static final long EXIT_HOLD_MS = 10000L;

    /** The bed prompt, the confirmation without a backup, and the news that one landed while it was up. */
    private enum Page { PROMPT, NOT_BACKED_UP, BACKED_UP }

    private final String prefix;
    private final long openedAt = Util.getMillis();
    private float fadeTarget = FADE_AWAKE;
    private boolean responded = false;
    private Page page = Page.PROMPT;
    private long pageShownAt = openedAt;
    /** Internet features are off, so there is no backup and no point in trying one. */
    private final boolean internetOff;
    /** A backup is on its way to the relay, and whether the relay has one. */
    private boolean backupPending;
    private boolean backedUp = false;
    /** When the last backup's answer came, or the confirmation opened: the quiet retry counts from here. */
    private long retryFrom = openedAt;
    /** When Main Menu or Try Online Backup was pressed and began waiting for that backup; -1 when not waiting. */
    private long waitStartedAt = -1L;
    /** When the final Main Menu was pressed; -1 until then. */
    private long exitStartedAt = -1L;
    /** The overlay's alpha at that moment, the exit fade's start. */
    private float exitFrom = 0.0F;
    private List<FormattedCharSequence> titleLines = List.of();
    private List<FormattedCharSequence> bodyLines = List.of();
    private int titleColour = COLOUR_TITLE;
    private int textTop;
    /** What the player carries, shown on the pages after the first prompt. */
    private List<ItemStack> carried = List.of();
    private int gridCols;
    private int gridTop;
    /** The confirmation's Back button, whose hover shows the Ender Chest hint; null on the other pages. */
    private Button backButton;

    public NapPromptScreen(boolean night, boolean backingUp) {
        super(Component.translatable(keyPrefix(night) + "title"));
        this.prefix = keyPrefix(night);
        this.internetOff = !backingUp;
        this.backupPending = backingUp;
    }

    private static String keyPrefix(boolean night) {
        return "gui.dungeontrain.nap." + (night ? "night." : "day.");
    }

    @Override
    protected void init() {
        if (this.minecraft != null && this.minecraft.player != null && this.minecraft.player.isSleeping()) {
            fadeTarget = FADE_ASLEEP;
        }
        int width = Math.min(TEXT_WIDTH, this.width - 40);
        carried = page == Page.PROMPT ? List.of() : carriedItems();
        titleColour = switch (page) {
            case PROMPT -> COLOUR_TITLE;
            case NOT_BACKED_UP -> COLOUR_WARNING;
            case BACKED_UP -> COLOUR_SUCCESS;
        };
        titleLines = this.font.split(titleText(), width);
        bodyLines = switch (page) {
            case PROMPT -> this.font.split(Component.translatable(prefix + "body"), width);
            case NOT_BACKED_UP -> this.font.split(Component.translatable("gui.dungeontrain.nap.continue"), width);
            case BACKED_UP -> List.of();
        };
        int lh = this.font.lineHeight + LINE_GAP;
        gridCols = Math.max(1, Math.min(carried.size(), Math.min(GRID_MAX_COLS, width / SLOT)));
        int gridRows = carried.isEmpty() ? 0 : (carried.size() + gridCols - 1) / gridCols;
        int gridH = gridRows * SLOT;
        int blockH = titleLines.size() * lh + SECTION_GAP
            + (bodyLines.isEmpty() ? 0 : bodyLines.size() * lh + SECTION_GAP)
            + (gridRows == 0 ? 0 : gridH + SECTION_GAP) + BUTTON_H;
        textTop = (this.height - blockH) / 2;
        gridTop = textTop + titleLines.size() * lh + SECTION_GAP;
        int buttonY = textTop + blockH - BUTTON_H;
        backButton = null;
        List<Button> row = switch (page) {
            case PROMPT -> promptButtons();
            case NOT_BACKED_UP -> confirmationButtons();
            case BACKED_UP -> List.of(button(CommonComponents.GUI_CONTINUE, this::startExitFade));
        };
        int buttonW = Math.min(BUTTON_W, (Math.min(ROW_WIDTH, this.width - 40) - BUTTON_GAP * (row.size() - 1)) / row.size());
        int x = (this.width - buttonW * row.size() - BUTTON_GAP * (row.size() - 1)) / 2;
        for (Button button : row) {
            button.setRectangle(buttonW, BUTTON_H, x, buttonY);
            x += buttonW + BUTTON_GAP;
            if (!exiting()) addRenderableWidget(button);
        }
    }

    private Component titleText() {
        return switch (page) {
            case PROMPT -> lines(prefix + "title", prefix + "question");
            case NOT_BACKED_UP -> lines("gui.dungeontrain.nap." + (internetOff ? "internet_off" : "unreachable"),
                "gui.dungeontrain.nap.saved_locally");
            case BACKED_UP -> Component.translatable("gui.dungeontrain.nap.backed_up");
        };
    }

    private static Component lines(String first, String second) {
        return Component.translatable(first).append("\n").append(Component.translatable(second));
    }

    private List<Button> promptButtons() {
        Button mainMenu = button("gui.dungeontrain.nap.main_menu", this::pressLeave);
        mainMenu.active = !waiting();
        return List.of(mainMenu, button(prefix + "decline", () -> respond(false)));
    }

    private List<Button> confirmationButtons() {
        Button mainMenu = button("gui.dungeontrain.nap.main_menu", this::startExitFade);
        backButton = button(CommonComponents.GUI_BACK, () -> showPage(Page.PROMPT));
        if (internetOff) return List.of(mainMenu, backButton);
        Button tryBackup = button("gui.dungeontrain.nap.try_backup", this::pressTryBackup);
        tryBackup.active = !waiting();
        return List.of(mainMenu, tryBackup, backButton);
    }

    private static Button button(String key, Runnable onPress) {
        return button(Component.translatable(key), onPress);
    }

    private static Button button(Component label, Runnable onPress) {
        return Button.builder(label, b -> onPress.run()).build();
    }

    /** Every non-empty stack the player carries: main inventory and hotbar, armour, offhand, then the backpack. */
    private List<ItemStack> carriedItems() {
        if (this.minecraft == null || this.minecraft.player == null) return List.of();
        Inventory inv = this.minecraft.player.getInventory();
        List<ItemStack> out = new ArrayList<>();
        for (List<ItemStack> part : List.of(inv.items, inv.armor, inv.offhand)) {
            for (ItemStack stack : part) {
                if (!stack.isEmpty()) out.add(stack.copy());
            }
        }
        out.addAll(BackpackContents.stacks(this.minecraft.player));
        return List.copyOf(out);
    }

    private boolean waiting() {
        return waitStartedAt >= 0L;
    }

    /** How a backup went. One that lands while the confirmation is up turns it into the success page. */
    void backupResult(boolean stored) {
        backupPending = false;
        retryFrom = Util.getMillis();
        if (!stored) return;
        backedUp = true;
        if (page == Page.NOT_BACKED_UP) showPage(Page.BACKED_UP);
    }

    /** Try Online Backup: wait for a backup, the one still on its way or else a new one. */
    private void pressTryBackup() {
        if (exiting() || waiting()) return;
        requestBackup();
        pressLeave();
    }

    /** Ask the server for another backup, unless one is still on its way. */
    private void requestBackup() {
        if (backedUp || backupPending) return;
        backupPending = true;
        DungeonTrainNet.sendToServer(new NapTryBackupPacket());
    }

    /** A press that needs the player backed up, then each tick while it waits for that ({@link NapLeaveGate}). */
    private void pressLeave() {
        if (exiting()) return;
        long now = Util.getMillis();
        long limit = page == Page.NOT_BACKED_UP ? NapLeaveGate.TRY_BACKUP_WAIT_MS : NapLeaveGate.MAIN_MENU_WAIT_MS;
        switch (NapLeaveGate.step(backedUp, backupPending, waiting() ? now - waitStartedAt : 0L, limit)) {
            case LEAVE -> startExitFade();
            case CONFIRM -> showPage(Page.NOT_BACKED_UP);
            case WAIT -> {
                if (waiting()) return;
                waitStartedAt = now;
                rebuildWidgets();
            }
        }
    }

    private boolean exiting() {
        return exitStartedAt >= 0L;
    }

    /** The final Main Menu: buttons gone, then the fade to full black, then the answer ({@link #tick}). */
    private void startExitFade() {
        if (exiting() || responded) return;
        waitStartedAt = -1L;
        exitFrom = overlayAlpha();
        exitStartedAt = Util.getMillis();
        clearWidgets();
    }

    @Override
    public void tick() {
        super.tick();
        if (waiting()) pressLeave();
        if (page == Page.NOT_BACKED_UP && !internetOff && !exiting()
            && NapLeaveGate.retryDue(backupPending, Util.getMillis() - retryFrom)) requestBackup();
        if (!exiting()) return;
        long elapsed = Util.getMillis() - exitStartedAt;
        if (!responded && elapsed >= EXIT_FADE_MS) {
            // Stays up, black, until the server's NapSavedPacket leaves the world.
            responded = true;
            DungeonTrainNet.sendToServer(new NapResponsePacket(true));
        } else if (responded && elapsed >= EXIT_FADE_MS + EXIT_HOLD_MS && this.minecraft != null) {
            // The server refused (the bed broke, monsters came): back to the game.
            this.minecraft.setScreen(null);
        }
    }

    /** The overlay's current alpha, 0..1. */
    private float overlayAlpha() {
        if (exiting()) {
            float t = Mth.clamp((Util.getMillis() - exitStartedAt) / (float) EXIT_FADE_MS, 0.0F, 1.0F);
            return Mth.lerp(t, exitFrom, 1.0F);
        }
        float t = Mth.clamp((Util.getMillis() - openedAt) / (float) FADE_MS, 0.0F, 1.0F);
        return fadeTarget * t;
    }

    private void showPage(Page next) {
        if (exiting()) return;
        waitStartedAt = -1L;
        if (next != page) {
            page = next;
            pageShownAt = Util.getMillis();
            if (next == Page.NOT_BACKED_UP) retryFrom = pageShownAt;
        }
        rebuildWidgets();
    }

    /** The world fades to black behind the prompt instead of vanilla's blur. */
    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        int alpha = Math.round(overlayAlpha() * 255.0F);
        g.fill(0, 0, this.width, this.height, alpha << 24);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        if (exiting()) return;
        int lh = this.font.lineHeight + LINE_GAP;
        int y = textTop;
        for (FormattedCharSequence line : titleLines) {
            g.drawCenteredString(this.font, line, this.width / 2, y, titleColour);
            y += lh;
        }
        y += SECTION_GAP;
        if (!carried.isEmpty()) {
            int rows = (carried.size() + gridCols - 1) / gridCols;
            y = gridTop + rows * SLOT + SECTION_GAP;
        }
        // On the confirmation the body is its question, in the title's colour, under the items.
        int bodyColour = page == Page.NOT_BACKED_UP ? COLOUR_WARNING : COLOUR_BODY;
        for (FormattedCharSequence line : bodyLines) {
            g.drawCenteredString(this.font, line, this.width / 2, y, bodyColour);
            y += lh;
        }
        renderCarried(g, mouseX, mouseY);
        if (backButton != null && backButton.isHovered()) renderBackHint(g, mouseX, mouseY);
    }

    /** "Find an Ender Chest…" beside the cursor, with the chest's icon: kept on screen. */
    private void renderBackHint(GuiGraphics g, int mouseX, int mouseY) {
        Component text = Component.translatable("gui.dungeontrain.nap.warning_back_hint");
        int w = HINT_ICON + HINT_ICON_GAP + this.font.width(text);
        int h = HINT_ICON;
        int x = Math.min(mouseX + 12, this.width - w - HINT_PAD - 2);
        int y = Math.max(HINT_PAD + 2, mouseY - h - 12);
        g.pose().pushPose();
        g.pose().translate(0, 0, HINT_Z);
        TooltipRenderUtil.renderTooltipBackground(g, x, y, w, h, 0);
        g.renderItem(ENDER_CHEST, x, y);
        g.drawString(this.font, text, x + HINT_ICON + HINT_ICON_GAP, y + (h - this.font.lineHeight) / 2 + 1, 0xFFFFFFFF);
        g.pose().popPose();
    }

    /** The grid of carried items, centred, with the hovered stack's tooltip; green on the success page. */
    private void renderCarried(GuiGraphics g, int mouseX, int mouseY) {
        if (carried.isEmpty()) return;
        int rows = (carried.size() + gridCols - 1) / gridCols;
        ItemStack hovered = ItemStack.EMPTY;
        for (int i = 0; i < carried.size(); i++) {
            int row = i / gridCols;
            // The last row may be short: centre it on its own.
            int inRow = row == rows - 1 ? carried.size() - row * gridCols : gridCols;
            int x = this.width / 2 - inRow * SLOT / 2 + (i % gridCols) * SLOT;
            int y = gridTop + row * SLOT;
            g.fill(x, y, x + SLOT, y + SLOT, COLOUR_SLOT_EDGE);
            g.fill(x + 1, y + 1, x + SLOT - 1, y + SLOT - 1, COLOUR_SLOT);
            float green = greenness(i);
            if (green > 0.0F) g.fill(x + 1, y + 1, x + SLOT - 1, y + SLOT - 1, green(GREEN_SLOT_ALPHA, green));
            ItemStack stack = carried.get(i);
            g.renderItem(stack, x + 1, y + 1);
            if (green > 0.0F) g.fill(RenderType.guiOverlay(), x + 1, y + 1, x + SLOT - 1, y + SLOT - 1, green(GREEN_ITEM_ALPHA, green));
            g.renderItemDecorations(this.font, stack, x + 1, y + 1);
            if (mouseX >= x && mouseX < x + SLOT && mouseY >= y && mouseY < y + SLOT) hovered = stack;
        }
        if (!hovered.isEmpty()) g.renderTooltip(this.font, hovered, mouseX, mouseY);
    }

    /** How green slot {@code i} is, 0..1: always 0 away from the success page. */
    private float greenness(int i) {
        if (page != Page.BACKED_UP) return 0.0F;
        float start = (GREEN_MS - GREEN_SLOT_MS) * i / (float) Math.max(1, carried.size() - 1);
        return Mth.clamp((Util.getMillis() - pageShownAt - start) / GREEN_SLOT_MS, 0.0F, 1.0F);
    }

    private static int green(int alpha, float strength) {
        return Math.round(alpha * strength) << 24 | GREEN_RGB;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    /** Escape goes back to the prompt first, then says no; it does nothing once the exit fade has begun. */
    @Override
    public void onClose() {
        if (exiting()) return;
        if (page != Page.PROMPT) {
            showPage(Page.PROMPT);
            return;
        }
        respond(false);
    }

    /**
     * Pushed aside by another screen without an answer, even mid exit fade: that is a no, so the server
     * isn't left waiting and nothing is deleted unless the fade ran to the end.
     */
    @Override
    public void removed() {
        if (!responded) {
            responded = true;
            DungeonTrainNet.sendToServer(new NapResponsePacket(false));
        }
    }

    private void respond(boolean accepted) {
        if (responded) return;
        responded = true;
        DungeonTrainNet.sendToServer(new NapResponsePacket(accepted));
        // Main Menu waits for the server's NapSavedPacket to leave; until then the screen just closes.
        if (this.minecraft != null) this.minecraft.setScreen(null);
    }
}
