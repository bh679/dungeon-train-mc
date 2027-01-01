package games.brennan.dungeontrain.client.party;

import games.brennan.dungeontrain.client.nap.party.PartyText;
import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Mth;

import java.util.List;

/** A dark screen with a title, the party listed, a message under the list, and up to two buttons. */
abstract class PartyListScreen extends Screen {

    private static final int LINE = 11, SECTION = 10, MESSAGE_LINES = 2;
    private static final int BUTTON_W = 150, BUTTON_H = 20, BUTTON_GAP = 8;
    private static final float FADE_MS = 400.0F;
    private static final float DARK = 0.95F;
    /** A button that just appeared ignores presses this long, so a click meant for the last one is lost. */
    private static final long LOCK_MS = 1000L;

    record Message(Component text, int colour) {}

    private final long openedAt = Util.getMillis();
    private long buttonsSince = openedAt;
    private List<FormattedCharSequence> titleLines = List.of();
    private int titleY;
    private int rowsY;
    private int rowsShown;
    private int messageY;

    PartyListScreen(Component title) {
        super(title);
    }

    abstract Component question();

    abstract List<PartyRows.Row> rows();

    abstract Message message();

    /** Add the buttons with {@link #addButtons}; none when it is too late to press anything. */
    abstract void buttons(int y);

    /** The buttons mean something else now: lay them out again, and ignore a click already on its way. */
    final void buttonsChanged() {
        buttonsSince = Util.getMillis();
        rebuildWidgets();
    }

    final boolean locked() {
        return Util.getMillis() - buttonsSince < LOCK_MS;
    }

    @Override
    protected void init() {
        titleLines = this.font.split(this.title.copy().append("\n").append(question()), Math.min(PartyRows.ROW_W, this.width - 20));
        int pitch = PartyRows.ROW_H + PartyRows.ROW_GAP;
        int count = rows().size();
        int fixed = titleLines.size() * LINE + 3 * SECTION + MESSAGE_LINES * LINE + BUTTON_H;
        int room = Math.max(1, (this.height - 16 - fixed) / pitch);
        rowsShown = count <= room ? count : Math.max(1, room - 1);
        int rowSpace = Math.min(room, count) * pitch;
        titleY = Math.max(8, (this.height - fixed - rowSpace) / 2);
        rowsY = titleY + titleLines.size() * LINE + SECTION;
        messageY = rowsY + rowSpace + SECTION;
        buttons(messageY + MESSAGE_LINES * LINE + SECTION);
    }

    /** Two side by side. */
    final void addButtons(int y, ButtonMaker left, ButtonMaker right) {
        int w = Math.min(BUTTON_W, (this.width - 20 - BUTTON_GAP) / 2);
        int x = (this.width - 2 * w - BUTTON_GAP) / 2;
        addRenderableWidget(left.make(x, y, w, BUTTON_H));
        addRenderableWidget(right.make(x + w + BUTTON_GAP, y, w, BUTTON_H));
    }

    interface ButtonMaker {
        net.minecraft.client.gui.components.Button make(int x, int y, int w, int h);
    }

    final ButtonMaker plain(Component label, Runnable press) {
        return (x, y, w, h) -> net.minecraft.client.gui.components.Button.builder(label, b -> {
            if (!locked()) press.run();
        }).bounds(x, y, w, h).build();
    }

    final ButtonMaker tinted(Component label, float red, float green, float blue, Runnable press) {
        return (x, y, w, h) -> new games.brennan.dungeontrain.client.menu.ColorTintedButton(x, y, w, h, label, red, green, blue, b -> {
            if (!locked()) press.run();
        });
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        float alpha = DARK * Mth.clamp((Util.getMillis() - openedAt) / FADE_MS, 0.0F, 1.0F);
        g.fill(0, 0, this.width, this.height, Math.round(alpha * 255.0F) << 24);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        int y = titleY;
        for (FormattedCharSequence line : titleLines) {
            g.drawCenteredString(this.font, line, this.width / 2, y, PartyRows.WHITE);
            y += LINE;
        }
        int pitch = PartyRows.ROW_H + PartyRows.ROW_GAP;
        List<PartyRows.Row> rows = rows();
        for (int i = 0; i < Math.min(rowsShown, rows.size()); i++) {
            PartyRows.draw(g, this.font, this.width, rowsY + i * pitch, rows.get(i), PartyRows.FILL, PartyRows.EDGE);
        }
        if (rowsShown < rows.size()) {
            g.drawCenteredString(this.font, PartyText.of("more", rows.size() - rowsShown), this.width / 2,
                rowsY + rowsShown * pitch + 4, PartyRows.GREY);
        }
        y = messageY;
        Message message = message();
        for (FormattedCharSequence part : this.font.split(message.text(), this.width - 20)) {
            g.drawCenteredString(this.font, part, this.width / 2, y, message.colour());
            y += LINE;
        }
    }
}
