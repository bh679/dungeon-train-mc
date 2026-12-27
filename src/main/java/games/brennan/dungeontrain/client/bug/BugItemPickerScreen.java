package games.brennan.dungeontrain.client.bug;

import games.brennan.dungeontrain.client.widget.InventoryPickGrid;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.function.Consumer;

/**
 * "Which items is this about?": the inventory and backpack to tick, opened from the chest button at the end of the
 * {@code /bug} text box. Done hands back the ticked slots (none is fine), Cancel or Esc the ones it opened
 * with; {@code onDone} runs once the parent is showing again, so it can write into the parent's rebuilt fields.
 */
public final class BugItemPickerScreen extends Screen {

    private static final int BUTTON_H = 20;
    private static final int GAP = InventoryPickGrid.GAP;

    private final @Nullable Screen parent;
    private final List<Integer> before;
    private final Consumer<List<Integer>> onDone;
    private final InventoryPickGrid grid;
    private boolean closed;

    public BugItemPickerScreen(@Nullable Screen parent, List<Integer> picked, Consumer<List<Integer>> onDone) {
        super(Component.translatable("screen.dungeontrain.bug_items.title"));
        this.parent = parent;
        this.before = List.copyOf(picked);
        this.onDone = onDone;
        this.grid = new InventoryPickGrid(picked, this::rebuildWidgets);
    }

    @Override
    protected void init() {
        grid.centre(width, height, GAP + BUTTON_H, minecraft == null ? null : minecraft.player);
        int y = grid.bottom() + GAP;
        int w = (grid.width() - GAP) / 2;
        addRenderableWidget(Button.builder(CommonComponents.GUI_DONE, b -> close(grid.picked()))
            .bounds(grid.left(), y, w, BUTTON_H).build());
        addRenderableWidget(Button.builder(CommonComponents.GUI_CANCEL, b -> onClose())
            .bounds(grid.left() + w + GAP, y, grid.width() - w - GAP, BUTTON_H).build());
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (minecraft != null && minecraft.player != null && grid.click(mx, my, minecraft.player)) {
            return true;
        }
        return super.mouseClicked(mx, my, button);
    }

    @Override
    public void render(GuiGraphics g, int mx, int my, float partial) {
        renderBackground(g, mx, my, partial);
        if (minecraft == null || minecraft.player == null) return;
        var player = minecraft.player;
        grid.render(g, font, title, player, mx, my);
        grid.drawSummary(g, font,
            Component.translatable("screen.dungeontrain.hack_report_picker.summary", grid.picked().size()),
            InventoryPickGrid.TEXT);
        for (var w : renderables) w.render(g, mx, my, partial);
        grid.renderTooltip(g, font, player, mx, my);
    }

    @Override
    public void renderBackground(GuiGraphics g, int mx, int my, float partial) {
        renderTransparentBackground(g);
    }

    @Override
    public void onClose() {
        close(before);
    }

    private void close(List<Integer> result) {
        if (closed || minecraft == null) return;
        closed = true;
        minecraft.setScreen(parent);
        onDone.accept(result);
    }

    /** The run stays paused behind it exactly as it does behind the report form. */
    @Override
    public boolean isPauseScreen() {
        return parent != null && parent.isPauseScreen();
    }
}
