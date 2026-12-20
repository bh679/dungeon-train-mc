package games.brennan.dungeontrain.client.menu;

import games.brennan.dungeontrain.config.ClientDisplayConfig;
import games.brennan.dungeontrain.registry.ModBlocks;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;

import java.util.List;

/**
 * "Board a new train?": the step before a new run starts where perks are on. A new run starts with
 * nothing, and wipes the Ender Chest ({@code LoseAllOnDeath#wipeEnderChest}), so the screen shows what
 * would go and the one way to keep it, laid out like {@link AbandonConfirmScreen}:
 * <ul>
 *   <li><b>left, gold</b>: only the Dungeon Chest keeps things between runs. Its button, <i>Go back</i>,
 *       changes nothing.</li>
 *   <li><b>right, red</b>: the new run starts empty, with what is carried and what is in the Ender Chest
 *       laid out below, most valuable first. Its button goes on.</li>
 * </ul>
 * The red button takes ten seconds to arm ({@link ConfirmCountdown}), unless the player turned the
 * countdowns off ({@link ClientDisplayConfig#isConfirmCountdowns}). Hovering it washes the screen red
 * and sets the items alight. Opened only when there is something to lose ({@link NewRunWarning}).
 */
@OnlyIn(Dist.CLIENT)
public final class NewRunConfirmScreen extends Screen {

    private static final int TEXT_MARGIN = 16;
    private static final int CARD_GAP = 8;
    private static final int MIN_CARD_W = 150;
    private static final int MAX_CARD_W = 210;
    private static final int MAX_STACKED_W = 320;
    private static final int GRID_COLS = 8;
    private static final int TITLE_GAP = 6;
    private static final int EDGE = 4;

    private static final int WHITE = 0xFFFFFF;
    private static final int RED = 0xFF6060;
    private static final int GREY = 0xA0A0A0;
    private static final int LIGHT = 0xE0E0E0;
    private static final int GOLD = 0xFFD860;
    private static final int GOLD_BORDER = 0xC0FFD860;
    private static final int RED_BORDER = 0xC0FF6060;

    private static final int WASH_RGB = 0xB00000;
    private static final int WASH_MAX_ALPHA = 0x90;
    private static final float WASH_FADE_MS = 400F;

    private static final Component KEEP = Component.translatable("gui.dungeontrain.new_run_confirm.keep");
    private static final Component KEEP_BODY = Component.translatable("gui.dungeontrain.new_run_confirm.keep_body");
    private static final Component LOSS = Component.translatable("gui.dungeontrain.new_run_confirm.loss");
    /** Instead of {@link #LOSS} while older Ender Chest items are safe: the grids show all that goes. */
    private static final Component LOSS_SHOWN = Component.translatable("gui.dungeontrain.new_run_confirm.loss_shown");
    private static final Component ON_YOU = Component.translatable("gui.dungeontrain.new_run_confirm.on_you");
    private static final Component ENDER_CHEST = Component.translatable("gui.dungeontrain.new_run_confirm.ender_chest");

    private final Screen lastScreen;
    private final List<ItemStack> carried;
    private final List<ItemStack> enderChest;
    /** Ender Chest items from before perks that this run does not take. */
    private final int safe;
    private final Runnable proceed;
    /** Here, not on the button: a resize rebuilds the buttons and must not restart the wait. */
    private final ConfirmCountdown countdown;
    private final Runnable onBack;
    /** Leaving a finished run (Main Menu, Quit) rather than boarding the next one. */
    private final boolean leaving;
    private AbandonTextBox titleBox;
    private AbandonCard keep;
    private AbandonCard fatal;
    private Button board;
    private float wash;
    private long lastWashMs = -1;

    /**
     * @param lastScreen where the new run was asked for; Go back returns there, untouched
     * @param leaving    worded for leaving a finished run (Main Menu, Quit) instead of boarding the next
     * @param carried    what the player carries
     * @param enderChest what would go from their Ender Chest
     * @param safe       how many older items in it stay
     * @param waitMs     how long the red button counts down first; 0 for no wait
     * @param proceed    the new run itself, run once confirmed, with {@code lastScreen} back up first
     * @param onBack     run when the player backs out, after {@code lastScreen} is back up
     */
    public NewRunConfirmScreen(Screen lastScreen, boolean leaving, List<ItemStack> carried, List<ItemStack> enderChest,
                               int safe, long waitMs, Runnable proceed, Runnable onBack) {
        super(Component.translatable(leaving ? "gui.dungeontrain.new_run_confirm.title_leave"
                : "gui.dungeontrain.new_run_confirm.title"));
        this.leaving = leaving;
        this.lastScreen = lastScreen;
        this.carried = List.copyOf(carried);
        this.enderChest = List.copyOf(enderChest);
        this.safe = safe;
        this.countdown = new ConfirmCountdown(Util.getMillis(), waitMs);
        this.proceed = proceed;
        this.onBack = onBack;
    }

    @Override
    protected void init() {
        int room = this.width - 2 * TEXT_MARGIN;
        boolean stacked = (room - CARD_GAP) / 2 < MIN_CARD_W;
        int cardW = stacked ? Math.min(MAX_STACKED_W, room) : Math.min(MAX_CARD_W, (room - CARD_GAP) / 2);

        titleBox = AbandonTextBox.of(this.font, room, ItemStack.EMPTY, this.title, WHITE);
        keep = new AbandonCard(this.font, cardW, GOLD_BORDER)
                .text(new ItemStack(ModBlocks.DUNGEON_CHEST_ITEM.get()), KEEP, GOLD)
                .text(ItemStack.EMPTY, KEEP_BODY, LIGHT);
        if (safe > 0) {
            keep.text(new ItemStack(Items.ENDER_CHEST),
                    Component.translatable("gui.dungeontrain.new_run_confirm.older_safe", safe), GOLD);
        }
        fatal = new AbandonCard(this.font, cardW, RED_BORDER).text(ItemStack.EMPTY, safe > 0 ? LOSS_SHOWN : LOSS, RED);

        AbandonInventoryGrid onYou = AbandonInventoryGrid.of(carried);
        AbandonInventoryGrid inChest = AbandonInventoryGrid.of(enderChest);
        int grids = (onYou != null ? 1 : 0) + (inChest != null ? 1 : 0);
        int labels = grids * 12; // a label line and its gap per grid
        int above = titleBox.height() + TITLE_GAP + (stacked ? keep.naturalHeight() + CARD_GAP : 0);
        int rowsRoom = this.height - 2 * EDGE - above - fatal.baseHeight() - grids * AbandonCard.GAP - labels;
        int rowsEach = grids == 0 ? 0 : Math.max(1, rowsRoom / AbandonInventoryGrid.SLOT / grids);
        int cols = Math.min(GRID_COLS, fatal.innerWidth() / AbandonInventoryGrid.SLOT);
        if (onYou != null && onYou.layout(cols, rowsEach)) fatal.grid(ON_YOU, GREY, onYou);
        if (inChest != null && inChest.layout(cols, rowsEach)) fatal.grid(ENDER_CHEST, GREY, inChest);

        layoutCards(stacked, cardW);
    }

    private void layoutCards(boolean stacked, int cardW) {
        int keepH = keep.naturalHeight();
        int fatalH = fatal.naturalHeight();
        if (!stacked) keepH = fatalH = Math.max(keepH, fatalH);
        int cardsH = stacked ? keepH + CARD_GAP + fatalH : keepH;
        int y = Math.max(EDGE, (this.height - titleBox.height() - TITLE_GAP - cardsH) / 2);

        titleBox.place((this.width - titleBox.width()) / 2, y);
        y += titleBox.height() + TITLE_GAP;
        if (stacked) {
            int x = (this.width - cardW) / 2;
            keep.place(x, y, keepH);
            fatal.place(x, y + keepH + CARD_GAP, fatalH);
        } else {
            int x = (this.width - (2 * cardW + CARD_GAP)) / 2;
            keep.place(x, y, keepH);
            fatal.place(x + cardW + CARD_GAP, y, fatalH);
        }
        addButtons(cardW);
    }

    private void addButtons(int cardW) {
        int w = cardW - 2 * AbandonCard.PAD;
        this.addRenderableWidget(Button.builder(
                        Component.translatable("gui.dungeontrain.new_run_confirm.back"),
                        b -> this.onClose())
                .bounds(keep.x() + AbandonCard.PAD, keep.buttonY(), w, AbandonCard.BUTTON_H).build());
        board = this.addRenderableWidget(new ConfirmCountdownButton(
                fatal.x() + AbandonCard.PAD, fatal.buttonY(), w, AbandonCard.BUTTON_H,
                Component.translatable(leaving ? "gui.dungeontrain.new_run_confirm.yes_leave"
                        : "gui.dungeontrain.new_run_confirm.yes"),
                countdown, this::proceedNow));
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.renderBackground(g, mouseX, mouseY, partialTick);
        updateWash();
        int alpha = Math.round(wash * WASH_MAX_ALPHA);
        if (alpha > 0) g.fill(0, 0, this.width, this.height, (alpha << 24) | WASH_RGB);
        titleBox.render(g, this.font);
        keep.render(g, 0F);
        fatal.render(g, wash);
    }

    private void updateWash() {
        long now = Util.getMillis();
        float step = lastWashMs < 0 ? 0F : (now - lastWashMs) / WASH_FADE_MS;
        lastWashMs = now;
        boolean hot = board != null && board.isHovered();
        wash = hot ? Math.min(1F, wash + step) : Math.max(0F, wash - step);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        fatal.renderTooltip(g, mouseX, mouseY);
    }

    /** Escape and Go back land in the same place: where the new run was asked for. */
    @Override
    public void onClose() {
        Minecraft.getInstance().setScreen(lastScreen);
        onBack.run();
    }

    /** The asking screen comes back first, so the new run starts from exactly where it would have without us. */
    private void proceedNow() {
        Minecraft.getInstance().setScreen(lastScreen);
        proceed.run();
    }
}
