package games.brennan.dungeontrain.client.live;

import com.mojang.blaze3d.pipeline.RenderTarget;
import games.brennan.dungeontrain.client.credits.CommunityLinkClient;
import games.brennan.dungeontrain.client.credits.DiscordAccountState;
import games.brennan.dungeontrain.config.ClientDisplayConfig;
import games.brennan.dungeontrain.config.LiveFeedClientConfig;
import games.brennan.dungeontrain.config.LiveFeedClientConfig.NameTag;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractSignEditScreen;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/**
 * "Name is typing..." for viewers: a chat-style strip, bottom left just above the hotbar row, with
 * three dots fading in turn, for as long as the streamer has a text box open.
 *
 * <p>What is typed never goes out ({@link StreamCapture}, {@link StreamableScreens}); this is what
 * viewers get in its place. It is drawn into the small capture target only, after the main frame is
 * blitted down ({@link LiveFrameGrabber}), the way {@link StreamNameTag}'s pill is, so the streamer's
 * own screen is untouched.</p>
 *
 * <p>The name is the one on the pill, without the Twitch handle: the streamer's Name on stream
 * setting, and none in Kid mode. With no name the strip reads "Typing".</p>
 */
public final class StreamTypingBar {

    static final String LABEL_KEY = "gui.dungeontrain.live.typing";
    static final String UNNAMED_KEY = "gui.dungeontrain.live.typing.unnamed";
    /** Vanilla chat's own look: a half-clear black strip, white text. */
    static final int STRIP = 0x80000000;
    static final int TEXT_RGB = 0xFFFFFF;
    /** GUI pixels from the picture's left edge, as vanilla chat. */
    static final int LEFT = 2;
    /** GUI pixels from the picture's bottom edge to the strip's bottom: clear of the hotbar row. */
    static final int BOTTOM_OFFSET = 26;
    static final int PAD_X = 3;
    static final int PAD_Y = 2;
    static final int GLYPH_H = 8;
    static final int DOTS = 3;
    /** One full round of the three dots. */
    static final long DOT_PERIOD_MS = 1200;
    /** How long after the dot before it each dot lights. */
    static final long DOT_STAGGER_MS = 200;
    /** A dot's dimmest alpha, out of 1. */
    static final double DOT_MIN = 0.25;

    private StreamTypingBar() {}

    /** True while the streamer has a text box open in {@code screen}. */
    static boolean shown(@Nullable Screen screen) {
        if (screen == null) return false;
        return shown(screen instanceof ChatScreen, screen instanceof AbstractSignEditScreen,
            StreamableScreens.typing(screen));
    }

    /**
     * @param chat   the chat box is open
     * @param sign   a sign is being written
     * @param typing {@link StreamableScreens#typing}: a text box in a menu is in use
     */
    static boolean shown(boolean chat, boolean sign, boolean typing) {
        return chat || sign || typing;
    }

    /** The name on the strip, or "" for none: the pill's name, never the Twitch handle, none in Kid mode. */
    static String name(NameTag chosen, boolean kid, String minecraftName, boolean discordLinked,
                       @Nullable String discordName) {
        return StreamNameTag.text(StreamNameTag.effective(chosen, kid), minecraftName, discordLinked, discordName);
    }

    /** The lang key for a strip carrying {@code name}. */
    static String key(String name) {
        return name.isEmpty() ? UNNAMED_KEY : LABEL_KEY;
    }

    private static Component label() {
        CommunityLinkClient.Status discord = DiscordAccountState.status();
        String name = name(LiveFeedClientConfig.streamNameTag(), ClientDisplayConfig.isKidMode(),
            Minecraft.getInstance().getUser().getName(),
            discord != null && discord.linked(), discord == null ? null : discord.discordName());
        return name.isEmpty() ? Component.translatable(UNNAMED_KEY) : Component.translatable(LABEL_KEY, name);
    }

    /** Dot {@code index}'s alpha at {@code nowMs}: each lights a beat after the one before, then fades. */
    static double dotAlpha(int index, long nowMs) {
        double phase = Math.floorMod(nowMs - index * DOT_STAGGER_MS, DOT_PERIOD_MS) / (double) DOT_PERIOD_MS;
        double lit = phase < 0.5 ? 1 - Math.abs(phase - 0.25) * 4 : 0; // 0 → 1 → 0 over the first half
        return DOT_MIN + (1 - DOT_MIN) * lit;
    }

    /** Dot {@code index}'s ARGB at {@code nowMs}. */
    static int dotColor(int index, long nowMs) {
        return (int) Math.round(dotAlpha(index, nowMs) * 255) << 24 | TEXT_RGB;
    }

    /** The strip's height in GUI pixels. */
    static int height() {
        return GLYPH_H + 2 * PAD_Y;
    }

    /** The strip's top in GUI pixels, in a picture {@code guiHeight} GUI pixels tall. */
    static int top(int guiHeight) {
        return guiHeight - BOTTOM_OFFSET - height();
    }

    /** Render thread: draw the strip into {@code target} (already holding this frame) while a text box is open. */
    static void drawInto(RenderTarget target) {
        if (!shown(Minecraft.getInstance().screen)) return;
        Component label = label();
        StreamNameTag.drawOn(target, (g, font, w, h, scale) -> draw(g, font, label, h, scale));
    }

    private static void draw(GuiGraphics g, Font font, Component label, int targetH, float scale) {
        int dotW = font.width(".");
        int labelW = font.width(label);
        int y = top(Math.round(targetH / scale));
        g.pose().pushPose();
        g.pose().scale(scale, scale, 1f);
        g.fill(LEFT, y, LEFT + 2 * PAD_X + labelW + DOTS * dotW, y + height(), STRIP);
        int textX = LEFT + PAD_X;
        g.drawString(font, label, textX, y + PAD_Y, 0xFF000000 | TEXT_RGB, true);
        long now = System.currentTimeMillis();
        for (int i = 0; i < DOTS; i++) {
            g.drawString(font, ".", textX + labelW + i * dotW, y + PAD_Y, dotColor(i, now), true);
        }
        g.pose().popPose();
    }
}
