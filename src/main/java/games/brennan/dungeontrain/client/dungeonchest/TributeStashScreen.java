package games.brennan.dungeontrain.client.dungeonchest;

import games.brennan.dungeontrain.block.dungeonchest.DungeonChestMenu;
import games.brennan.dungeontrain.client.menu.ColorTintedButton;
import games.brennan.dungeontrain.client.menu.StashStep;
import games.brennan.dungeontrain.config.ClientDisplayConfig;
import games.brennan.dungeontrain.tribute.stash.StashOffer;
import games.brennan.dungeontrain.tribute.stash.TributeStashMenu;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Checkbox;
import net.minecraft.client.renderer.Rect2i;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.Slot;

import java.util.ArrayList;
import java.util.List;

/**
 * "Your Dungeon Chest is empty": shown on the way out of a finished run, ahead of the screens that list what
 * will be lost. On the left is what lies elsewhere and the Dungeon Chest could keep, on the right the Dungeon
 * Chest itself ({@link DungeonChestScreen}'s, without the inventory). On the first ever run items move as on any
 * chest screen; after that it only shows them.
 *
 * <p><i>Back</i> and Escape return to where leaving was asked for; the other button goes on. The client gives the
 * slots their places, as only it knows the window.</p>
 */
public final class TributeStashScreen extends DungeonChestScreen {

    private static final String LANG = "gui.dungeontrain.stash.";
    private static final Component PROMPT = Component.translatable(LANG + "prompt");
    private static final Component NOTE = Component.translatable(LANG + "note");
    /** The chests' names, in {@code StashSources.Source} order. */
    private static final List<Component> SOURCES = List.of(
        Component.translatable("gui.dungeontrain.new_run_confirm.on_you"),
        Component.translatable("gui.dungeontrain.new_run_confirm.ender_chest"),
        Component.translatable("container.dungeontrain.tribute_chest"),
        Component.translatable(LANG + "other_chests"));

    private static final int EDGE = 4, GAP = 8, PAD = 6, LINE_H = 10, BUTTON_H = 20;
    private static final int CHEST_W = 176, RIGHT_W = CHEST_W + 2 * PAD, MAX_LEFT_W = 200;
    private static final int TITLE_H = 20, TITLE_GAP = 6, TITLE_PAD = 8;
    private static final int WHITE = 0xFFFFFF, GOLD = 0xFFD860, GREY = 0xA0A0A0, LIGHT = 0xE0E0E0;
    private static final int CARD = 0xC0101010, GOLD_BORDER = 0xC0FFD860, GREY_BORDER = 0x60FFFFFF;
    private static final int SLOT_DARK = 0xFF373737, SLOT_LIGHT = 0xFFFFFFFF, SLOT_BG = 0xFF8B8B8B;

    private record Label(Component text, int y) {}

    private int leftX;
    private int leftW;
    private int cardY;
    private int cardH;
    private List<FormattedCharSequence> prompt = List.of();
    private List<FormattedCharSequence> note = List.of();
    private List<Label> labels = List.of();
    private boolean dontAskAgain;
    private Button empty;
    private Button goOn;

    public TributeStashScreen(DungeonChestMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
        imageHeight = CHEST_PART_H;
        inventoryLabelY = OFF_SCREEN;
    }

    /** What a {@code width} by {@code height} window has room for on the left. */
    public static StashOffer.Room roomIn(Font font, int width, int height) {
        int inner = leftWidth(width) - 2 * PAD;
        int fixed = 2 * PAD + font.split(PROMPT, inner).size() * LINE_H + GAP + BUTTON_H;
        return new StashOffer.Room(Math.max(1, inner / StashOffer.SLOT), maxCardHeight(height) - fixed);
    }

    private static int leftWidth(int width) {
        return Math.min(MAX_LEFT_W, width - 2 * EDGE - GAP - RIGHT_W);
    }

    private static int maxCardHeight(int height) {
        return height - 2 * EDGE - TITLE_H - TITLE_GAP;
    }

    /** The note under the chest already says what it is for. */
    @Override
    protected boolean showsHelp() {
        return false;
    }

    @Override
    protected void place() {
        leftW = leftWidth(width);
        leftX = (width - leftW - GAP - RIGHT_W) / 2;
        prompt = font.split(PROMPT, leftW - 2 * PAD);
        // Only the first ever run lets items move here, so only then is there anything to put in.
        note = menu.movesItems() ? font.split(NOTE, CHEST_W) : List.of();
        TributeStashMenu stash = (TributeStashMenu) menu;
        int columns = roomIn(font, width, height).columns();

        int boxH = Checkbox.getBoxSize(font);
        int groupsTop = PAD + prompt.size() * LINE_H + GAP / 2;
        int rightH = PAD + CHEST_PART_H + GAP + note.size() * LINE_H + GAP + boxH + PAD + BUTTON_H + PAD;
        int leftH = groupsTop + groupsHeight(stash.groupOfEachSlot(), columns) + GAP / 2 + BUTTON_H + PAD;
        cardH = Math.min(maxCardHeight(height), Math.max(leftH, rightH));
        cardY = Math.max(EDGE, (height - TITLE_H - TITLE_GAP - cardH) / 2) + TITLE_H + TITLE_GAP;

        leftPos = leftX + leftW + GAP + PAD;
        topPos = cardY + PAD;
        placeSlots(stash, columns, cardY + groupsTop);
        addControls(boxH);
    }

    private static int groupsHeight(List<Integer> groups, int columns) {
        int h = 0;
        for (int source = 0; source < SOURCES.size(); source++) {
            int wanted = source;
            int count = (int) groups.stream().filter(g -> g == wanted).count();
            if (count > 0) h += StashOffer.LABEL_H + Math.ceilDiv(count, columns) * StashOffer.SLOT + StashOffer.GROUP_GAP;
        }
        return h;
    }

    /** Each chest's slots under its name, in rows. Slot places count from the Dungeon Chest's corner. */
    private void placeSlots(TributeStashMenu stash, int columns, int top) {
        List<Integer> groups = stash.groupOfEachSlot();
        List<Label> names = new ArrayList<>();
        int y = top;
        for (int source = 0; source < SOURCES.size(); source++) {
            int n = 0;
            for (int i = 0; i < groups.size(); i++) {
                if (groups.get(i) != source) continue;
                int x = leftX + PAD + n % columns * StashOffer.SLOT + 1;
                int slotY = y + StashOffer.LABEL_H + n / columns * StashOffer.SLOT + 1;
                stash.placeStashSlot(i, x - leftPos, slotY - topPos);
                n++;
            }
            if (n == 0) continue;
            names.add(new Label(SOURCES.get(source), y));
            y += StashOffer.LABEL_H + Math.ceilDiv(n, columns) * StashOffer.SLOT + StashOffer.GROUP_GAP;
        }
        labels = List.copyOf(names);
    }

    private void addControls(int boxH) {
        int buttonY = cardY + cardH - PAD - BUTTON_H;
        addRenderableWidget(Button.builder(Component.translatable("gui.back"), b -> onClose())
            .bounds(leftX + PAD, buttonY, leftW - 2 * PAD, BUTTON_H).build());
        addRenderableWidget(Checkbox.builder(Component.translatable(LANG + "dont_ask"), font)
            .pos(leftPos, buttonY - PAD - boxH).maxWidth(CHEST_W).selected(dontAskAgain)
            .onValueChange((box, ticked) -> dontAskAgain = ticked).build());
        empty = addRenderableWidget(new ColorTintedButton(leftPos, buttonY, CHEST_W, BUTTON_H,
            Component.translatable(LANG + "leave_empty"), 1.0F, 0.30F, 0.30F, b -> goOn()));
        goOn = addRenderableWidget(Button.builder(Component.translatable("gui.continue"), b -> goOn())
            .bounds(leftPos, buttonY, CHEST_W, BUTTON_H).build());
    }

    private void goOn() {
        if (dontAskAgain) ClientDisplayConfig.setStashScreenOptedOut(true);
        StashStep.finish(true);
    }

    /** Back, Escape and the inventory key. */
    @Override
    public void onClose() {
        StashStep.finish(false);
    }

    /** Both cards are the screen; what is held is never thrown from here. */
    @Override
    protected boolean hasClickedOutside(double mouseX, double mouseY, int left, int top, int button) {
        return false;
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        boolean nothing = menu.isChestEmpty();
        empty.visible = nothing;
        goOn.visible = !nothing;
        super.render(graphics, mouseX, mouseY, partialTick);
    }

    @Override
    protected void renderBg(GuiGraphics graphics, float partialTick, int mouseX, int mouseY) {
        renderTitle(graphics);
        card(graphics, leftX, leftW, GOLD_BORDER);
        card(graphics, leftX + leftW + GAP, RIGHT_W, GREY_BORDER);
        lines(graphics, prompt, leftX + PAD, cardY + PAD, GOLD);
        for (Label label : labels) graphics.drawString(font, label.text(), leftX + PAD, label.y(), GREY);
        for (Slot slot : menu.slots) {
            if (TributeStashMenu.isStashSlot(slot)) slotFrame(graphics, leftPos + slot.x - 1, topPos + slot.y - 1);
        }
        renderChestPart(graphics);
        lines(graphics, note, leftPos, topPos + CHEST_PART_H + GAP, LIGHT);
    }

    private void renderTitle(GuiGraphics graphics) {
        Component text = Component.translatable(LANG + (menu.isChestEmpty() ? "title_empty" : "title"));
        int w = font.width(text) + 2 * TITLE_PAD, x = (width - w) / 2, y = cardY - TITLE_GAP - TITLE_H;
        graphics.fill(x, y, x + w, y + TITLE_H, CARD);
        graphics.renderOutline(x, y, w, TITLE_H, GREY_BORDER);
        graphics.drawString(font, text, x + TITLE_PAD, y + (TITLE_H - font.lineHeight) / 2 + 1, WHITE);
    }

    private void card(GuiGraphics graphics, int x, int w, int border) {
        graphics.fill(x, cardY, x + w, cardY + cardH, CARD);
        graphics.renderOutline(x, cardY, w, cardH, border);
    }

    private void lines(GuiGraphics graphics, List<FormattedCharSequence> lines, int x, int y, int color) {
        for (int i = 0; i < lines.size(); i++) graphics.drawString(font, lines.get(i), x, y + i * LINE_H, color);
    }

    private static void slotFrame(GuiGraphics graphics, int x, int y) {
        int end = StashOffer.SLOT;
        graphics.fill(x, y, x + end, y + end, SLOT_DARK);
        graphics.fill(x + 1, y + 1, x + end, y + end, SLOT_LIGHT);
        graphics.fill(x + 1, y + 1, x + end - 1, y + end - 1, SLOT_BG);
    }

    /** Where this screen draws outside the window other mods know about. */
    public List<Rect2i> extraAreas() {
        return List.of(new Rect2i(leftX, cardY, leftW + GAP + RIGHT_W, cardH));
    }
}
