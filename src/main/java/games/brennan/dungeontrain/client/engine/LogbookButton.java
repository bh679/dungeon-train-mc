package games.brennan.dungeontrain.client.engine;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.function.BooleanSupplier;

/** The book on the Drifting Engine Block's screen that opens its Logbook, with the number of visits as its stack count. */
public final class LogbookButton extends Button {

    private static final int SIZE = 18, MAX_SHOWN = 99;
    private static final int LIGHT = 0xFFFFFFFF, DARK = 0xFF373737, FACE = 0xFF8B8B8B, FACE_HOVERED = 0xFFA0A0A0, FACE_OPEN = 0xFF5E5E5E;

    private final ItemStack book = new ItemStack(Items.BOOK);
    private final String count;
    private final BooleanSupplier open;

    public LogbookButton(int x, int y, int visits, BooleanSupplier open, Runnable toggle) {
        super(x, y, SIZE, SIZE, Component.translatable("gui.dungeontrain.logbook"), b -> toggle.run(), DEFAULT_NARRATION);
        this.count = countLabel(visits);
        this.open = open;
        setTooltip(Tooltip.create(getMessage()));
    }

    /** The count in the corner: nothing for none, and "99+" once two digits run out. */
    static String countLabel(int visits) {
        if (visits <= 0) return "";
        return visits > MAX_SHOWN ? MAX_SHOWN + "+" : Integer.toString(visits);
    }

    @Override
    protected void renderWidget(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        boolean pressed = open.getAsBoolean();
        int x = getX(), y = getY(), right = x + width, bottom = y + height;
        graphics.fill(x, y, right, bottom, pressed ? DARK : LIGHT);
        graphics.fill(x + 1, y + 1, right, bottom, pressed ? LIGHT : DARK);
        graphics.fill(x + 1, y + 1, right - 1, bottom - 1, isHoveredOrFocused() ? FACE_HOVERED : pressed ? FACE_OPEN : FACE);
        graphics.renderFakeItem(book, x + 1, y + 1);
        // Clear of the light edge, where white digits are lost. "99+" is as wide as the button, so it only moves up.
        graphics.renderItemDecorations(Minecraft.getInstance().font, book, count.length() > 2 ? x + 1 : x, y, count);
    }
}
