package games.brennan.dungeontrain.client.widget;

import games.brennan.dungeontrain.compat.CarriedSlots;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Everything the player carries as panels of slots to tick: the inventory laid out like the survival screen, with
 * the unlocked backpack slots either side of it, or on a second page in a narrow window ({@link PickGridLayout}).
 * Shared by the hack report's item picker ({@code HackReportPickerScreen}) and {@code /bug}'s
 * ({@code BugItemPickerScreen}). It holds which slots ({@link CarriedSlots}) are ticked; the screen around it owns
 * the buttons and the summary line's text.
 */
public final class InventoryPickGrid {

    /** Gap above the buttons under the panel. */
    public static final int GAP = PickGridLayout.GAP;
    private static final int PAD = PickGridLayout.PAD;
    private static final int SLOT = PickGridLayout.SLOT;

    private static final ResourceLocation TO_BACKPACK = ResourceLocation.withDefaultNamespace("recipe_book/page_forward");
    private static final ResourceLocation TO_BACKPACK_HOVER =
        ResourceLocation.withDefaultNamespace("recipe_book/page_forward_highlighted");
    private static final ResourceLocation TO_INVENTORY = ResourceLocation.withDefaultNamespace("recipe_book/page_backward");
    private static final ResourceLocation TO_INVENTORY_HOVER =
        ResourceLocation.withDefaultNamespace("recipe_book/page_backward_highlighted");

    /** Vanilla slot sprite, so slots look like (and are re-skinned with) every vanilla container. */
    private static final ResourceLocation SLOT_SPRITE = ResourceLocation.withDefaultNamespace("container/slot");

    /** Vanilla container panel colours: fill, light bevel, dark bevel, outline. */
    private static final int PANEL = 0xFFC6C6C6;
    private static final int BEVEL_LIGHT = 0xFFFFFFFF;
    private static final int BEVEL_DARK = 0xFF555555;
    private static final int OUTLINE = 0xFF000000;
    /** Vanilla container label grey. */
    public static final int TEXT = 0x404040;
    private static final int PICKED_TINT = 0x9040C040;
    private static final int HOVER = 0x80FFFFFF;
    private static final int TICK = 0xFFFF55;

    private final Set<Integer> picked = new LinkedHashSet<>();
    private final Runnable onPageTurned;
    private boolean backpackPage;
    private PickGridLayout layout = PickGridLayout.of(0, 0, 0, 0, false);

    /**
     * {@code preTicked} slots start ticked; anything that is not a carried slot is ignored. {@code onPageTurned}
     * runs when the panel changes size, for the screen to lay its buttons out again.
     */
    public InventoryPickGrid(Collection<Integer> preTicked, Runnable onPageTurned) {
        for (int slot : preTicked) if (slot >= 0 && slot < CarriedSlots.COUNT) picked.add(slot);
        this.onPageTurned = onPageTurned;
    }

    /** Centre the panels in the window, with {@code below} pixels of buttons under the main one. */
    public void centre(int screenW, int screenH, int below, @Nullable Player player) {
        int unlocked = player == null ? 0 : CarriedSlots.unlocked(player);
        layout = PickGridLayout.of(screenW, screenH, below, unlocked, backpackPage);
    }

    public int left() {
        return layout.left();
    }

    public int bottom() {
        return layout.top() + layout.height();
    }

    public int width() {
        return layout.width();
    }

    /** The slots ticked, in the order they were. */
    public List<Integer> picked() {
        return List.copyOf(picked);
    }

    /** Tick or untick the item under the mouse, or turn the page; false when neither is there. */
    public boolean click(double mx, double my, Player player) {
        PickGridLayout.Box page = layout.pageButton();
        if (page != null && page.contains(mx, my)) {
            backpackPage = !backpackPage;
            Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0F));
            onPageTurned.run();
            return true;
        }
        int slot = slotAt(mx, my);
        if (slot < 0 || CarriedSlots.stack(player, slot).isEmpty()) return false;
        if (!picked.remove(slot)) picked.add(slot);
        return true;
    }

    public void render(GuiGraphics g, Font font, Component title, Player player, int mx, int my) {
        drawPanel(g, layout.left(), layout.top(), layout.width(), layout.height());
        drawSidePanel(g, layout.sidePanel(false));
        drawSidePanel(g, layout.sidePanel(true));
        g.drawString(font, title, layout.left() + PAD + 1, layout.top() + 6, TEXT, false);
        drawPageButton(g, mx, my);
        for (int i = 0; i < layout.slotEnd(); i++) drawSlot(g, font, player, i, mx, my);
    }

    /** The line under the slots, wrapped to the panel. */
    public void drawSummary(GuiGraphics g, Font font, Component line, int colour) {
        int y = layout.summaryY();
        for (var part : font.split(line, layout.width() - PAD * 2 - 2)) {
            g.drawString(font, part, layout.left() + PAD + 1, y, colour, false);
            y += 10;
        }
    }

    public void renderTooltip(GuiGraphics g, Font font, Player player, int mx, int my) {
        int hover = slotAt(mx, my);
        if (hover < 0) return;
        ItemStack stack = CarriedSlots.stack(player, hover);
        if (!stack.isEmpty()) g.renderTooltip(font, stack, mx, my);
    }

    private int slotAt(double mx, double my) {
        for (int i = 0; i < layout.slotEnd(); i++) {
            PickGridLayout.Box box = layout.slot(i);
            if (box != null && box.contains(mx, my)) return i;
        }
        return -1;
    }

    private void drawPageButton(GuiGraphics g, int mx, int my) {
        PickGridLayout.Box b = layout.pageButton();
        if (b == null) return;
        boolean hover = b.contains(mx, my);
        ResourceLocation sprite = layout.backpackPage()
            ? (hover ? TO_INVENTORY_HOVER : TO_INVENTORY)
            : (hover ? TO_BACKPACK_HOVER : TO_BACKPACK);
        g.blitSprite(sprite, b.x(), b.y(), PickGridLayout.ARROW_W, PickGridLayout.ARROW_H);
    }

    private static void drawSidePanel(GuiGraphics g, @Nullable PickGridLayout.Box b) {
        if (b != null) drawPanel(g, b.x(), b.y(), b.w(), b.h());
    }

    /** The light grey bevelled panel every vanilla container is drawn on (black outline with cut corners). */
    private static void drawPanel(GuiGraphics g, int x, int y, int w, int h) {
        g.fill(x + 2, y, x + w - 3, y + 1, OUTLINE);
        g.fill(x + 2, y + h - 1, x + w - 2, y + h, OUTLINE);
        g.fill(x, y + 2, x + 1, y + h - 3, OUTLINE);
        g.fill(x + w - 1, y + 3, x + w, y + h - 2, OUTLINE);
        g.fill(x + 1, y + 1, x + 2, y + 2, OUTLINE);
        g.fill(x + w - 3, y + 1, x + w - 1, y + 3, OUTLINE);
        g.fill(x + 1, y + h - 3, x + 2, y + h - 1, OUTLINE);
        g.fill(x + w - 2, y + h - 2, x + w - 1, y + h - 1, OUTLINE);
        g.fill(x + 1, y + 2, x + w - 1, y + h - 1, PANEL);
        g.fill(x + 2, y + 1, x + w - 3, y + h - 1, PANEL);
        g.fill(x + 2, y + 1, x + w - 3, y + 3, BEVEL_LIGHT);
        g.fill(x + 1, y + 2, x + 3, y + h - 3, BEVEL_LIGHT);
        g.fill(x + 3, y + 3, x + 4, y + 4, BEVEL_LIGHT);
        g.fill(x + 3, y + h - 3, x + w - 2, y + h - 1, BEVEL_DARK);
        g.fill(x + w - 3, y + 3, x + w - 1, y + h - 2, BEVEL_DARK);
        g.fill(x + w - 4, y + h - 4, x + w - 3, y + h - 3, BEVEL_DARK);
    }

    /** A vanilla slot; picked ones get a green tint under the item and a tick over it. */
    private void drawSlot(GuiGraphics g, Font font, Player player, int index, int mx, int my) {
        PickGridLayout.Box p = layout.slot(index);
        if (p == null) return;
        int x = p.x() + 1;
        int y = p.y() + 1;
        boolean on = picked.contains(index);
        g.blitSprite(SLOT_SPRITE, p.x(), p.y(), SLOT, SLOT);
        if (on) g.fill(x, y, x + 16, y + 16, PICKED_TINT);
        ItemStack stack = CarriedSlots.stack(player, index);
        if (!stack.isEmpty()) {
            g.renderItem(stack, x, y);
            g.renderItemDecorations(font, stack, x, y);
        }
        if (p.contains(mx, my)) {
            g.fillGradient(RenderType.guiOverlay(), x, y, x + 16, y + 16, HOVER, HOVER, 0);
        }
        if (on) {
            g.pose().pushPose();
            g.pose().translate(0, 0, 300);
            g.drawString(font, "\u2714", x + 16 - font.width("\u2714") + 1, y - 1, TICK, true);
            g.pose().popPose();
        }
    }
}
