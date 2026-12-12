package games.brennan.dungeontrain.client.hack;

import games.brennan.dungeontrain.net.DungeonTrainNet;
import games.brennan.dungeontrain.net.HackReportPacket;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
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
 * [Report] sends them in one {@link HackReportPacket}. Opened after the {@code /reporthack} form is submitted
 * with "Hacked item" ({@link HackReportSubmit}); the slot the chat prompt was about, or else the held item,
 * starts ticked. A ticked shulker, bundle or backpack has everything inside it checked by the server.
 *
 * <p>Only slot numbers leave the client: the server reads the stacks itself.</p>
 */
public final class HackReportPickerScreen extends Screen {

    static final int SLOT = 18;
    private static final int PAD = 8;
    private static final int COLS = 9;
    private static final int GRID_W = COLS * SLOT;
    /** Inventory index of the first armour slot (feet) and of the offhand. */
    private static final int ARMOUR_FIRST = 36;
    private static final int OFFHAND = 40;

    private static final int PANEL = 0xFFC6C6C6;
    private static final int PANEL_EDGE = 0xFF373737;
    private static final int SLOT_BG = 0xFF8B8B8B;
    private static final int PICKED_BG = 0xFFA08A5A;
    private static final int PICKED_EDGE = 0xFFFFAA00;
    private static final int TEXT = 0xFF3F3F3F;
    private static final int WARN = 0xFFAA0000;

    private final String category;
    private final String comment;
    private final String source;
    private final Set<Integer> picked = new LinkedHashSet<>();
    private boolean warnEmpty;
    private int left;
    private int top;

    public HackReportPickerScreen(String category, String comment, String source, int preTicked) {
        super(Component.translatable("screen.dungeontrain.hack_report_picker.title"));
        this.category = category;
        this.comment = comment == null ? "" : comment;
        this.source = source;
        if (preTicked >= 0) picked.add(preTicked);
    }

    /** Open the picker on the next frame (the form that submitted closes itself first). */
    public static void open(String category, String comment, String source, int preTicked) {
        Minecraft mc = Minecraft.getInstance();
        mc.tell(() -> {
            if (mc.player == null) return;
            int start = preTicked;
            if (start < 0) {
                int held = mc.player.getInventory().selected;
                if (!mc.player.getInventory().getItem(held).isEmpty()) start = held;
            }
            mc.setScreen(new HackReportPickerScreen(category, comment, source, start));
        });
    }

    private int panelW() {
        return GRID_W + PAD * 2;
    }

    private int panelH() {
        // title, 3 main rows, gap, hotbar, gap, armour + offhand row, summary (2 lines), buttons
        return PAD + 12 + SLOT * 3 + 4 + SLOT + 6 + SLOT + 6 + 22 + 20 + PAD;
    }

    @Override
    protected void init() {
        left = (width - panelW()) / 2;
        top = (height - panelH()) / 2;
        int by = top + panelH() - PAD - 20;
        int bw = (GRID_W - 4) / 2;
        Button report = Button.builder(Component.translatable("screen.dungeontrain.hack_report_picker.report"), b -> submit())
            .bounds(left + PAD, by, bw, 20)
            .tooltip(Tooltip.create(Component.translatable("screen.dungeontrain.hack_report_picker.report.tip")))
            .build();
        Button cancel = Button.builder(Component.translatable("screen.dungeontrain.hack_report_picker.cancel"), b -> onClose())
            .bounds(left + PAD + bw + 4, by, bw, 20)
            .build();
        addRenderableWidget(report);
        addRenderableWidget(cancel);
    }

    /** Screen x/y of inventory slot {@code index}, or null for one the grid doesn't show. */
    private int[] slotPos(int index) {
        int gx = left + PAD;
        int gy = top + PAD + 12;
        if (index >= 9 && index < 36) {
            int row = (index - 9) / COLS;
            return new int[] {gx + ((index - 9) % COLS) * SLOT, gy + row * SLOT};
        }
        if (index >= 0 && index < 9) return new int[] {gx + index * SLOT, gy + SLOT * 3 + 4};
        int ay = gy + SLOT * 4 + 4 + 6;
        // Armour helmet → boots left to right (inventory 39..36), then a gap, then the offhand.
        if (index >= ARMOUR_FIRST && index < OFFHAND) return new int[] {gx + (OFFHAND - 1 - index) * SLOT, ay};
        if (index == OFFHAND) return new int[] {gx + 5 * SLOT, ay};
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
        g.fill(left - 2, top - 2, left + panelW() + 2, top + panelH() + 2, PANEL_EDGE);
        g.fill(left, top, left + panelW(), top + panelH(), PANEL);
        g.drawString(font, title, left + PAD, top + PAD, TEXT, false);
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

    private void drawSlot(GuiGraphics g, Inventory inv, int index, int mx, int my) {
        int[] p = slotPos(index);
        if (p == null) return;
        boolean on = picked.contains(index);
        g.fill(p[0], p[1], p[0] + SLOT, p[1] + SLOT, PANEL_EDGE);
        g.fill(p[0] + 1, p[1] + 1, p[0] + SLOT - 1, p[1] + SLOT - 1, on ? PICKED_BG : SLOT_BG);
        ItemStack stack = inv.getItem(index);
        if (!stack.isEmpty()) {
            g.renderItem(stack, p[0] + 1, p[1] + 1);
            g.renderItemDecorations(font, stack, p[0] + 1, p[1] + 1);
        }
        if (on) {
            g.renderOutline(p[0], p[1], SLOT, SLOT, PICKED_EDGE);
            g.pose().pushPose();
            g.pose().translate(0, 0, 300);
            g.drawString(font, "✔", p[0] + SLOT - 7, p[1] + 1, 0xFFFFFF55, true);
            g.pose().popPose();
        }
        if (mx >= p[0] && mx < p[0] + SLOT && my >= p[1] && my < p[1] + SLOT) {
            g.fill(p[0] + 1, p[1] + 1, p[0] + SLOT - 1, p[1] + SLOT - 1, 0x40FFFFFF);
        }
    }

    private void drawSummary(GuiGraphics g, Inventory inv) {
        int y = top + PAD + 12 + SLOT * 5 + 4 + 6 + 6;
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
        int lineY = y;
        for (var part : font.split(line, GRID_W)) {
            g.drawString(font, part, left + PAD, lineY, colour, false);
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
        DungeonTrainNet.sendToServer(new HackReportPacket(category, comment, source, new ArrayList<>(picked)));
        onClose();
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
