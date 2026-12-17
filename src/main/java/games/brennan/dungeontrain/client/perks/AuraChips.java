package games.brennan.dungeontrain.client.perks;

import net.neoforged.neoforge.network.PacketDistributor;
import games.brennan.dungeontrain.perks.aura.AuraClientState;
import games.brennan.dungeontrain.perks.aura.AuraDef;
import games.brennan.dungeontrain.perks.aura.AuraDraws;
import games.brennan.dungeontrain.perks.aura.AuraLadder;
import games.brennan.dungeontrain.perks.aura.AuraPreview;
import games.brennan.dungeontrain.perks.aura.AuraTogglePacket;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.effect.MobEffect;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * An aura perk's effects on its card: an icon each with its level beside it (none on effects that never gain
 * levels), oldest first; switched-off ones dark with a line through.
 * Pointing at one opens a box with its name, level and range. A hovered point previews in gold: an arrow
 * beside the one range it grows, or a last dashed chip saying what it does. Clicking an icon asks the server
 * to switch that effect off or on ({@link AuraTogglePacket}).
 */
@OnlyIn(Dist.CLIENT)
final class AuraChips {

    private static final String KEY = "gui.dungeontrain.perks.aura.";
    private static final String STAT = "gui.dungeontrain.perks.stat.";
    private static final int OFF = 0xC9C9D4, UNKNOWN = 0x9AA0B8, TIP_GAP = 3, NEXT_GAP = 3;
    private static final float MIN_SCALE = 0.4F;

    /** Where each icon was last drawn, for clicks. */
    private record Hit(float x0, float y0, float x1, float y1, ResourceLocation effect) {
        boolean contains(double mx, double my) {
            return mx >= x0 && mx < x1 && my >= y0 && my < y1;
        }
    }

    /** One effect ({@code effect} null before it is drawn; {@code level} empty when it has none), or the {@code dashed} words of a previewed point. */
    private record Chip(ResourceLocation effect, String name, String level, String range, String next, boolean off, String dashed) {}

    private static final List<Hit> HITS = new ArrayList<>();
    private static String hitsFor;

    private AuraChips() {}

    /** The row from {@code x}, its foot at {@code bottom}, each icon {@code size} square. */
    static void render(GuiGraphics g, Font font, AuraDef def, int points, int preview, int x, int bottom, int right,
                       int size, int chipH, int pad, int gap, int colour, int gold, int a, boolean thisLife, double mx, double my) {
        HITS.clear();
        hitsFor = def.perkId();
        List<Chip> chips = chips(def, points, preview, thisLife);
        if (chips.isEmpty()) return;
        int room = right - x;
        // the preview's words go before any effect is drawn smaller
        if (rowWidth(font, chips, size, pad, gap) > room && chips.get(chips.size() - 1).dashed() != null) {
            chips = chips.subList(0, chips.size() - 1);
        }
        int width = rowWidth(font, chips, size, pad, gap);
        float scale = width <= room ? 1F : Math.max(MIN_SCALE, room / (float) width);
        Chip pointed = null;
        float px = 0;
        g.pose().pushPose();
        g.pose().translate(x, bottom - size * scale, 0);
        g.pose().scale(scale, scale, 1F);
        int cx = 0, ty = size - (size + font.lineHeight) / 2 + 1;
        for (Chip c : chips) {
            int w = chipWidth(font, c, size, pad);
            if (c.dashed() != null) {
                g.pose().pushPose();
                g.pose().translate(0, size - chipH, 0);
                outline(g, cx, w, chipH, (a << 24) | (gold & 0xFFFFFF), true);
                g.drawString(font, c.dashed(), cx + pad, (chipH - font.lineHeight) / 2 + 1, (a << 24) | (gold & 0xFFFFFF), false);
                g.pose().popPose();
            } else {
                Hit hit = new Hit(x + cx * scale, bottom - size * scale, x + (cx + size) * scale, bottom, c.effect());
                if (hit.contains(mx, my)) {
                    pointed = c;
                    px = hit.x0();
                }
                if (c.effect() != null) {
                    HITS.add(hit);
                    AuraPane.effect(c.effect()).draw(g, cx, 0, size, !c.off(), a);
                    if (c.off()) g.fill(cx, size / 2, cx + size, size / 2 + 1, (a << 24) | OFF);
                } else {
                    g.renderOutline(cx, 0, size, size, (a << 24) | UNKNOWN);
                    g.drawString(font, "?", cx + (size - font.width("?") + 1) / 2, ty, (a << 24) | UNKNOWN, false);
                }
                int lx = cx + size + 1;
                if (!c.level().isEmpty()) {
                    g.drawString(font, c.level(), lx, ty, (a << 24) | (c.off() ? UNKNOWN : colour & 0xFFFFFF), false);
                    lx += font.width(c.level()) + NEXT_GAP;
                }
                if (!c.next().isEmpty()) g.drawString(font, c.next(), lx, ty, (a << 24) | (gold & 0xFFFFFF), false);
            }
            cx += w + gap;
        }
        g.pose().popPose();
        if (pointed == null) return;
        List<Component> tip = new ArrayList<>(List.of(Component.literal(pointed.name()), Component.literal(pointed.range())));
        if (pointed.effect() != null) tip.add(Component.translatable(KEY + def.langGroup() + ".hint"));
        PaneCells.renderTip(font, tip, Math.round(px), Math.round(bottom - size * scale) - TIP_GAP, right, a);
    }

    /** A click on an effect's icon switches it; true when it hit one. */
    static boolean click(String perkId, double mx, double my) {
        if (!perkId.equals(hitsFor)) return false;
        for (Hit h : HITS) {
            if (h.contains(mx, my)) {
                PacketDistributor.sendToServer(new AuraTogglePacket(perkId, h.effect()));
                return true;
            }
        }
        return false;
    }

    /** How wide {@link #render} draws this aura's effects at full size, without a preview's words; 0 for none. */
    static int fullWidth(Font font, AuraDef def, int points, boolean thisLife, int size, int pad, int gap) {
        return rowWidth(font, chips(def, points, -1, thisLife), size, pad, gap);
    }

    private static List<Chip> chips(AuraDef def, int points, int preview, boolean thisLife) {
        AuraLadder.Shape now = def.ladder().shape(points);
        // on the death menu the life's draws are gone: the next life rolls its own, so name none
        AuraDraws draws = thisLife ? AuraClientState.draws().of(def.perkId()) : AuraDraws.EMPTY;
        Set<ResourceLocation> off = AuraClientState.toggles().off(def.perkId());
        AuraPreview.Change change = preview > points
            ? AuraPreview.between(now, def.ladder().shape(preview)) : new AuraPreview.Change(AuraPreview.Kind.NONE, -1);
        AuraLadder.Shape then = preview > points ? def.ladder().shape(preview) : now;
        List<Chip> out = new ArrayList<>();
        for (int i = 0; i < now.count(); i++) {
            ResourceLocation id = i < draws.effects().size() ? draws.effects().get(i) : null;
            int at = id == null ? 1 : draws.level(i, now.levelUps());
            String level = id == null || def.noLevels().contains(id) ? "" : Integer.toString(at);
            String name = id == null ? Component.translatable(KEY + def.langGroup() + ".unknown").getString()
                : name(id, at, def);
            String range = Component.translatable(STAT + "unit.blocks", StatChips.number(now.range(i))).getString();
            String next = change.kind() == AuraPreview.Kind.ONE_RANGE && change.index() == i
                
                ? "→ " + Component.translatable(STAT + "unit.blocks", StatChips.number(then.range(i))).getString() : "";
            out.add(new Chip(id, name, level, range, next, id != null && off.contains(id), null));
        }
        String dashed = switch (change.kind()) {
            case NEW -> Component.translatable(KEY + def.langGroup() + ".new").getString();
            case ALL_AND_NEW -> Component.translatable(KEY + def.langGroup() + ".all_new").getString();
            case ALL -> Component.translatable(KEY + def.langGroup() + ".all").getString();
            case LEVEL -> Component.translatable(KEY + def.langGroup() + ".level",
                Component.translatable("enchantment.level." + nextLevel(def, draws, now, off))).getString();
            default -> null;
        };
        if (dashed != null) out.add(new Chip(null, "", "", "", "", false, "→ " + dashed));
        return out;
    }

    /** The level the next level round reaches: one above the lowest switched-on effect that takes levels. */
    private static int nextLevel(AuraDef def, AuraDraws draws, AuraLadder.Shape now, Set<ResourceLocation> off) {
        int lowest = Integer.MAX_VALUE;
        for (int i = 0; i < Math.min(now.count(), draws.effects().size()); i++) {
            ResourceLocation e = draws.effects().get(i);
            if (off.contains(e) || def.noLevels().contains(e)) continue;
            lowest = Math.min(lowest, draws.level(i, now.levelUps()));
        }
        return lowest == Integer.MAX_VALUE ? 2 : lowest + 1;
    }

    static String name(ResourceLocation id, int level, AuraDef def) {
        MobEffect effect = BuiltInRegistries.MOB_EFFECT.get(id);
        String base = effect == null ? id.getPath() : Component.translatable(effect.getDescriptionId()).getString();
        if (level <= 1 || def.noLevels().contains(id)) return base;
        return base + " " + Component.translatable("enchantment.level." + level).getString();
    }

    private static int rowWidth(Font font, List<Chip> chips, int size, int pad, int gap) {
        int w = 0;
        for (Chip c : chips) w += chipWidth(font, c, size, pad) + gap;
        return Math.max(0, w - gap);
    }

    private static int chipWidth(Font font, Chip c, int size, int pad) {
        if (c.dashed() != null) return pad * 2 + font.width(c.dashed());
        int w = size;
        if (!c.level().isEmpty()) w += 1 + font.width(c.level());
        if (!c.next().isEmpty()) w += (c.level().isEmpty() ? 1 : 1 + NEXT_GAP) + font.width(c.next());
        return w;
    }

    private static void outline(GuiGraphics g, int x, int w, int h, int colour, boolean dashed) {
        if (!dashed) {
            g.renderOutline(x, 0, w, h, colour);
            return;
        }
        for (int i = x; i < x + w; i += 4) {
            g.fill(i, 0, Math.min(i + 2, x + w), 1, colour);
            g.fill(i, h - 1, Math.min(i + 2, x + w), h, colour);
        }
        for (int j = 0; j < h; j += 4) {
            g.fill(x, j, x + 1, Math.min(j + 2, h), colour);
            g.fill(x + w - 1, j, x + w, Math.min(j + 2, h), colour);
        }
    }
}
