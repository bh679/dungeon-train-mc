package games.brennan.dungeontrain.client.consign;

import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.util.FormattedCharSequence;
import org.lwjgl.glfw.GLFW;

import java.util.List;

/**
 * The yellow note a seller types onto a listing: what they'd take, where they ride, anything. Drawn in
 * the note's paper colours with dark text (vanilla's multi-line box draws light text, unreadable on
 * yellow); click to type, Esc or a click elsewhere stops. Typing appends; Backspace removes; paste works.
 */
final class NoteField {

    static final int MAX = games.brennan.dungeontrain.trader.consign.ConsignmentActions.MAX_NOTE;
    private static final int FACE = 0xFFFFF6B0;
    private static final int EDGE = 0xFF8A7A20;
    private static final int INK = 0xFF3A3410;
    private static final int HINT = 0xFF9A9060;

    private String text = "";
    private boolean focused;
    private int x;
    private int y;
    private int w;
    private int h;

    String text() {
        return text;
    }

    void clear() {
        text = "";
        focused = false;
    }

    boolean focused() {
        return focused;
    }

    void draw(GuiGraphics g, Font font, int x, int y, int w, int h, Component placeholder) {
        this.x = x;
        this.y = y;
        this.w = w;
        this.h = h;
        g.fill(x, y, x + w, y + h, EDGE);
        g.fill(x + 1, y + 1, x + w - 1, y + h - 1, FACE);
        if (text.isEmpty() && !focused) {
            g.drawString(font, placeholder, x + 3, y + 3, HINT, false);
            return;
        }
        List<FormattedCharSequence> lines = font.split(FormattedText.of(text), w - 6);
        int fit = Math.max(1, (h - 4) / 9);
        int from = Math.max(0, lines.size() - fit);
        int ly = y + 3;
        for (int i = from; i < lines.size(); i++, ly += 9) g.drawString(font, lines.get(i), x + 3, ly, INK, false);
        if (focused && (Util.getMillis() / 500) % 2 == 0) {
            int last = lines.isEmpty() ? 0 : font.width(lines.get(lines.size() - 1));
            int cy = lines.isEmpty() ? y + 3 : ly - 9;
            g.fill(x + 3 + last, cy - 1, x + 4 + last, cy + 9, INK);
        }
    }

    /** Focus follows the click; true when the click was on the field. */
    boolean mouseClicked(double mx, double my) {
        focused = mx >= x && mx < x + w && my >= y && my < y + h;
        return focused;
    }

    boolean charTyped(char c) {
        if (!focused) return false;
        if (net.minecraft.util.StringUtil.isAllowedChatCharacter(c) && text.length() < MAX) text = text + c;
        return true;
    }

    boolean keyPressed(int key) {
        if (!focused) return false;
        if (key == GLFW.GLFW_KEY_ESCAPE) {
            focused = false;
        } else if (key == GLFW.GLFW_KEY_BACKSPACE && !text.isEmpty()) {
            text = Screen.hasControlDown() ? text.replaceAll("\\S*\\s*$", "") : text.substring(0, text.length() - 1);
        } else if (Screen.isPaste(key)) {
            String pasted = Minecraft.getInstance().keyboardHandler.getClipboard().replaceAll("[\\r\\n\\t]", " ");
            StringBuilder sb = new StringBuilder(text);
            for (char c : pasted.toCharArray()) {
                if (sb.length() >= MAX) break;
                if (net.minecraft.util.StringUtil.isAllowedChatCharacter(c)) sb.append(c);
            }
            text = sb.toString();
        }
        return true;
    }
}
