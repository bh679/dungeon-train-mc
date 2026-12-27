package games.brennan.dungeontrain.client;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.List;

/**
 * What the away host finds on their return: why the world stands still, and one button. Any key
 * or click is them being back, so the pause ends on the first thing they touch.
 */
public final class WorldPausedHostScreen extends Screen {

    private static final int BUTTON_WIDTH = 150;
    private static final int BUTTON_HEIGHT = 20;
    private static final int BUTTON_GAP = 6;

    private static final List<Component> LINES =
        List.of(Component.translatable("gui.dungeontrain.world_paused.host"));

    public WorldPausedHostScreen() {
        super(WorldPausedHeading.TITLE);
    }

    @Override
    protected void init() {
        int y = WorldPausedHeading.bottom(this.font, this.width, LINES) + BUTTON_GAP;
        addRenderableWidget(Button.builder(Component.translatable("menu.returnToGame"),
                b -> WorldPauseClient.hostIsBack())
            .bounds((this.width - BUTTON_WIDTH) / 2, y, BUTTON_WIDTH, BUTTON_HEIGHT).build());
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.render(graphics, mouseX, mouseY, partialTick);
        WorldPausedHeading.draw(graphics, this.font, this.width, LINES);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        WorldPauseClient.hostIsBack();
        return true;
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        WorldPauseClient.hostIsBack();
        return true;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public boolean shouldCloseOnEsc() {
        return false;
    }
}
