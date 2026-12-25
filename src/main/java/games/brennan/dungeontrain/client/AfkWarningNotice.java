package games.brennan.dungeontrain.client;

import games.brennan.dungeontrain.DungeonTrain;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.util.FormattedCharSequence;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientChatReceivedEvent;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;

import java.util.List;

/**
 * Keeps the multiplayer away warning readable while a screen is open.
 *
 * <p>The server sends the warning as chat ({@code event/MultiplayerAfk}). By then the game has
 * usually opened its menu for the idle player ({@link AfkAutoPause}), and chat behind a screen is
 * blurred, so the one line that matters could not be read. This draws the same line, sharp, along
 * the bottom of whatever screen is open, until the player presses or moves something.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID, value = Dist.CLIENT)
public final class AfkWarningNotice {

    /** Both warning lines start with this key ({@code .host} for a lone host). */
    static final String KEY_PREFIX = "chat.dungeontrain.afk.warning";
    private static final int TEXT_COLOR = 0xFFFFFF55;
    private static final int BACKDROP = 0xD0000000;
    private static final int PADDING = 4;
    private static final int BOTTOM_MARGIN = 6;
    /** Mouse travel, in window pixels, that counts as the player being back. */
    private static final double MOUSE_SLACK = 4.0;

    private static Component notice;
    private static double mouseX;
    private static double mouseY;

    private AfkWarningNotice() {}

    /** True for the away warning lines, by translation key, so every language matches. */
    static boolean isWarning(Component message) {
        return message.getContents() instanceof TranslatableContents contents
            && contents.getKey().startsWith(KEY_PREFIX);
    }

    @SubscribeEvent
    public static void onChat(ClientChatReceivedEvent.System event) {
        if (event.isOverlay() || !isWarning(event.getMessage())) return;
        Minecraft mc = Minecraft.getInstance();
        notice = event.getMessage();
        mouseX = mc.mouseHandler.xpos();
        mouseY = mc.mouseHandler.ypos();
    }

    @SubscribeEvent
    public static void onRender(ScreenEvent.Render.Post event) {
        if (notice == null) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || moved(mc.mouseHandler.xpos(), mc.mouseHandler.ypos())) {
            notice = null;
            return;
        }
        draw(event.getGuiGraphics(), mc.font, event.getScreen().width, event.getScreen().height);
    }

    private static boolean moved(double x, double y) {
        return Math.abs(x - mouseX) > MOUSE_SLACK || Math.abs(y - mouseY) > MOUSE_SLACK;
    }

    private static void draw(GuiGraphics graphics, Font font, int width, int height) {
        List<FormattedCharSequence> lines = font.split(notice, Math.max(120, width - 40));
        int textWidth = 0;
        for (FormattedCharSequence line : lines) textWidth = Math.max(textWidth, font.width(line));
        int boxHeight = lines.size() * font.lineHeight + PADDING * 2;
        int top = height - BOTTOM_MARGIN - boxHeight;
        int left = (width - textWidth) / 2 - PADDING;
        graphics.pose().pushPose();
        graphics.pose().translate(0.0F, 0.0F, 400.0F);
        graphics.fill(left, top, left + textWidth + PADDING * 2, top + boxHeight, BACKDROP);
        int y = top + PADDING;
        for (FormattedCharSequence line : lines) {
            graphics.drawString(font, line, (width - font.width(line)) / 2, y, TEXT_COLOR, false);
            y += font.lineHeight;
        }
        graphics.pose().popPose();
    }

    /** Drop the notice: what it warned of has happened. */
    static void clear() {
        notice = null;
    }

    @SubscribeEvent
    public static void onKey(InputEvent.Key event) {
        notice = null;
    }

    @SubscribeEvent
    public static void onMouseButton(InputEvent.MouseButton.Pre event) {
        notice = null;
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        notice = null;
    }
}
