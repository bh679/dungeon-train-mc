package games.brennan.dungeontrain.client.hack;

import games.brennan.dungeontrain.net.DungeonTrainNet;
import games.brennan.dungeontrain.net.HackReportPacket;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.BundleContents;
import net.minecraft.world.item.component.ItemContainerContents;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * "Report hacked items: pick them": the player's inventory as a grid of slots; click to tick any number, then
 * [Report] sends them in one {@link HackReportPacket}. Opened at the end of a "Hacked item" report
 * ({@link HackReportFlowScreen}); the slot the chat prompt was about, or else the held item,
 * starts ticked. A ticked shulker, bundle or backpack has everything inside it checked by the server.
 *
 * <p>Only slot numbers leave the client: the server reads the stacks itself.</p>
 */
public final class HackReportPickerScreen extends Screen {

    static final int SLOT = 18;
    private static final int PAD = 7;
    private static final int COLS = 9;
    private static final int GRID_W = COLS * SLOT;
    /** Gap between the armour column and the grid, and above the hotbar (vanilla's 4). */
    private static final int GAP = 4;
    /** Top of the slots, under the title. */
    private static final int SLOTS_TOP = 18;
    private static final int BUTTON_H = 20;
    /** Inventory index of the first armour slot (feet) and of the offhand. */
    private static final int ARMOUR_FIRST = 36;
    private static final int OFFHAND = 40;

    /** Vanilla slot sprite, so slots look like (and are re-skinned with) every vanilla container. */
    private static final ResourceLocation SLOT_SPRITE = ResourceLocation.withDefaultNamespace("container/slot");

    /** Vanilla container panel colours: fill, light bevel, dark bevel, outline. */
    private static final int PANEL = 0xFFC6C6C6;
    private static final int BEVEL_LIGHT = 0xFFFFFFFF;
    private static final int BEVEL_DARK = 0xFF555555;
    private static final int OUTLINE = 0xFF000000;
    /** Vanilla container label grey. */
    private static final int TEXT = 0x404040;
    private static final int WARN = 0xAA0000;
    private static final int PICKED_TINT = 0x9040C040;
    private static final int HOVER = 0x80FFFFFF;
    private static final int TICK = 0xFFFF55;

    private final Screen parent;
    private final String category;
    private final String comment;
    private final String found;
    private final String when;
    private final String source;
    private final Set<Integer> picked = new LinkedHashSet<>();
    private boolean warnEmpty;
    private int left;
    private int top;

    public HackReportPickerScreen(Screen parent, String category, String comment, String found, String when,
                                  String source, int preTicked) {
        super(Component.translatable("screen.dungeontrain.hack_report_picker.title"));
        this.parent = parent;
        this.category = category;
        this.comment = comment == null ? "" : comment;
        this.found = found == null ? "" : found;
        this.when = when == null ? "" : when;
        this.source = source;
        if (preTicked >= 0) picked.add(preTicked);
    }

    /** Open the picker on the next frame; {@code parent} is shown again after. */
    public static void open(Screen parent, String category, String comment, String found, String when, String source,
                            int preTicked) {
        Minecraft mc = Minecraft.getInstance();
        mc.tell(() -> {
            if (mc.player == null) return;
            int start = preTicked;
            if (start < 0) {
                int held = mc.player.getInventory().selected;
                if (!mc.player.getInventory().getItem(held).isEmpty()) start = held;
            }
            mc.setScreen(new HackReportPickerScreen(parent, category, comment, found, when, source, start));
        });
    }

    /** Left edge of the 9-wide grid: right of the armour column. */
    private int gridX() {
        return left + PAD + SLOT + GAP;
    }

    private int panelW() {
        return PAD + SLOT + GAP + GRID_W + PAD;
    }

    /** Top of the summary lines: under the offhand, the lowest slot. */
    private int summaryY() {
        return top + SLOTS_TOP + SLOT * 4 + GAP + SLOT + GAP;
    }

    private int panelH() {
        return summaryY() - top + 20 + PAD - 1;
    }

    @Override
    protected void init() {
        int total = panelH() + GAP + BUTTON_H;
        left = (width - panelW()) / 2;
        top = (height - total) / 2;
        int by = top + panelH() + GAP;
        int bw = (panelW() - GAP) / 2;
        Button report = Button.builder(Component.translatable("screen.dungeontrain.hack_report_picker.report"), b -> submit())
            .bounds(left, by, bw, BUTTON_H)
            .tooltip(Tooltip.create(Component.translatable("screen.dungeontrain.hack_report_picker.report.tip")))
            .build();
        Button cancel = Button.builder(Component.translatable("screen.dungeontrain.hack_report_picker.cancel"), b -> onClose())
            .bounds(left + bw + GAP, by, panelW() - bw - GAP, BUTTON_H)
            .build();
        addRenderableWidget(report);
        addRenderableWidget(cancel);
    }

    /**
     * Screen x/y of inventory slot {@code index}, laid out like the survival inventory: armour in a column on
     * the left (helmet at the top) with the offhand under it, the 3x9 grid beside it, the hotbar under the grid.
     */
    private int[] slotPos(int index) {
        int gy = top + SLOTS_TOP;
        if (index >= 9 && index < 36) {
            int row = (index - 9) / COLS;
            return new int[] {gridX() + ((index - 9) % COLS) * SLOT, gy + row * SLOT};
        }
        if (index >= 0 && index < 9) return new int[] {gridX() + index * SLOT, gy + SLOT * 3 + GAP};
        int ax = left + PAD;
        if (index >= ARMOUR_FIRST && index < OFFHAND) return new int[] {ax, gy + (OFFHAND - 1 - index) * SLOT};
        if (index == OFFHAND) return new int[] {ax, gy + SLOT * 4 + GAP};
        return null;
    }

    private int slotAt(double mx, double my) {
        for (int i = 0; i <= OFFHAND; i++) {
            int[] p = slotPos(i);
            if (p != null && mx >= p[0] && mx < p[0] + SLOT && my >= p[1] && my < p[1] + SLOT) return i;
        }
        return -1;
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        int slot = slotAt(mx, my);
        if (slot >= 0 && minecraft != null && minecraft.player != null
            && !minecraft.player.getInventory().getItem(slot).isEmpty()) {
            if (!picked.remove(slot)) picked.add(slot);
            warnEmpty = false;
            return true;
        }
        return super.mouseClicked(mx, my, button);
    }

    @Override
    public void render(GuiGraphics g, int mx, int my, float partial) {
        renderBackground(g, mx, my, partial);
        if (minecraft == null || minecraft.player == null) return;
        Inventory inv = minecraft.player.getInventory();
        drawPanel(g, left, top, panelW(), panelH());
        g.drawString(font, title, left + PAD + 1, top + 6, TEXT, false);
        for (int i = 0; i <= OFFHAND; i++) drawSlot(g, inv, i, mx, my);
        drawSummary(g, inv);
        for (var w : renderables) w.render(g, mx, my, partial);
        int hover = slotAt(mx, my);
        if (hover >= 0 && !inv.getItem(hover).isEmpty()) {
            g.renderTooltip(font, inv.getItem(hover), mx, my);
        }
    }

    @Override
    public void renderBackground(GuiGraphics g, int mx, int my, float partial) {
        renderTransparentBackground(g);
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
    private void drawSlot(GuiGraphics g, Inventory inv, int index, int mx, int my) {
        int[] p = slotPos(index);
        if (p == null) return;
        int x = p[0] + 1;
        int y = p[1] + 1;
        boolean on = picked.contains(index);
        g.blitSprite(SLOT_SPRITE, p[0], p[1], SLOT, SLOT);
        if (on) g.fill(x, y, x + 16, y + 16, PICKED_TINT);
        ItemStack stack = inv.getItem(index);
        if (!stack.isEmpty()) {
            g.renderItem(stack, x, y);
            g.renderItemDecorations(font, stack, x, y);
        }
        if (mx >= p[0] && mx < p[0] + SLOT && my >= p[1] && my < p[1] + SLOT) {
            g.fillGradient(RenderType.guiOverlay(), x, y, x + 16, y + 16, HOVER, HOVER, 0);
        }
        if (on) {
            g.pose().pushPose();
            g.pose().translate(0, 0, 300);
            g.drawString(font, "\u2714", x + 16 - font.width("\u2714") + 1, y - 1, TICK, true);
            g.pose().popPose();
        }
    }

    private void drawSummary(GuiGraphics g, Inventory inv) {
        Component line;
        int colour = TEXT;
        if (warnEmpty) {
            line = Component.translatable("screen.dungeontrain.hack_report_picker.none");
            colour = WARN;
        } else {
            int inside = 0;
            for (int i : picked) inside += countInside(inv.getItem(i));
            line = inside > 0
                ? Component.translatable("screen.dungeontrain.hack_report_picker.summary_inside", picked.size(), inside)
                : Component.translatable("screen.dungeontrain.hack_report_picker.summary", picked.size());
        }
        int lineY = summaryY();
        for (var part : font.split(line, panelW() - PAD * 2 - 2)) {
            g.drawString(font, part, left + PAD + 1, lineY, colour, false);
            lineY += 10;
        }
    }

    /** Items packed inside {@code stack}, one level of shulker box or bundle (what the client can see). Pure. */
    static int countInside(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return 0;
        int n = 0;
        ItemContainerContents box = stack.get(DataComponents.CONTAINER);
        if (box != null) for (ItemStack s : box.nonEmptyItems()) n++;
        BundleContents bundle = stack.get(DataComponents.BUNDLE_CONTENTS);
        if (bundle != null) n += bundle.size();
        return n;
    }

    private void submit() {
        if (picked.isEmpty()) {
            warnEmpty = true;
            return;
        }
        DungeonTrainNet.sendToServer(new HackReportPacket(category, comment, found, when, source,
            new ArrayList<>(picked)));
        onClose();
    }

    @Override
    public void onClose() {
        if (minecraft != null) minecraft.setScreen(parent);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    /** For tests: the slots picked, in order. */
    List<Integer> picked() {
        return List.copyOf(picked);
    }
}
