package games.brennan.dungeontrain.client.trade;

import games.brennan.dungeontrain.trader.ExtraCostMenu;
import games.brennan.dungeontrain.trader.RenamedItems;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.inventory.MerchantScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.MerchantMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import org.lwjgl.glfw.GLFW;

import java.util.List;
import java.util.UUID;

/**
 * "Sell Grandpa's Sword?": asked on the trade screen when the player takes a trade whose payment
 * holds an item they renamed on an anvil ({@link RenamedItems}). Drawn over the open
 * {@link MerchantScreen} by {@code MerchantScreenSellConfirmMixin} rather than as a screen of its own,
 * so the trade menu stays open underneath. The item sits on the left (hover for its tooltip); while
 * "Sell it" is hovered the slot shows what the trade pays instead. "Keep it" and Esc drop the click;
 * "Sell it" sends the held click as the ordinary container click. Client only.
 */
public final class RenamedSellPrompt {

    private static final String KEY_TITLE = "gui.dungeontrain.renamed_sell.title";
    private static final String KEY_BODY = "gui.dungeontrain.renamed_sell.body";
    private static final String KEY_KEEP = "gui.dungeontrain.renamed_sell.keep";
    private static final String KEY_SELL = "gui.dungeontrain.renamed_sell.sell";

    /** Vanilla's trade result slot; 0 and 1 are the two cost slots. */
    public static final int RESULT_SLOT = 2;
    private static final int COST_SLOTS = 2;

    private static final int CARD_W = 260;
    private static final int PAD = 12;
    private static final int SLOT_SIZE = 18;
    private static final int SLOT_GAP = 10;
    private static final int LINE_STEP = 11;
    private static final int GAP_TITLE = 6;
    private static final int GAP_BODY = 10;
    private static final int BUTTON_H = 20;
    private static final int BUTTON_GAP = 8;
    /** Above the trade screen's items and tooltips. */
    private static final float Z = 500f;
    private static final int OFF_SCREEN = -10_000;

    /** Vanilla's screen background dim ({@code Screen#renderTransparentBackground}). */
    private static final int BACKDROP_TOP = 0xC0101010;
    private static final int BACKDROP_BOTTOM = 0xD0101010;
    /** Vanilla container panel: black outline, white top-left bevel, dark grey bottom-right, grey fill. */
    private static final int PANEL_OUTLINE = 0xFF000000;
    private static final int PANEL_LIGHT = 0xFFFFFFFF;
    private static final int PANEL_SHADOW = 0xFF555555;
    private static final int PANEL_FILL = 0xFFC6C6C6;
    /** Vanilla's container label grey, drawn without a shadow. */
    private static final int COLOR_TEXT = 0xFF404040;
    private static final int SLOT_DARK = 0xFF373737;
    private static final int SLOT_LIGHT = 0xFFFFFFFF;
    private static final int SLOT_FILL = 0xFF8B8B8B;

    private static RenamedSellPrompt open;

    private final MerchantScreen screen;
    private final int slotId;
    private final int button;
    private final ClickType clickType;
    private final ItemStack renamed;
    private final Button keepButton;
    private final Button sellButton;

    private int mouseX = OFF_SCREEN;
    private int mouseY = OFF_SCREEN;

    private RenamedSellPrompt(MerchantScreen screen, int slotId, int button, ClickType clickType, ItemStack renamed) {
        this.screen = screen;
        this.slotId = slotId;
        this.button = button;
        this.clickType = clickType;
        this.renamed = renamed.copy();
        this.keepButton = Button.builder(Component.translatable(KEY_KEEP), b -> close()).build();
        this.sellButton = Button.builder(Component.translatable(KEY_SELL), b -> sell()).build();
    }

    /** The prompt open on {@code screen}, or null. */
    public static RenamedSellPrompt on(Object screen) {
        RenamedSellPrompt p = open;
        return p != null && p.screen == screen ? p : null;
    }

    /**
     * Called before the trade screen sends a slot click: holds a take of the trade result back and
     * opens the prompt when the payment holds an item this player renamed. Returns true when held.
     */
    public static boolean intercept(MerchantScreen screen, Slot slot, int slotId, int button, ClickType type) {
        if (on(screen) != null) return true;
        if (slot == null || slotId != RESULT_SLOT || !slot.hasItem()) return false;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return false;
        ItemStack renamed = renamedPayment(screen.getMenu(), mc.player.getUUID());
        if (renamed.isEmpty()) return false;
        open = new RenamedSellPrompt(screen, slotId, button, type, renamed);
        return true;
    }

    /** The first payment stack (cost slots, then DT's extra costs) that {@code player} renamed. */
    private static ItemStack renamedPayment(MerchantMenu menu, UUID player) {
        for (int i = 0; i < COST_SLOTS; i++) {
            ItemStack s = menu.getSlot(i).getItem();
            if (RenamedItems.renamedBy(s, player)) return s;
        }
        if (menu instanceof ExtraCostMenu extra) {
            SimpleContainer backing = extra.dungeontrain$backing();
            for (int i = 0; i < backing.getContainerSize(); i++) {
                ItemStack s = backing.getItem(i);
                if (RenamedItems.renamedBy(s, player)) return s;
            }
        }
        return ItemStack.EMPTY;
    }

    private void close() {
        if (open == this) open = null;
    }

    private void sell() {
        close();
        Minecraft mc = Minecraft.getInstance();
        if (mc.gameMode == null || mc.player == null) return;
        mc.gameMode.handleInventoryMouseClick(screen.getMenu().containerId, slotId, button, clickType, mc.player);
    }

    /** Whether the trade is still the one asked about; closes the prompt when it is not. */
    private boolean stillValid() {
        Minecraft mc = Minecraft.getInstance();
        boolean ok = mc.screen == screen && mc.player != null
            && screen.getMenu().getSlot(RESULT_SLOT).hasItem()
            && !renamedPayment(screen.getMenu(), mc.player.getUUID()).isEmpty();
        if (!ok) close();
        return ok;
    }

    /** Remembers the real mouse position; the screen beneath is drawn with the mouse off screen. */
    public void trackMouse(int value, boolean isX) {
        if (isX) mouseX = value;
        else mouseY = value;
    }

    public void render(GuiGraphics g, float partialTick) {
        if (!stillValid()) return;
        Font font = Minecraft.getInstance().font;
        int textX0 = PAD + SLOT_SIZE + SLOT_GAP;
        int textW = CARD_W - textX0 - PAD;
        Component name = renamed.getHoverName();
        List<FormattedCharSequence> title = font.split(Component.translatable(KEY_TITLE, name), textW);
        List<FormattedCharSequence> body = font.split(Component.translatable(KEY_BODY), textW);
        int textH = title.size() * LINE_STEP + GAP_TITLE + body.size() * LINE_STEP;
        int cardH = PAD + Math.max(textH, SLOT_SIZE) + GAP_BODY + BUTTON_H + PAD;
        int x = (screen.width - CARD_W) / 2;
        int y = Math.max(8, (screen.height - cardH) / 2);

        int buttonsY = y + PAD + Math.max(textH, SLOT_SIZE) + GAP_BODY;
        int buttonW = (textW - BUTTON_GAP) / 2;
        keepButton.setRectangle(buttonW, BUTTON_H, x + textX0, buttonsY);
        sellButton.setRectangle(textW - buttonW - BUTTON_GAP, BUTTON_H, x + textX0 + buttonW + BUTTON_GAP, buttonsY);

        g.pose().pushPose();
        g.pose().translate(0, 0, Z);
        g.fillGradient(0, 0, screen.width, screen.height, BACKDROP_TOP, BACKDROP_BOTTOM);
        drawPanel(g, x, y, CARD_W, cardH);

        int ty = y + PAD;
        for (FormattedCharSequence line : title) {
            g.drawString(font, line, x + textX0, ty, COLOR_TEXT, false);
            ty += LINE_STEP;
        }
        ty += GAP_TITLE;
        for (FormattedCharSequence line : body) {
            g.drawString(font, line, x + textX0, ty, COLOR_TEXT, false);
            ty += LINE_STEP;
        }

        keepButton.render(g, mouseX, mouseY, partialTick);
        sellButton.render(g, mouseX, mouseY, partialTick);

        int sx = x + PAD;
        int sy = y + PAD;
        ItemStack shown = sellButton.isHovered() ? screen.getMenu().getSlot(RESULT_SLOT).getItem() : renamed;
        drawSlot(g, sx, sy);
        g.renderItem(shown, sx + 1, sy + 1);
        g.renderItemDecorations(font, shown, sx + 1, sy + 1);
        if (mouseX >= sx && mouseX < sx + SLOT_SIZE && mouseY >= sy && mouseY < sy + SLOT_SIZE) {
            g.renderTooltip(font, shown, mouseX, mouseY);
        }
        g.pose().popPose();
    }

    /** The grey bevelled panel every vanilla container screen is drawn on. */
    private static void drawPanel(GuiGraphics g, int x, int y, int w, int h) {
        g.fill(x + 1, y, x + w - 1, y + h, PANEL_OUTLINE);
        g.fill(x, y + 1, x + w, y + h - 1, PANEL_OUTLINE);
        g.fill(x + 1, y + 1, x + w - 1, y + h - 1, PANEL_SHADOW);
        g.fill(x + 1, y + 1, x + w - 3, y + h - 3, PANEL_LIGHT);
        g.fill(x + 3, y + 3, x + w - 3, y + h - 3, PANEL_FILL);
    }

    private static void drawSlot(GuiGraphics g, int x, int y) {
        g.fill(x, y, x + SLOT_SIZE, y + SLOT_SIZE, SLOT_LIGHT);
        g.fill(x, y, x + SLOT_SIZE - 1, y + SLOT_SIZE - 1, SLOT_DARK);
        g.fill(x + 1, y + 1, x + SLOT_SIZE - 1, y + SLOT_SIZE - 1, SLOT_FILL);
    }

    /** Clicks go to the two buttons; anywhere else does nothing while the prompt is up. */
    public boolean mouseClicked(double x, double y, int mouseButton) {
        if (!stillValid()) return true;
        if (keepButton.mouseClicked(x, y, mouseButton)) return true;
        sellButton.mouseClicked(x, y, mouseButton);
        return true;
    }

    /** Esc and the inventory key close the prompt, not the trade screen; other keys do nothing. */
    public boolean keyPressed(int keyCode, int scanCode) {
        Minecraft mc = Minecraft.getInstance();
        if (keyCode == GLFW.GLFW_KEY_ESCAPE || mc.options.keyInventory.matches(keyCode, scanCode)) close();
        return true;
    }
}
