package games.brennan.dungeontrain.client.nap.party;

import games.brennan.dungeontrain.nap.party.PartySave;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.network.chat.Component;

/** The bed screen's main button: always red when it kills, blue under the cursor when it asks, else plain. */
final class PartyMainButton extends Button {

    private static final int RED = 0xFFD42222, RED_HOT = 0xFFFF2E2E, RED_EDGE = 0xFFFF7A7A;
    private static final int BLUE_HOT = 0xFF2467B8, BLUE_EDGE = 0xFF8CC4FF;
    private static final int WHITE = 0xFFFFFFFF;

    private final PartySave.Button kind;

    PartyMainButton(int x, int y, int w, int h, Component label, PartySave.Button kind, OnPress press) {
        super(x, y, w, h, label, press, DEFAULT_NARRATION);
        this.kind = kind;
    }

    @Override
    protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        boolean hot = isHoveredOrFocused();
        boolean red = kind == PartySave.Button.LEAVE_BEHIND;
        if (!red && !(hot && kind == PartySave.Button.REQUEST_SLEEP)) {
            super.renderWidget(g, mouseX, mouseY, partialTick);
            return;
        }
        int edge = red ? (hot ? WHITE : RED_EDGE) : BLUE_EDGE;
        g.fill(getX(), getY(), getRight(), getBottom(), edge);
        g.fill(getX() + 1, getY() + 1, getRight() - 1, getBottom() - 1, red ? (hot ? RED_HOT : RED) : BLUE_HOT);
        renderScrollingString(g, Minecraft.getInstance().font, 2, WHITE);
    }
}
