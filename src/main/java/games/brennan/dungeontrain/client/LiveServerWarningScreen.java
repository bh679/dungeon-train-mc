package games.brennan.dungeontrain.client;

import games.brennan.dungeontrain.cheat.LiveKickRule;
import games.brennan.dungeontrain.cheat.LiveServer;
import games.brennan.dungeontrain.net.DungeonTrainNet;
import games.brennan.dungeontrain.net.FreePlayConfirmResponsePacket;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

import java.util.List;

/**
 * "This is a Live server": shown before a cheat on a dedicated server set to Live
 * ({@link LiveServer}). Going ahead kicks the player, or bans them, and the cheat still doesn't happen.
 *
 * <p>The Live counterpart of {@link FreePlayConfirmScreen}, in the same frame, and with no "Don't show
 * this again": an unseen yes would be an unseen kick.</p>
 */
public final class LiveServerWarningScreen extends Screen {

    private static final int FRAME_BG = 0xF0100010;
    private static final int FRAME_BORDER_TOP = 0x505000FF;
    private static final int FRAME_BORDER_BOTTOM = 0x5028007F;
    private static final int COLOUR_TITLE = 0xFFFF7A6B;
    private static final int COLOUR_BODY = 0xFFE0E0E0;
    private static final int COLOUR_COUNT = 0xFFFFD27A;
    private static final int COLOUR_TRIGGER = 0xFF9A9AA8;
    private static final int COLOUR_SEPARATOR = 0x40FFFFFF;

    private static final int MAX_PANEL_W = 220;
    private static final int PADDING = 12;
    private static final int LINE_GAP = 1;
    private static final int SECTION_GAP = 7;
    private static final int TITLE_SEP_GAP = 6;
    private static final int BUTTON_H = 20;
    private static final int BUTTON_GAP = 4;
    private static final String KEY = "gui.dungeontrain.live_server.";

    private final String trigger;
    private final int kicks;
    private final int kicksBeforeBan;
    private final boolean ban;
    private boolean responded = false;

    private int panelX, panelY, panelW, panelH;
    private int bodyRelY, countRelY, triggerRelY;
    private List<FormattedCharSequence> bodyLines = List.of();
    private List<FormattedCharSequence> countLines = List.of();
    private List<FormattedCharSequence> triggerLines = List.of();

    public LiveServerWarningScreen(String trigger, int kicks, int kicksBeforeBan) {
        super(Component.translatable(KEY + "title"));
        this.trigger = trigger;
        this.kicks = kicks;
        this.kicksBeforeBan = kicksBeforeBan;
        this.ban = LiveKickRule.nextIsBan(kicks, kicksBeforeBan);
    }

    @Override
    protected void init() {
        panelW = Math.min(MAX_PANEL_W, this.width - 40);
        int innerW = panelW - 2 * PADDING;
        bodyLines = this.font.split(Component.translatable(KEY + (ban ? "body_ban" : "body_kick")), innerW);
        countLines = this.font.split(ban
            ? Component.translatable(KEY + "count.this_is_ban", kicks)
            : LiveServer.countLine(kicks, kicksBeforeBan), innerW);
        triggerLines = this.font.split(Component.translatable("gui.dungeontrain.free_play.confirm.trigger",
            I18n.exists(trigger) ? Component.translatable(trigger) : Component.literal(trigger)), innerW);

        int y = PADDING + this.font.lineHeight + TITLE_SEP_GAP;
        bodyRelY = y;
        y += heightOf(bodyLines) + SECTION_GAP;
        countRelY = y;
        y += heightOf(countLines) + SECTION_GAP;
        triggerRelY = y;
        y += heightOf(triggerLines) + SECTION_GAP;
        int cancelRelY = y;
        y += BUTTON_H + BUTTON_GAP;
        int continueRelY = y;
        panelH = y + BUTTON_H + PADDING;
        panelX = (this.width - panelW) / 2;
        panelY = (this.height - panelH) / 2;

        addRenderableWidget(Button.builder(Component.translatable(KEY + "cancel"), b -> respond(false))
            .bounds(panelX + PADDING, panelY + cancelRelY, innerW, BUTTON_H).build());
        addRenderableWidget(Button.builder(
                Component.translatable(KEY + (ban ? "continue_ban" : "continue_kick")), b -> respond(true))
            .bounds(panelX + PADDING, panelY + continueRelY, innerW, BUTTON_H).build());
    }

    private int heightOf(List<FormattedCharSequence> lines) {
        return lines.size() * (this.font.lineHeight + LINE_GAP);
    }

    private void respond(boolean confirmed) {
        if (responded) return;
        responded = true;
        DungeonTrainNet.sendToServer(new FreePlayConfirmResponsePacket(confirmed));
        super.onClose();
    }

    /** Escape is Cancel. */
    @Override
    public void onClose() {
        respond(false);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        drawFrame(g, panelX, panelY, panelX + panelW, panelY + panelH);
        int cx = panelX + panelW / 2;
        g.drawCenteredString(this.font, this.title, cx, panelY + PADDING, COLOUR_TITLE);
        int sepY = panelY + PADDING + this.font.lineHeight + 2;
        g.fill(panelX + 10, sepY, panelX + panelW - 10, sepY + 1, COLOUR_SEPARATOR);
        drawLines(g, bodyLines, cx, panelY + bodyRelY, COLOUR_BODY);
        drawLines(g, countLines, cx, panelY + countRelY, ban ? COLOUR_TITLE : COLOUR_COUNT);
        drawLines(g, triggerLines, cx, panelY + triggerRelY, COLOUR_TRIGGER);
    }

    private void drawLines(GuiGraphics g, List<FormattedCharSequence> lines, int cx, int top, int colour) {
        int y = top;
        for (FormattedCharSequence line : lines) {
            g.drawCenteredString(this.font, line, cx, y, colour);
            y += this.font.lineHeight + LINE_GAP;
        }
    }

    /** Vanilla's tooltip frame, as {@link FreePlayConfirmScreen} draws it. */
    private static void drawFrame(GuiGraphics g, int x0, int y0, int x1, int y1) {
        g.fill(x0, y0, x1, y1, FRAME_BG);
        g.fill(x0, y0, x1, y0 + 1, FRAME_BORDER_TOP);
        g.fill(x0, y1 - 1, x1, y1, FRAME_BORDER_BOTTOM);
        g.fillGradient(x0, y0 + 1, x0 + 1, y1 - 1, FRAME_BORDER_TOP, FRAME_BORDER_BOTTOM);
        g.fillGradient(x1 - 1, y0 + 1, x1, y1 - 1, FRAME_BORDER_TOP, FRAME_BORDER_BOTTOM);
    }
}
