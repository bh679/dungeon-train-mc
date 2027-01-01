package games.brennan.dungeontrain.compat.jade;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec2;
import snownee.jade.api.theme.IThemeHelper;
import snownee.jade.api.ui.Element;
import snownee.jade.api.ui.IDisplayHelper;

/** Gold absorption hearts in a Jade tooltip, drawn straight after the red ones with Minecraft's own sprites. */
final class AbsorptionHeartsElement extends Element {

    private static final ResourceLocation CONTAINER = ResourceLocation.withDefaultNamespace("hud/heart/container");
    private static final ResourceLocation FULL = ResourceLocation.withDefaultNamespace("hud/heart/absorbing_full");
    private static final ResourceLocation HALF = ResourceLocation.withDefaultNamespace("hud/heart/absorbing_half");

    private static final int HEART_SIZE = 9;
    /** Neighbouring hearts share their one-pixel outline. */
    private static final int HEART_STEP = 8;
    /** Hearts share that outline with the last red heart too; a number keeps clear of the health number. */
    private static final int HEARTS_OFFSET = HEART_STEP - HEART_SIZE;
    private static final int NUMBER_OFFSET = 4;
    /** Jade's own spacing between its heart and its health number. */
    private static final int TEXT_X = 10;
    private static final int TEXT_Y = 1;

    private final AbsorptionHearts hearts;
    private final int offset;

    AbsorptionHeartsElement(AbsorptionHearts hearts, boolean afterNumber) {
        this.hearts = hearts;
        this.offset = afterNumber || hearts.asNumber() ? NUMBER_OFFSET : HEARTS_OFFSET;
    }

    @Override
    public Vec2 getSize() {
        int width = hearts.asNumber()
            ? TEXT_X + Minecraft.getInstance().font.width(number())
            : (hearts.hearts() - 1) * HEART_STEP + HEART_SIZE;
        return new Vec2(offset + width, HEART_SIZE);
    }

    @Override
    public void render(GuiGraphics graphics, float x, float y, float maxX, float maxY) {
        IDisplayHelper display = IDisplayHelper.get();
        int left = (int) x + offset;
        int top = (int) y;
        // From the last to the first, as Jade and the health bar do.
        for (int i = hearts.hearts() - 1; i >= 0; i--) {
            int heartX = left + i * HEART_STEP;
            display.blitSprite(graphics, CONTAINER, heartX, top, HEART_SIZE, HEART_SIZE);
            display.blitSprite(graphics, hearts.isHalf(i) ? HALF : FULL, heartX, top, HEART_SIZE, HEART_SIZE);
        }
        if (hearts.asNumber()) {
            display.drawText(graphics, number(), left + TEXT_X, y + TEXT_Y, IThemeHelper.get().getNormalColor());
        }
    }

    private String number() {
        return Integer.toString(hearts.points());
    }
}
