package games.brennan.dungeontrain.client;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

import java.util.List;

/**
 * What a guest sees while the world is held for an away host: the chat screen, so the history
 * shows and the typing box is ready with no button to reach it, under a heading that says why
 * nothing moves. Only Disconnect is a button.
 *
 * <p>It stays up for as long as the pause lasts: Escape does nothing and sending a line keeps it
 * open ({@link WorldPauseClient} closes it when the server says the world runs again).</p>
 */
public final class WorldPausedScreen extends ChatScreen {

    private static final int BUTTON_WIDTH = 150;
    private static final int BUTTON_HEIGHT = 20;
    private static final int BUTTON_GAP = 6;

    private final List<Component> lines;

    public WorldPausedScreen(String hostName) {
        super("");
        this.lines = List.of(
            Component.translatable("gui.dungeontrain.world_paused.guest.1", hostName),
            Component.translatable("gui.dungeontrain.world_paused.guest.2"));
    }

    @Override
    protected void init() {
        super.init();
        int y = WorldPausedHeading.bottom(this.font, this.width, lines) + BUTTON_GAP;
        addRenderableWidget(Button.builder(Component.translatable("menu.disconnect"),
                b -> DeathScreenLayoutHandler.goToTitleScreen())
            .bounds((this.width - BUTTON_WIDTH) / 2, y, BUTTON_WIDTH, BUTTON_HEIGHT).build());
        setInitialFocus(this.input);
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.render(graphics, mouseX, mouseY, partialTick);
        WorldPausedHeading.draw(graphics, this.font, this.width, lines);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == GLFW.GLFW_KEY_ESCAPE) return true;
        if (keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER) {
            // The chat screen closes itself after sending; this one sends and stays.
            String text = this.input.getValue();
            if (!text.isBlank()) handleChatInput(text, true);
            this.input.setValue("");
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean shouldCloseOnEsc() {
        return false;
    }
}
