package games.brennan.dungeontrain.client.join;

import games.brennan.dungeontrain.config.ContentMode;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;

/**
 * "Can't join this server": the server is for the other mode. A server is Adult or Kid for everybody on
 * it, so there is nothing to accept here, only Back. The two mode buttons show which the server is and
 * cannot be pressed; the mode is changed in Options.
 */
@OnlyIn(Dist.CLIENT)
public final class CantJoinServerScreen extends Screen {

    private final Screen back;
    private final ContentMode serverMode;
    private JoinCardLayout card;

    public CantJoinServerScreen(Screen back, ContentMode serverMode) {
        super(Component.translatable("gui.dungeontrain.cant_join.title"));
        this.back = back;
        this.serverMode = serverMode;
    }

    @Override
    protected void init() {
        boolean kidServer = serverMode.isKid();
        card = new JoinCardLayout(this.font, this.width)
                .text(Component.translatable("gui.dungeontrain.cant_join.for"), JoinCardLayout.WHITE);
        // The player is in the other mode from the server's, or this card would not be showing.
        Component why = Component.translatable(kidServer
                ? "gui.dungeontrain.cant_join.adult_player" : "gui.dungeontrain.cant_join.kid_player");
        int whyHeight = this.font.split(why, card.innerWidth()).size() * JoinCardLayout.LINE;
        int modesHeight = JoinCardLayout.BUTTON_H + JoinCardLayout.GAP;
        card.place(this.width, this.height, modesHeight + whyHeight + JoinCardLayout.GAP);

        int half = (card.innerWidth() - JoinCardLayout.GAP) / 2;
        addMode(ContentMode.ADULT, card.left(), half);
        addMode(ContentMode.KID, card.left() + card.innerWidth() - half, half);
        whyY = card.widgetsY() + modesHeight;
        whyText = why;

        this.addRenderableWidget(Button.builder(Component.translatable("gui.dungeontrain.join.back"), b -> onClose())
                .bounds(card.left(), card.buttonY(), card.innerWidth(), JoinCardLayout.BUTTON_H).build());
    }

    private int whyY;
    private Component whyText = Component.empty();

    /** One of the two locked mode buttons; the server's own is the lit one. */
    private void addMode(ContentMode mode, int x, int width) {
        boolean lit = mode == serverMode;
        Component label = Component.translatable(mode.isKid()
                ? "gui.dungeontrain.content_mode.kid" : "gui.dungeontrain.content_mode.adult");
        Button button = Button.builder(
                        lit ? Component.literal("\u2714 ").append(label).withStyle(ChatFormatting.GREEN) : label, b -> {})
                .bounds(x, card.widgetsY(), width, JoinCardLayout.BUTTON_H).build();
        button.active = false;
        this.addRenderableWidget(button);
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.renderBackground(g, mouseX, mouseY, partialTick);
        card.render(g, this.title);
        int y = whyY;
        for (var line : this.font.split(whyText, card.innerWidth())) {
            g.drawString(this.font, line, card.left(), y, JoinCardLayout.GREY, false);
            y += JoinCardLayout.LINE;
        }
    }

    @Override
    public void onClose() {
        Minecraft.getInstance().setScreen(back);
    }
}
