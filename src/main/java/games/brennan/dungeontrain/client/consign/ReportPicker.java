package games.brennan.dungeontrain.client.consign;

import games.brennan.dungeontrain.trader.consign.ConsignmentAction;
import games.brennan.dungeontrain.trader.consign.ListingReportReason;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;

import javax.annotation.Nullable;
import java.util.List;

/**
 * The reasons a listing's report flag opens: a box over the window listing
 * {@link ListingReportReason#ALL}. Clicking a reason selects it; Report sends it, Cancel or Esc closes
 * without sending. While open it takes every click, as the leave confirm does.
 */
final class ReportPicker {

    private static final int W = 200;
    private static final int ROW_H = 12;

    private final ConsignmentScreen screen;
    @Nullable private String listingId;
    @Nullable private String picked;

    ReportPicker(ConsignmentScreen screen) {
        this.screen = screen;
    }

    void open(String listingId) {
        this.listingId = listingId;
        this.picked = null;
    }

    void close() {
        listingId = null;
        picked = null;
    }

    boolean isOpen() {
        return listingId != null;
    }

    void draw(GuiGraphics g, Font font, int mouseX, int mouseY) {
        if (listingId == null) return;
        List<String> reasons = ListingReportReason.ALL;
        int h = 22 + reasons.size() * ROW_H + 26;
        int x = (screen.width - W) / 2;
        int y = (screen.height - h) / 2;
        g.pose().pushPose();
        g.pose().translate(0, 0, 400);
        g.fill(0, 0, screen.width, screen.height, 0xA0000000);
        ConsignUi.bevel(g, x, y, W, h, ConsignUi.FACE);
        Component title = Component.translatable(ConsignmentScreen.KEY + "report.title");
        g.drawString(font, ConsignUi.fit(font, title.getString(), W - 12), x + 6, y + 7, ConsignUi.TEXT, false);
        int rowY = y + 20;
        for (String reason : reasons) {
            drawRow(g, font, reason, x + 6, rowY, mouseX, mouseY);
            rowY += ROW_H;
        }
        int by = y + h - 19;
        Component cancel = Component.translatable("gui.dungeontrain.photo_report.cancel");
        Component send = Component.translatable("gui.dungeontrain.photo_report.send");
        int bw = screen.ui.button(g, font, x + 6, by, cancel, true, mouseX, mouseY, this::close, List.of());
        String id = listingId;
        String reason = picked;
        screen.ui.button(g, font, x + 6 + bw + 6, by, send, reason != null, mouseX, mouseY, () -> {
            close();
            screen.send(ConsignmentAction.REPORT, id, List.of(), reason);
        }, List.of());
        g.pose().popPose();
    }

    private void drawRow(GuiGraphics g, Font font, String reason, int x, int y, int mouseX, int mouseY) {
        int w = W - 12;
        boolean hover = mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + ROW_H - 1;
        boolean selected = reason.equals(picked);
        if (selected) {
            g.fill(x, y, x + w, y + ROW_H - 1, ConsignUi.OUTLINE);
            g.fill(x + 1, y + 1, x + w - 1, y + ROW_H - 2, ConsignUi.ROW_SELECTED);
        } else if (hover) {
            g.fill(x, y, x + w, y + ROW_H - 1, ConsignUi.ROW_FACE);
        }
        g.drawString(font, Component.translatable(ListingReportReason.labelKey(reason)), x + 4, y + 2,
            ConsignUi.TEXT, false);
        screen.ui.hot(x, y, w, ROW_H - 1, () -> picked = reason, List.of());
    }
}
