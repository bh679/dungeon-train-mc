package games.brennan.dungeontrain.client.party;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.PlayerFaceRenderer;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.resources.DefaultPlayerSkin;
import net.minecraft.client.resources.PlayerSkin;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.UUID;

/** One player per line, as every screen about a party shows them: face, name, an optional tag, and how they are. */
public final class PartyRows {

    public static final int WHITE = 0xFFFFFFFF, OK = 0xFF6FE36F, RISK = 0xFFFFC857, BAD = 0xFFFF6B6B, BLUE = 0xFF8CC4FF,
        GREY = 0xFFA0A0A0;
    public static final int FILL = 0xFF1B1B1F, EDGE = 0xFF38383E;
    public static final int ROW_W = 360, ROW_H = 18, ROW_GAP = 2;
    private static final int FACE = 12, PAD = 5;

    /** @param tag what they were asked and said, boxed beside their state; null for nothing */
    public record Row(UUID id, Component name, Component state, int stateColour, @Nullable Component tag, int tagColour) {}

    private PartyRows() {}

    public static void draw(GuiGraphics g, Font font, int screenWidth, int y, Row row, int fill, int edge) {
        int w = Math.min(ROW_W, screenWidth - 20);
        int x = (screenWidth - w) / 2;
        g.fill(x, y, x + w, y + ROW_H, edge);
        g.fill(x + 1, y + 1, x + w - 1, y + ROW_H - 1, fill);
        PlayerFaceRenderer.draw(g, skin(row.id()), x + PAD, y + (ROW_H - FACE) / 2, FACE);
        int textY = y + (ROW_H - font.lineHeight) / 2 + 1;
        int right = x + w - PAD - font.width(row.state());
        g.drawString(font, row.state(), right, textY, row.stateColour());
        if (row.tag() != null) {
            int tagW = font.width(row.tag()) + 6;
            int tagX = right - 6 - tagW;
            g.renderOutline(tagX, y + 3, tagW, ROW_H - 6, row.tagColour());
            g.drawString(font, row.tag(), tagX + 3, textY, row.tagColour());
            right = tagX;
        }
        int nameX = x + PAD + FACE + PAD;
        List<FormattedCharSequence> fit = font.split(row.name(), Math.max(20, right - 6 - nameX));
        if (!fit.isEmpty()) g.drawString(font, fit.get(0), nameX, textY, WHITE);
    }

    private static PlayerSkin skin(UUID id) {
        ClientPacketListener connection = Minecraft.getInstance().getConnection();
        PlayerInfo info = connection == null ? null : connection.getPlayerInfo(id);
        return info == null ? DefaultPlayerSkin.get(id) : info.getSkin();
    }
}
