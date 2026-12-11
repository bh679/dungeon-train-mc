package games.brennan.dungeontrain.client;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.item.CosmicAppleEnderChestRefusal;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.util.Mth;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientChatReceivedEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;

/**
 * The Cosmic Apple's line when it won't go in the Ender Chest ({@link CosmicAppleEnderChestRefusal}), or goes
 * into a drifting carriage's storage ({@code item.CosmicAppleDriftNotice}); sent
 * as an action-bar message, drawn centred just above the open chest panel for a couple of seconds and
 * fading out instead, since the action bar sits under the screen's dark backdrop. With no container screen
 * open it is left on the action bar. Every attempt restarts the timer; it keeps the same line unless
 * that line first appeared {@link #REROLL_AFTER_MS} or more ago, so a drag across a row reads as one message.
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID, value = Dist.CLIENT)
public final class CosmicAppleRefusalNotice {

    /** How long a line stays up after the last attempt. */
    static final long SHOW_MS = 2000L;
    /** The last part of {@link #SHOW_MS} over which it fades out. */
    static final long FADE_MS = 500L;
    /** A fresh attempt this long after the line first appeared picks a new line. */
    static final long REROLL_AFTER_MS = 1000L;
    /** Gap between the text and the top of the chest panel. */
    private static final int GAP_ABOVE_PANEL = 4;
    private static final int TEXT_RGB = 0xFFFFFF;
    /** Below this alpha the font renderer draws fully opaque, so stop drawing instead. */
    private static final int MIN_ALPHA = 5;

    private static Component line;
    private static int containerId = -1;
    private static long firstShownAt;
    private static long lastAttemptAt;

    private CosmicAppleRefusalNotice() {}

    @SubscribeEvent
    public static void onActionBar(ClientChatReceivedEvent.System event) {
        if (!event.isOverlay() || !isAppleLine(event.getMessage())) return;
        if (!(Minecraft.getInstance().screen instanceof AbstractContainerScreen<?> screen)) return;
        event.setCanceled(true);
        show(screen.getMenu().containerId, event.getMessage());
    }

    static boolean isAppleLine(Component message) {
        return message.getContents() instanceof TranslatableContents t
                && (CosmicAppleEnderChestRefusal.isMessageKey(t.getKey())
                    || games.brennan.dungeontrain.item.CosmicAppleDriftNotice.isMessageKey(t.getKey()));
    }

    /** Shows {@code message} on the open screen of {@code menuContainerId}. */
    static void show(int menuContainerId, Component message) {
        long now = Util.getMillis();
        boolean keep = line != null && containerId == menuContainerId && now - firstShownAt < REROLL_AFTER_MS;
        if (!keep) {
            line = message;
            containerId = menuContainerId;
            firstShownAt = now;
        }
        lastAttemptAt = now;
    }

    /** Alpha (0..255) of a line {@code elapsedMs} after the last attempt; 0 once it has gone. */
    static int alphaAt(long elapsedMs) {
        if (elapsedMs < 0 || elapsedMs >= SHOW_MS) return 0;
        long fadeStart = SHOW_MS - FADE_MS;
        if (elapsedMs <= fadeStart) return 255;
        return Mth.clamp((int) (255 * (SHOW_MS - elapsedMs) / FADE_MS), 0, 255);
    }

    @SubscribeEvent
    public static void onScreenRender(ScreenEvent.Render.Post event) {
        if (line == null || !(event.getScreen() instanceof AbstractContainerScreen<?> screen)) return;
        if (screen.getMenu().containerId != containerId) return;
        int alpha = alphaAt(Util.getMillis() - lastAttemptAt);
        if (alpha < MIN_ALPHA) {
            line = null;
            return;
        }
        draw(event.getGuiGraphics(), screen, alpha);
    }

    private static void draw(GuiGraphics graphics, AbstractContainerScreen<?> screen, int alpha) {
        Font font = Minecraft.getInstance().font;
        int centreX = screen.getGuiLeft() + screen.getXSize() / 2;
        int y = Math.max(2, screen.getGuiTop() - GAP_ABOVE_PANEL - font.lineHeight);
        graphics.pose().pushPose();
        graphics.pose().translate(0, 0, 400);
        graphics.drawCenteredString(font, line, centreX, y, (alpha << 24) | TEXT_RGB);
        graphics.pose().popPose();
    }
}
