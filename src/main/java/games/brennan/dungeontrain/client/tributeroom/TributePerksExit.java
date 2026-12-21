package games.brennan.dungeontrain.client.tributeroom;

import games.brennan.dungeonperks.client.perks.PerksHotkeyClient;
import games.brennan.dungeonperks.client.perks.PerksScreen;
import games.brennan.dungeontrain.DungeonTrain;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ScreenEvent;
import org.lwjgl.glfw.GLFW;

/**
 * The death screens' "exit" chip on the perks menu while it is fullscreen off the tribute room's TV: the
 * way back onto the TV, as Esc is. The menu is the Dungeon Perks mod's, so the chip is drawn over it, in
 * its header, left of the Skip button.
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID, value = Dist.CLIENT)
public final class TributePerksExit {

    /** Clear of the menu's own Skip button (80 wide, 8 in from the right), with a gap between the two. */
    private static final int RIGHT = 8 + 80 + 6;
    private static final int HEIGHT = 14, TOP = 5, PAD = 8;
    private static final int BG = 0x66000000, BG_HOVER = 0x99FFFFFF;
    private static final int BORDER = 0xFF2A2D33, TEXT = 0xFF8A909A, TEXT_HOVER = 0xFF101010;

    private TributePerksExit() {}

    private static Component label() {
        return Component.translatable("gui.dungeontrain.death.exit");
    }

    private static int width(Font font) {
        return font.width(label()) + PAD * 2;
    }

    private static boolean over(int screenWidth, double mx, double my) {
        int w = width(Minecraft.getInstance().font), x = screenWidth - RIGHT - w;
        return mx >= x && mx < x + w && my >= TOP && my < TOP + HEIGHT;
    }

    @SubscribeEvent
    public static void onRender(ScreenEvent.Render.Post event) {
        if (!(event.getScreen() instanceof PerksScreen menu) || !TributeTvVisit.isLifted(menu)) return;
        GuiGraphics g = event.getGuiGraphics();
        Font font = Minecraft.getInstance().font;
        int w = width(font), x = menu.width - RIGHT - w;
        boolean hover = over(menu.width, event.getMouseX(), event.getMouseY());
        g.fill(x, TOP, x + w, TOP + HEIGHT, hover ? BG_HOVER : BG);
        g.renderOutline(x, TOP, w, HEIGHT, hover ? 0xFFFFFFFF : BORDER);
        g.drawString(font, label(), x + PAD, TOP + (HEIGHT - font.lineHeight) / 2 + 1, hover ? TEXT_HOVER : TEXT, false);
    }

    @SubscribeEvent
    public static void onClick(ScreenEvent.MouseButtonPressed.Pre event) {
        if (event.getButton() != GLFW.GLFW_MOUSE_BUTTON_LEFT) return;
        if (!(event.getScreen() instanceof PerksScreen menu) || !TributeTvVisit.isLifted(menu)) return;
        if (!over(menu.width, event.getMouseX(), event.getMouseY())) return;
        event.setCanceled(true);
        Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0F));
        TributeTvVisit.leaveZoom(menu);
    }

    /** The perks key that brought the menu up takes it down too, back onto the TV: not on to the recap, as Next is. */
    @SubscribeEvent
    public static void onKey(ScreenEvent.KeyPressed.Pre event) {
        if (!PerksHotkeyClient.key().matches(event.getKeyCode(), event.getScanCode())) return;
        if (!(event.getScreen() instanceof PerksScreen menu) || !TributeTvVisit.isLifted(menu)) return;
        event.setCanceled(true);
        TributeTvVisit.leaveZoom(menu);
    }
}
