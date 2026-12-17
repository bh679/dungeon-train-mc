package games.brennan.dungeontrain.client.perks;

import games.brennan.dungeontrain.perks.registry.PerkItems;
import games.brennan.dungeontrain.perks.PerkTree;
import games.brennan.dungeontrain.perks.PerkTreeLoader;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.world.item.ItemStack;

/**
 * The Perks menu's details bar for the Engine Star, drawn over the hotbar while a star is looked at or
 * kept: the same {@link PerkDetailsBar} the menu shows (name, description, points, the Activate tab and
 * why a point can't go in), plus a tab with the cosmic points left to spend, as the constellation carpet
 * shows them. Its buttons are drawn but not pressed: there is no pointer in the world; clicks on the star
 * itself select and activate.
 */
public final class EngineStarDetails {

    private static final int CHIP_H = 18, CHIP_PAD = 6, CHIP_ICON = 12, CHIP_GAP = 4, CHIP_MARGIN = 8;
    private static final int CHIP_BG = 0x1B1F36, CHIP_EDGE = 0xE4B95A;

    private static PerkTree builtFor;
    private static PerkDetailsBar bar;

    private EngineStarDetails() {}

    private static PerkDetailsBar bar(PerkTree tree) {
        if (bar == null || builtFor != tree) {
            Font font = Minecraft.getInstance().font;
            PerkCard card = new PerkCard(tree, font);
            card.activeOnly(true);
            bar = new PerkDetailsBar(tree, font, card, p -> {}, p -> {});
            bar.activeOnly(true);
            builtFor = tree;
        }
        return bar;
    }

    /** Is {@code perkId} one the bar can show (a perk, not the Engine)? */
    public static boolean shows(String perkId) {
        return perkId != null && PerkTreeLoader.get().perk(perkId).filter(p -> !p.isRoot()).isPresent();
    }

    /**
     * Draw the bar along the foot of the {@code w} by {@code h} GUI for {@code perkId}, or with no perk for
     * {@code classId}; {@code kept} when it is the selected star (the menu's pinned look).
     */
    public static void render(GuiGraphics g, int w, int h, String perkId, boolean kept, String classId, double fade,
                              float partialTick) {
        if (fade <= 0.03) return;
        PerkTree tree = PerkTreeLoader.get();
        PerkTree.Perk p = perkId == null ? null : tree.perk(perkId).orElse(null);
        if (p != null && p.isRoot()) p = null;
        if (p == null && classId == null) return;
        PerkMenuSnapshot snap = PerkMenuSnapshot.current();
        PerkDetailsBar b = bar(tree);
        b.update(w, h, p, p != null && kept, p == null ? classId : null, snap);
        b.render(g, snap, fade);
        for (Button button : b.buttons()) button.render(g, -10_000, -10_000, partialTick);
        renderPointsChip(g, w, h - PerkDetailsBar.HEIGHT, snap.activePoints(), fade);
    }

    /** Why a point did not go in, shown in the bar as the menu shows it. */
    public static void refused(String perkId, String reasonKey) {
        PerkTree tree = PerkTreeLoader.get();
        bar(tree).refused(perkId, reasonKey, Util.getMillis());
    }

    /** The cosmic points to spend, in a tab at the bar's right end (the apple and the count). */
    private static void renderPointsChip(GuiGraphics g, int screenW, int barTop, int points, double fade) {
        int a = (int) Math.round(Math.max(0, Math.min(1, fade)) * 255);
        if (a <= 8) return;
        Font font = Minecraft.getInstance().font;
        String n = Integer.toString(points);
        int w = CHIP_PAD + CHIP_ICON + CHIP_GAP + font.width(n) + CHIP_PAD;
        int x = screenW - CHIP_MARGIN - w, y = barTop - CHIP_H;
        int edge = (a << 24) | CHIP_EDGE, body = (Math.min(a, 0xF2) << 24) | CHIP_BG;
        // a tab like the Activate one: rounded top corners, open at the bottom where it meets the bar
        g.fill(x + 1, y, x + w - 1, y + 1, edge);
        g.fill(x, y + 1, x + 1, barTop, edge);
        g.fill(x + w - 1, y + 1, x + w, barTop, edge);
        g.fill(x + 1, y + 1, x + w - 1, barTop, body);
        g.pose().pushPose();
        g.pose().translate(x + CHIP_PAD, y + 1 + (CHIP_H - 1 - CHIP_ICON) / 2f, 0);
        g.pose().scale(CHIP_ICON / 16F, CHIP_ICON / 16F, 1F);
        g.renderItem(new ItemStack(PerkItems.COSMIC_APPLE.get()), 0, 0);
        g.pose().popPose();
        g.drawString(font, n, x + CHIP_PAD + CHIP_ICON + CHIP_GAP, y + (CHIP_H - 8) / 2 + 1, (a << 24) | 0xFFFFFF, false);
    }
}
