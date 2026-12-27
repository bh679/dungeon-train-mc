package games.brennan.dungeontrain.client.hack;

import games.brennan.dungeontrain.client.widget.InventoryPickGrid;
import games.brennan.dungeontrain.compat.CarriedSlots;
import games.brennan.dungeontrain.net.DungeonTrainNet;
import games.brennan.dungeontrain.net.HackReportPacket;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.BundleContents;
import net.minecraft.world.item.component.ItemContainerContents;

import java.util.List;

/**
 * "Report hacked items: pick them": the player's inventory and backpack as a grid of slots; click to tick any number, then
 * [Report] sends them in one {@link HackReportPacket}. Opened at the end of a "Hacked item" report
 * ({@link HackReportFlowScreen}); the slot the chat prompt was about, or else the held item,
 * starts ticked. A ticked shulker, bundle or backpack has everything inside it checked by the server.
 *
 * <p>Only slot numbers leave the client: the server reads the stacks itself.</p>
 */
public final class HackReportPickerScreen extends Screen {

    private static final int GAP = InventoryPickGrid.GAP;
    private static final int BUTTON_H = 20;
    private static final int WARN = 0xAA0000;

    private final Screen parent;
    private final String category;
    private final String comment;
    private final String found;
    private final String when;
    private final String source;
    private final InventoryPickGrid grid;
    private boolean warnEmpty;

    public HackReportPickerScreen(Screen parent, String category, String comment, String found, String when,
                                  String source, List<Integer> preTicked) {
        super(Component.translatable("screen.dungeontrain.hack_report_picker.title"));
        this.parent = parent;
        this.category = category;
        this.comment = comment == null ? "" : comment;
        this.found = found == null ? "" : found;
        this.when = when == null ? "" : when;
        this.source = source;
        this.grid = new InventoryPickGrid(preTicked, this::rebuildWidgets);
    }

    /** Open the picker on the next frame, {@code preTicked} (or the held item) ticked; {@code parent} is shown again after. */
    public static void open(Screen parent, String category, String comment, String found, String when, String source,
                            List<Integer> preTicked) {
        Minecraft mc = Minecraft.getInstance();
        mc.tell(() -> {
            if (mc.player == null) return;
            List<Integer> start = preTicked;
            if (start.isEmpty()) {
                int held = mc.player.getInventory().selected;
                if (!mc.player.getInventory().getItem(held).isEmpty()) start = List.of(held);
            }
            mc.setScreen(new HackReportPickerScreen(parent, category, comment, found, when, source, start));
        });
    }

    @Override
    protected void init() {
        grid.centre(width, height, GAP + BUTTON_H, minecraft == null ? null : minecraft.player);
        int left = grid.left();
        int by = grid.bottom() + GAP;
        int bw = (grid.width() - GAP) / 2;
        Button report = Button.builder(Component.translatable("screen.dungeontrain.hack_report_picker.report"), b -> submit())
            .bounds(left, by, bw, BUTTON_H)
            .tooltip(Tooltip.create(Component.translatable("screen.dungeontrain.hack_report_picker.report.tip")))
            .build();
        Button cancel = Button.builder(Component.translatable("screen.dungeontrain.hack_report_picker.cancel"), b -> onClose())
            .bounds(left + bw + GAP, by, grid.width() - bw - GAP, BUTTON_H)
            .build();
        addRenderableWidget(report);
        addRenderableWidget(cancel);
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (minecraft != null && minecraft.player != null && grid.click(mx, my, minecraft.player)) {
            warnEmpty = false;
            return true;
        }
        return super.mouseClicked(mx, my, button);
    }

    @Override
    public void render(GuiGraphics g, int mx, int my, float partial) {
        renderBackground(g, mx, my, partial);
        if (minecraft == null || minecraft.player == null) return;
        Player player = minecraft.player;
        grid.render(g, font, title, player, mx, my);
        drawSummary(g, player);
        for (var w : renderables) w.render(g, mx, my, partial);
        grid.renderTooltip(g, font, player, mx, my);
    }

    @Override
    public void renderBackground(GuiGraphics g, int mx, int my, float partial) {
        renderTransparentBackground(g);
    }

    private void drawSummary(GuiGraphics g, Player player) {
        Component line;
        int colour = InventoryPickGrid.TEXT;
        if (warnEmpty) {
            line = Component.translatable("screen.dungeontrain.hack_report_picker.none");
            colour = WARN;
        } else {
            int inside = 0;
            for (int i : grid.picked()) inside += countInside(CarriedSlots.stack(player, i));
            line = inside > 0
                ? Component.translatable("screen.dungeontrain.hack_report_picker.summary_inside", grid.picked().size(), inside)
                : Component.translatable("screen.dungeontrain.hack_report_picker.summary", grid.picked().size());
        }
        grid.drawSummary(g, font, line, colour);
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
        if (grid.picked().isEmpty()) {
            warnEmpty = true;
            return;
        }
        DungeonTrainNet.sendToServer(new HackReportPacket(category, comment, found, when, source,
            grid.picked()));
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
        return grid.picked();
    }
}
