package games.brennan.dungeontrain.client.menu;

import games.brennan.dungeontrain.client.links.SocialLinks;
import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.network.chat.Component;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;

/**
 * The pause menu's Socials icon, beside Discord: it shows each of Dungeon Train's social accounts
 * in turn, one a second, so it reads as "our socials" without a word. Clicking it shows or hides
 * the row of all of them under the menu ({@link PauseMenuSocialsRow}).
 */
@OnlyIn(Dist.CLIENT)
public final class SocialsToggleButton extends Button {

    /** How long each platform's mark shows. */
    static final long CYCLE_MS = 1000L;

    public SocialsToggleButton(int size, Component narration, OnPress onPress) {
        super(0, 0, size, size, narration, onPress, DEFAULT_NARRATION);
    }

    /** Which account shows at {@code millis}: the next one every {@link #CYCLE_MS}. */
    static int indexAt(long millis, int count) {
        return (int) Math.floorMod(millis / CYCLE_MS, (long) count);
    }

    @Override
    protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        String id = SocialLinks.ALL.get(indexAt(Util.getMillis(), SocialLinks.ALL.size())).id();
        SocialIconButton.draw(g, id, getX(), getY(), getWidth(), getHeight(), isHoveredOrFocused());
    }
}
