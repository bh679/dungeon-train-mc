package games.brennan.dungeontrain.client.dungeonchest;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.client.SeenOnceMarker;
import games.brennan.dungeontrain.client.TributeChestHelpButton;
import com.mojang.blaze3d.platform.InputConstants;
import games.brennan.dungeontrain.block.dungeonchest.DungeonChestEmeralds;
import games.brennan.dungeontrain.block.dungeonchest.DungeonChestLevels;
import games.brennan.dungeontrain.block.dungeonchest.DungeonChestMenu;
import games.brennan.dungeontrain.block.dungeonchest.DungeonChestSets;
import games.brennan.dungeontrain.block.dungeonchest.DungeonChestSlots;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.PageButton;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The Dungeon Chest screen: a set's row of nine fixed slots (armour, two weapons, three tools), then a
 * slot per key and the emerald slot, then the player inventory.
 *
 * <p>With a second set showing, the title is the set's and arrows turn between them; the last page may be a
 * set still to buy, which has a button in place of its slots. Until then nothing says there are more. Gear
 * above the player's level is greyed, with what it costs to take now.</p>
 *
 * <p>The emerald slot is a normal slot whose stack has no limit; only its count is drawn short (1.2k).</p>
 */
public class DungeonChestScreen extends AbstractContainerScreen<DungeonChestMenu> {

    private static final ResourceLocation TEXTURE =
        ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, "textures/gui/container/dungeon_chest.png");

    static final int AFFORDABLE = 0x80FF20, TOO_DEAR = 0xFF5555;
    private static final int LABEL = 0x404040;
    private static final int GREYED = 0x9E8B8B8B, FADED = 0x8CC6C6C6;
    /** The window's own grey, as on the texture. */
    private static final int PANEL = 0xFFC6C6C6;
    /** The arrows either side of the page count, in the title band. */
    private static final int BACK_X = 98, FORWARD_X = 147, ARROW_Y = 3, COUNT_X = 134, TITLE_Y = 6;
    private static final int UNLOCK_Y = 16;
    /** The "?" after the title: its gap from the text, its row, its gap from the window's right edge, and the last x clear of the back arrow. */
    static final int HELP_GAP = 3, HELP_Y = 4, HELP_EDGE = 7, HELP_MAX_X = BACK_X - TributeChestHelpButton.SIZE - 1;
    static final String HELP_KEY = "gui.dungeontrain.dungeon_chest.help";
    /** The question sits over the inventory, so a double-click on an item never lands on its buttons. */
    private static final int CONFIRM_Y = 64;
    protected static final int OFF_SCREEN = -1000;
    /** Between the keys' row and the inventory on the texture, and the chest part's height with its bottom edge. */
    private static final int INVENTORY_GAP = 9;
    protected static final int CHEST_PART_H = 67;
    /** Numbers from here on are drawn short on a slot, and in full in its tooltip. */
    private static final int SHORTENED_FROM = 1000;
    private static final String LANG = "gui.dungeontrain.dungeon_chest.";
    private static final Component NO_LIMIT = Component.translatable(LANG + "no_limit").withStyle(ChatFormatting.GRAY);

    /** Above an item and its count, below the tooltip and what is held. */
    private static final int ABOVE_ITEM = 200;
    /** The dot in the emerald count: its size, how far below the digits' top it sits, and the text's colours. */
    private static final int DOT_SIZE = 2, DOT_DROP = 4, WHITE = 0xFFFFFFFF, DOT_SHADOW = 0xFF3F3F3F;

    private PageButton back;
    private PageButton forward;
    /** The "?" that says what the chest is for; null where {@link #showsHelp()} is false. */
    @Nullable
    private TributeChestHelpButton help;
    /** The question on screen before a dear item is taken, which takes every click and key while it is. */
    @Nullable
    private TakeConfirmation asking;
    /** The release of a click the question took is not the chest's either. */
    private boolean skipRelease;
    @Nullable
    private UnlockSetButton unlock;
    /** Whether the emerald slot still says it has no limit: until a full stack has once been banked. */
    private boolean saysNoLimit = SeenOnceMarker.dungeonChestStack().isFirstEver();
    /** The set {@link #unlock} buys, 0-based. */
    private int unlockSet;

    public DungeonChestScreen(DungeonChestMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
        imageHeight = DungeonChestMenu.IMAGE_HEIGHT;
        inventoryLabelY = imageHeight - 94;
    }

    @Override
    protected void init() {
        super.init();
        place();
        back = addRenderableWidget(new PageButton(leftPos + BACK_X, topPos + ARROW_Y, false, b -> turnTo(menu.page() - 1), true));
        forward = addRenderableWidget(new PageButton(leftPos + FORWARD_X, topPos + ARROW_Y, true, b -> turnTo(menu.page() + 1), true));
        help = showsHelp()
            ? addRenderableWidget(new TributeChestHelpButton(leftPos, topPos + HELP_Y, HELP_KEY, SeenOnceMarker.dungeonChestHelp()))
            : null;
        unlock = null;
        asking = null;
        updateButtons();
    }

    /** Somewhere other than the middle of the window: set {@code leftPos} and {@code topPos}. */
    protected void place() {}

    /** Whether the title row has the "?" that says what the chest is for. */
    protected boolean showsHelp() {
        return true;
    }

    /** The title as drawn: the set's once there is more than one, else the chest's. */
    private Component shownTitle() {
        return menu.shownSets() > 1 ? Component.translatable(LANG + "set", menu.page() + 1) : title;
    }

    /**
     * The "?"'s window x: just after a title {@code titleWidth} wide that starts at {@code titleX}. With
     * {@code pages} it stays left of the back arrow, otherwise inside the window's right edge.
     */
    static int helpX(int titleX, int titleWidth, boolean pages, int windowWidth) {
        int last = pages ? HELP_MAX_X : windowWidth - HELP_EDGE - TributeChestHelpButton.SIZE;
        return Math.min(titleX + titleWidth + HELP_GAP, last);
    }

    /** Every way of taking an item comes through here, so the question is asked for all of them. */
    @Override
    protected void slotClicked(@Nullable Slot slot, int slotId, int button, ClickType type) {
        if (!menu.movesItems()) return;
        int chestSlot = slot == null ? -1 : DungeonChestMenu.chestSlot(slot);
        boolean takes = type != ClickType.QUICK_CRAFT && type != ClickType.PICKUP_ALL && type != ClickType.CLONE;
        if (takes && chestSlot >= 0 && DungeonChestLevels.asksFirst(menu.price(chestSlot), menu.emeralds())) {
            asking = new TakeConfirmation(new TakeConfirmation.Click(slotId, button, type), slot.getItem(),
                menu.price(chestSlot), cost(chestSlot), leftPos + imageWidth / 2, topPos + CONFIRM_Y,
                () -> answer(true), () -> answer(false));
            return;
        }
        super.slotClicked(slot, slotId, button, type);
    }

    /** The question answered: the click goes ahead if the item and its price are still what was shown. */
    private void answer(boolean proceed) {
        TakeConfirmation asked = asking;
        asking = null;
        if (!proceed || asked == null) return;
        Slot slot = menu.getSlot(asked.click().slotId());
        if (!asked.stillAsks(slot.getItem(), menu.price(DungeonChestMenu.chestSlot(slot)))) return;
        super.slotClicked(slot, asked.click().slotId(), asked.click().button(), asked.click().type());
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        skipRelease = asking != null;
        if (asking == null) return super.mouseClicked(mouseX, mouseY, button);
        asking.mouseClicked(mouseX, mouseY, button);
        return true;
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        boolean skip = skipRelease || asking != null;
        skipRelease = false;
        return skip || super.mouseReleased(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        return asking != null || skipRelease || super.mouseDragged(mouseX, mouseY, button, dragX, dragY);
    }

    /** Escape or the inventory key says no. */
    @Override
    public boolean keyPressed(int key, int scanCode, int modifiers) {
        if (asking == null) return super.keyPressed(key, scanCode, modifiers);
        if (key == InputConstants.KEY_ESCAPE || minecraft.options.keyInventory.matches(key, scanCode)) answer(false);
        return true;
    }

    private Component cost(int chestSlot) {
        return Component.translatable(LANG + "take_now", full(menu.price(chestSlot)));
    }

    private Component freeFrom(int chestSlot) {
        return Component.translatable(LANG + "free_from", full(menu.freeFrom(chestSlot))).withStyle(ChatFormatting.GRAY);
    }

    /** Turns the page here and on the server, which shift-clicks into the open set first. */
    private void turnTo(int page) {
        if (menu.clickMenuButton(minecraft.player, page)) press(page);
    }

    private void press(int button) {
        minecraft.gameMode.handleInventoryButtonClick(menu.containerId, button);
    }

    /** Whether the open page is a set still to buy. */
    private boolean isLockedPage() {
        return menu.page() >= menu.sets();
    }

    /** The counts and prices arrive after the screen opens, and change while it is. */
    private void updateButtons() {
        if (saysNoLimit && menu.emeralds() >= DungeonChestEmeralds.STACK) {
            saysNoLimit = false;
            SeenOnceMarker.dungeonChestStack().markSeen();
        }
        if (help != null) help.setX(leftPos + helpX(titleLabelX, font.width(shownTitle()), menu.shownSets() > 1, imageWidth));
        back.visible = menu.page() > 0;
        forward.visible = menu.page() < menu.shownSets() - 1;
        // A clicked arrow keeps the focus, and with it the lit-up look.
        if (getFocused() instanceof PageButton && !minecraft.getLastInputType().isKeyboard()) setFocused(null);
        if (!isLockedPage() || !menu.movesItems()) {
            if (unlock != null) removeWidget(unlock);
            unlock = null;
            return;
        }
        int set = menu.page();
        if (unlock == null || unlockSet != set) {
            if (unlock != null) removeWidget(unlock);
            unlockSet = set;
            unlock = addRenderableWidget(new UnlockSetButton(font, leftPos + imageWidth / 2, topPos + UNLOCK_Y,
                Component.translatable(LANG + "unlock", set + 1), full(DungeonChestSets.price(set)),
                b -> press(DungeonChestMenu.BUY_BUTTON)));
        }
        unlock.active = menu.emeralds() >= DungeonChestSets.price(set);
    }

    @Override
    protected void renderLabels(GuiGraphics graphics, int mouseX, int mouseY) {
        boolean pages = menu.shownSets() > 1;
        graphics.drawString(font, shownTitle(), titleLabelX, titleLabelY, LABEL, false);
        graphics.drawString(font, playerInventoryTitle, inventoryLabelX, inventoryLabelY, LABEL, false);
        if (!pages) return;
        String count = (menu.page() + 1) + " / " + menu.shownSets();
        graphics.drawString(font, count, COUNT_X - font.width(count) / 2, TITLE_Y, LABEL, false);
    }

    /** The emerald slot's count in short form, since its stack can hold far more than a stack. */
    @Override
    protected void renderSlotContents(GuiGraphics graphics, ItemStack stack, Slot slot, @Nullable String countString) {
        String count = countString;
        if (count == null && DungeonChestMenu.isEmeraldSlot(slot) && stack.getCount() > 1) {
            count = shortCount(stack.getCount());
        }
        int dot = countString == null && count != null ? count.indexOf('.') : -1;
        // An empty count: the item is drawn without one.
        super.renderSlotContents(graphics, stack, slot, dot < 0 ? count : "");
        if (dot >= 0) renderDottedCount(graphics, slot, count.substring(0, dot), count.substring(dot + 1));
        int chestSlot = DungeonChestMenu.chestSlot(slot);
        if (chestSlot >= 0 && menu.price(chestSlot) > 0) renderPrice(graphics, slot, menu.price(chestSlot));
    }

    /** A count like 1.7k with a big raised dot: the font's own is lost in the slot's white edge, and reads as 17k. */
    private void renderDottedCount(GuiGraphics graphics, Slot slot, String whole, String rest) {
        int restX = slot.x + 17 - font.width(rest), dotX = restX - DOT_SIZE, y = slot.y + 9, dotY = y + DOT_DROP;
        graphics.pose().pushPose();
        graphics.pose().translate(0, 0, ABOVE_ITEM);
        graphics.fill(dotX + 1, dotY + 1, dotX + 1 + DOT_SIZE, dotY + 1 + DOT_SIZE, DOT_SHADOW);
        graphics.fill(dotX, dotY, dotX + DOT_SIZE, dotY + DOT_SIZE, WHITE);
        graphics.drawString(font, whole, dotX - font.width(whole), y, WHITE);
        graphics.drawString(font, rest, restX, y, WHITE);
        graphics.pose().popPose();
    }

    /** Greys an item above the player's level and writes what it costs to take now. */
    private void renderPrice(GuiGraphics graphics, Slot slot, int price) {
        // Whole thousands only: anything longer runs into the next slot's price. The tooltip has it exactly.
        String text = price < SHORTENED_FROM ? Integer.toString(price) : shortCount(Math.round(price / 1000.0) * 1000);
        graphics.pose().pushPose();
        graphics.pose().translate(0, 0, ABOVE_ITEM);
        graphics.fill(slot.x, slot.y, slot.x + 16, slot.y + 16, GREYED);
        graphics.drawString(font, text, slot.x + 17 - font.width(text), slot.y + 9, priceColour(price));
        graphics.pose().popPose();
    }

    private int priceColour(int price) {
        return price <= menu.emeralds() ? AFFORDABLE : TOO_DEAR;
    }

    /**
     * Under its name: on gear above the player's level what it costs to take now, or in the tribute room the
     * carriage it is free from; on the bank that it has no limit, or its whole count.
     */
    @Override
    protected List<Component> getTooltipFromContainerItem(ItemStack stack) {
        List<Component> lines = super.getTooltipFromContainerItem(stack);
        if (hoveredSlot == null) return lines;
        if (DungeonChestMenu.isEmeraldSlot(hoveredSlot)) {
            if (saysNoLimit) return underName(lines, NO_LIMIT);
            return menu.emeralds() < SHORTENED_FROM ? lines : underName(lines, Component.literal(full(menu.emeralds())));
        }
        int chestSlot = DungeonChestMenu.chestSlot(hoveredSlot);
        if (chestSlot < 0) return lines;
        // Never both: nothing has a price in the tribute room, the only place this is sent.
        if (menu.freeFrom(chestSlot) > 0) return underName(lines, freeFrom(chestSlot));
        if (menu.price(chestSlot) <= 0) return lines;
        return underName(lines, cost(chestSlot).copy().withColor(priceColour(menu.price(chestSlot))));
    }

    private static List<Component> underName(List<Component> lines, Component line) {
        List<Component> out = new ArrayList<>(lines);
        out.add(Math.min(1, out.size()), line);
        return out;
    }

    /** The whole number: 30,000. */
    static String full(long count) {
        return String.format(Locale.ROOT, "%,d", count);
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        updateButtons();
        if (asking != null) {
            // Nothing behind the question is under the mouse.
            super.render(graphics, OFF_SCREEN, OFF_SCREEN, partialTick);
            asking.render(graphics, font, mouseX, mouseY, partialTick, AFFORDABLE);
            return;
        }
        super.render(graphics, mouseX, mouseY, partialTick);
        renderTooltip(graphics, mouseX, mouseY);
    }

    /** An item's own tooltip, or on an empty chest slot a short label of what goes there. */
    @Override
    protected void renderTooltip(GuiGraphics graphics, int mouseX, int mouseY) {
        super.renderTooltip(graphics, mouseX, mouseY);
        if (hoveredSlot == null || hoveredSlot.hasItem() || !menu.getCarried().isEmpty()) return;
        String label = emptySlotLabel(hoveredSlot);
        if (label == null) return;
        Component name = Component.translatable(label);
        boolean noLimit = saysNoLimit && DungeonChestMenu.isEmeraldSlot(hoveredSlot);
        graphics.renderComponentTooltip(font, noLimit ? List.of(name, NO_LIMIT) : List.of(name), mouseX, mouseY);
    }

    /** The label's lang key for a chest slot, or null for the player's own slots. */
    @Nullable
    private static String emptySlotLabel(Slot slot) {
        if (DungeonChestMenu.isEmeraldSlot(slot)) return DungeonChestSlots.EMERALD_LABEL_KEY;
        int chestSlot = DungeonChestMenu.chestSlot(slot);
        return chestSlot >= 0 ? DungeonChestSlots.labelKey(DungeonChestSlots.kind(chestSlot)) : null;
    }

    /** The count as it fits on a slot: 999, then 1.2k, 12k, 1.2M. */
    static String shortCount(long count) {
        if (count < SHORTENED_FROM) return Long.toString(count);
        if (count < 10_000) return oneDecimal(count, 1_000) + "k";
        if (count < 1_000_000) return count / 1000 + "k";
        if (count < 10_000_000) return oneDecimal(count, 1_000_000) + "M";
        return count / 1_000_000 + "M";
    }

    /** {@code count} in {@code unit}s to the nearest tenth, halves up, without a ".0". Whole numbers only: drawn every frame. */
    private static String oneDecimal(long count, long unit) {
        long tenths = (count * 10 + unit / 2) / unit;
        return tenths % 10 == 0 ? Long.toString(tenths / 10) : tenths / 10 + "." + tenths % 10;
    }

    @Override
    protected void renderBg(GuiGraphics graphics, float partialTick, int mouseX, int mouseY) {
        graphics.blit(TEXTURE, leftPos, topPos, 0, 0, imageWidth, imageHeight);
        renderLockedPage(graphics);
    }

    /** The chest's own part of the window, without the inventory: {@link #CHEST_PART_H} high. */
    protected final void renderChestPart(GuiGraphics graphics) {
        int top = DungeonChestMenu.INVENTORY_Y - 1 - INVENTORY_GAP, bottom = CHEST_PART_H - top;
        graphics.blit(TEXTURE, leftPos, topPos, 0, 0, imageWidth, top);
        graphics.blit(TEXTURE, leftPos, topPos + top, 0, imageHeightOnTexture() - bottom, imageWidth, bottom);
        renderLockedPage(graphics);
    }

    private static int imageHeightOnTexture() {
        return DungeonChestMenu.IMAGE_HEIGHT;
    }

    private void renderLockedPage(GuiGraphics graphics) {
        if (isLockedPage()) renderLockedRow(graphics);
        if (!menu.showsGreenKey()) hideGreenKeySpot(graphics);
    }

    /** Before the first green key: its spot's frame painted over with the panel, as if it were never there. */
    private void hideGreenKeySpot(GuiGraphics graphics) {
        int x = leftPos + DungeonChestMenu.KEY_X - 1 + (DungeonChestMenu.GREEN_KEY_SLOT - DungeonChestSlots.FIRST_KEY_SLOT) * 18;
        int y = topPos + DungeonChestMenu.KEY_Y - 1;
        graphics.fill(x, y, x + 18, y + 18, PANEL);
    }

    /** A set still to buy: its slots' outlines, faded, under the button. */
    private void renderLockedRow(GuiGraphics graphics) {
        int y = topPos + DungeonChestMenu.ROW_Y;
        for (int column = 0; column < DungeonChestSlots.SET_SIZE; column++) {
            int x = leftPos + DungeonChestMenu.ROW_X + column * 18;
            graphics.blit(x, y, 0, 16, 16, minecraft.getTextureAtlas(InventoryMenu.BLOCK_ATLAS).apply(DungeonChestMenu.emptyIcon(column)));
        }
        int left = leftPos + DungeonChestMenu.ROW_X - 1;
        graphics.fill(left, y - 1, left + DungeonChestSlots.SET_SIZE * 18, y + 17, FADED);
    }
}
