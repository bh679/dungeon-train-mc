package games.brennan.dungeontrain.client.perks;

import games.brennan.dungeontrain.perks.effects.trader.PersuadeEnemy;
import games.brennan.dungeontrain.perks.effects.trader.PersuadeGifts;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

import java.util.List;

/**
 * Persuade Enemy's gifts menu: opened by the card's Gifts button, it takes the details' place in the bar
 * ({@link PerkDetailsBar}) with a face for each kind of enemy. Pointing at a face shows the items it takes.
 */
final class PersuadeGiftsPane {

    static final int FACE = 16, CELL = 18;
    private static final int TOP_ROW = 17, ITEM = 18, TIP_PAD = 3;
    /** A long list of gifts shows this many at a time and cycles through the rest. */
    static final int PER_ROW = 9, PER_PAGE = PER_ROW * 3;
    private static final long PAGE_MS = 2000;
    private static final int MARK_BG = 0x3C4378, TIP_BG = 0x140A20, TIP_EDGE = 0x4A2A86;

    private boolean open;
    private FollowingChip.Hit buttonHit, backHit;

    static boolean shows(String perkId) {
        return PersuadeEnemy.ID.equals(perkId);
    }

    boolean isOpen() {
        return open;
    }

    /** Back to the details. Returns whether the menu was open. */
    boolean close() {
        boolean was = open;
        open = false;
        backHit = null;
        return was;
    }

    /** The card's Gifts button, where it fits before {@code right}. */
    void renderButton(GuiGraphics g, Font font, int x, int y, int right, int h, int pad, int a, double mx, double my) {
        buttonHit = FollowingChip.draw(g, font, Component.translatable("gui.dungeontrain.perks.gifts"), x, y, right, h, pad, a, mx, my);
    }

    /** The button was not drawn this frame, so nothing there takes a click. */
    void hideButton() {
        buttonHit = null;
    }

    /** A click on Gifts or Back. Returns true when it acted. */
    boolean click(double mx, double my) {
        FollowingChip.Hit hit = open ? backHit : buttonHit;
        if (hit == null || !hit.contains(mx, my)) return false;
        if (!close()) open = true;
        buttonHit = null;
        return true;
    }

    /** Faces in each row across {@code room}: all of them, else split into even rows. */
    static int columns(int count, int room) {
        int fit = Math.max(1, room / CELL);
        int rows = (count + fit - 1) / fit;
        return (count + rows - 1) / rows;
    }

    /** The menu in the bar whose top is {@code top}, its content between {@code x} and {@code right}. */
    void render(GuiGraphics g, Font font, String name, int colour, int x, int right, int top, int chipH, int pad, int a, double mx, double my) {
        g.drawString(font, name, x, top + 5, (a << 24) | (colour & 0xFFFFFF), true);
        Component back = CommonComponents.GUI_BACK;
        int backX = right - font.width(back) - pad * 2;
        backHit = FollowingChip.draw(g, font, back, backX, top + 3, right, chipH, pad, a, mx, my);

        List<MobFaces.Face> faces = MobFaces.ALL;
        int columns = columns(faces.size(), right - x);
        MobFaces.Face pointed = null;
        int px = 0;
        for (int i = 0; i < faces.size(); i++) {
            int fx = x + i % columns * CELL, fy = top + TOP_ROW + i / columns * CELL;
            boolean over = mx >= fx - 1 && mx < fx - 1 + CELL && my >= fy - 1 && my < fy - 1 + CELL;
            if (over) {
                pointed = faces.get(i);
                px = fx;
                g.fill(fx - 1, fy - 1, fx - 1 + CELL, fy - 1 + CELL, (a << 24) | MARK_BG);
            }
            MobFaces.draw(g, faces.get(i), fx, fy, FACE, a / 255F);
        }
        // above the first row whichever row it is for, so it never hides a face
        if (pointed != null) renderGifts(g, pointed, px, top + TOP_ROW, right, a);
    }

    private static void renderGifts(GuiGraphics g, MobFaces.Face face, int fx, int facesTop, int right, int a) {
        EntityType<?> type = BuiltInRegistries.ENTITY_TYPE.getOptional(face.mob()).orElse(null);
        if (type == null) return;
        List<Item> all = PersuadeGifts.giftsFor(type);
        if (all.isEmpty()) return;
        int pages = (all.size() + PER_PAGE - 1) / PER_PAGE;
        int from = (int) (net.minecraft.Util.getMillis() / PAGE_MS % pages) * PER_PAGE;
        List<Item> shown = all.subList(from, Math.min(all.size(), from + PER_PAGE));
        // sized by the fullest page, so it holds still while it cycles
        int widest = Math.min(all.size(), PER_PAGE);
        int w = Math.min(widest, PER_ROW) * ITEM + TIP_PAD * 2, h = (widest + PER_ROW - 1) / PER_ROW * ITEM + TIP_PAD * 2;
        int x = Math.max(2, Math.min(fx - TIP_PAD, right - w)), y = facesTop - 3 - h;
        g.pose().pushPose();
        g.pose().translate(0, 0, 300);
        g.fill(x, y, x + w, y + h, ((int) (a * 0.96) << 24) | TIP_BG);
        g.renderOutline(x, y, w, h, (a << 24) | TIP_EDGE);
        for (int i = 0; i < shown.size(); i++) {
            g.renderItem(new ItemStack(shown.get(i)), x + TIP_PAD + 1 + i % PER_ROW * ITEM, y + TIP_PAD + 1 + i / PER_ROW * ITEM);
        }
        g.pose().popPose();
    }
}
