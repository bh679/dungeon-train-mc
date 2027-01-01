package games.brennan.dungeontrain.client.respawn;

import games.brennan.dungeontrain.player.ImmediateRespawnMode;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * "Skip the tribute room?": what choosing New world for Immediate Respawn costs, said before it is set,
 * because the death itself gives no warning. Go back (and Escape) leaves the setting on Tribute room.
 */
@OnlyIn(Dist.CLIENT)
public final class NewWorldRespawnScreen extends Screen {

    private static final int MAX_W = 320;
    private static final int MARGIN = 8;
    private static final int PAD = 8;
    private static final int LINE_H = 10;
    private static final int PARAGRAPH_GAP = 5;
    private static final int BUTTON_H = 20;
    private static final int BUTTON_GAP = 8;
    private static final int BG = 0xE0101010;
    private static final int BORDER = 0xC0FF6060;
    private static final int WHITE = 0xFFFFFF;
    private static final int RED = 0xFF6060;
    private static final int LIGHT = 0xE0E0E0;
    private static final int GREY = 0xA0A0A0;

    private record Paragraph(List<FormattedCharSequence> lines, int color) {
        int height() {
            return lines.size() * LINE_H;
        }
    }

    private final Screen lastScreen;
    private final Consumer<ImmediateRespawnMode> answer;
    private List<Paragraph> paragraphs = List.of();
    private int cardX;
    private int cardY;
    private int cardW;
    private int cardH;

    /** @param answer told what to set, once {@code lastScreen} is back up */
    public NewWorldRespawnScreen(Screen lastScreen, Consumer<ImmediateRespawnMode> answer) {
        super(text("title"));
        this.lastScreen = lastScreen;
        this.answer = answer;
    }

    private static Component text(String key) {
        return Component.translatable("gui.dungeontrain.respawn_mode.confirm." + key);
    }

    @Override
    protected void init() {
        cardW = Math.min(MAX_W, this.width - 2 * MARGIN);
        List<Paragraph> laid = new ArrayList<>();
        laid.add(paragraph(this.title, WHITE));
        laid.add(paragraph(text("go"), LIGHT));
        laid.add(paragraph(text("loss"), RED));
        laid.add(paragraph(text("points"), LIGHT));
        laid.add(paragraph(text("shared"), GREY));
        paragraphs = List.copyOf(laid);

        int textH = paragraphs.stream().mapToInt(p -> p.height() + PARAGRAPH_GAP).sum();
        cardH = 2 * PAD + textH + BUTTON_H;
        cardX = (this.width - cardW) / 2;
        cardY = Math.max(0, (this.height - cardH) / 2);

        int buttonW = (cardW - 2 * PAD - BUTTON_GAP) / 2;
        int buttonY = cardY + cardH - PAD - BUTTON_H;
        addRenderableWidget(Button.builder(Component.translatable("gui.dungeontrain.new_run_confirm.back"), b -> onClose())
            .bounds(cardX + PAD, buttonY, buttonW, BUTTON_H).build());
        addRenderableWidget(Button.builder(text("yes"), b -> close(ImmediateRespawnMode.NEW_WORLD))
            .bounds(cardX + PAD + buttonW + BUTTON_GAP, buttonY, buttonW, BUTTON_H).build());
    }

    private Paragraph paragraph(Component text, int color) {
        return new Paragraph(this.font.split(text, cardW - 2 * PAD), color);
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.renderBackground(g, mouseX, mouseY, partialTick);
        g.fill(cardX, cardY, cardX + cardW, cardY + cardH, BG);
        g.renderOutline(cardX, cardY, cardW, cardH, BORDER);
        int y = cardY + PAD;
        for (Paragraph p : paragraphs) {
            for (FormattedCharSequence line : p.lines()) {
                g.drawCenteredString(this.font, line, this.width / 2, y, p.color());
                y += LINE_H;
            }
            y += PARAGRAPH_GAP;
        }
    }

    @Override
    public Component getNarrationMessage() {
        return CommonComponents.joinForNarration(this.title, text("go"), text("loss"), text("points"), text("shared"));
    }

    @Override
    public void onClose() {
        close(ImmediateRespawnMode.TRIBUTE_ROOM);
    }

    private void close(ImmediateRespawnMode mode) {
        Minecraft.getInstance().setScreen(lastScreen);
        answer.accept(mode);
    }
}
