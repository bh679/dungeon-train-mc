package games.brennan.dungeontrain.client.perks;

import games.brennan.dungeontrain.perks.PerkStats;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.LinkedHashMap;

/**
 * Draws the details bar's stat chips. A chip is its label, its value at the perk's points, and, while a
 * points block is hovered, an arrow and that block's value in gold. Hearts, armour and emeralds are drawn
 * as the game's own sprites, never as words; a label can place them too with the tokens {@code {heart}},
 * {@code {half_heart}}, {@code {armour}} and {@code {emerald}}.
 */
@OnlyIn(Dist.CLIENT)
final class StatChips {

    static final int ICON = 9;
    private static final int ICON_GAP = 1;
    /** More icons than this and the chip shows a count and one icon instead. */
    private static final int MAX_ICONS = 5;
    private static final String KEY = "gui.dungeontrain.perks.stat.";

    private static final ResourceLocation HEART_CONTAINER = ResourceLocation.withDefaultNamespace("hud/heart/container");
    private static final ResourceLocation HEART_FULL = ResourceLocation.withDefaultNamespace("hud/heart/full");
    private static final ResourceLocation HEART_HALF = ResourceLocation.withDefaultNamespace("hud/heart/half");
    private static final ResourceLocation ARMOUR_FULL = ResourceLocation.withDefaultNamespace("hud/armor_full");
    private static final ResourceLocation ARMOUR_HALF = ResourceLocation.withDefaultNamespace("hud/armor_half");

    private enum Icon { HEART, HALF_HEART, ARMOUR, HALF_ARMOUR, EMERALD }

    /** One run of a chip: text, a sprite, or an item. */
    private record Piece(String text, Icon icon, ItemStack item) {
        static Piece of(String text) {
            return new Piece(text, null, null);
        }

        static Piece of(Icon icon) {
            return new Piece(null, icon, null);
        }

        static Piece of(ItemStack item) {
            return new Piece(null, null, item);
        }
    }

    private StatChips() {}

    /** How long the icon chip shows each item while collapsed. */
    static final long ICON_CYCLE_MS = 1000L;

    /**
     * Which icons a chip of {@code count} shows: all of them when {@code expanded}, else just the one for
     * this moment, changing every {@value #ICON_CYCLE_MS} ms. Empty for none.
     */
    static int[] iconsShown(int count, boolean expanded, long now) {
        if (count <= 0) return new int[0];
        if (expanded) {
            int[] all = new int[count];
            for (int i = 0; i < count; i++) all[i] = i;
            return all;
        }
        return new int[]{(int) Math.floorMod(now / ICON_CYCLE_MS, (long) count)};
    }

    /** The items a perk's icon chip draws, from {@link PerkStats#icons}; unknown ids are skipped. */
    static List<ItemStack> stacks(List<ResourceLocation> ids) {
        List<ItemStack> out = new ArrayList<>(ids.size());
        for (ResourceLocation id : ids) {
            Item item = BuiltInRegistries.ITEM.getOptional(id).orElse(null);
            if (item != null) out.add(new ItemStack(item));
        }
        return out;
    }

    /** Where the icon chip was last drawn, on screen; null when there was none. */
    record Bounds(int x0, int y0, int x1, int y1) {
        boolean contains(double mx, double my) {
            return mx >= x0 && mx < x1 && my >= y0 && my < y1;
        }
    }

    private static Bounds lastIconChip;
    /** Where each icon of the opened icon chip was last drawn, in order; empty while it shows one at a time. */
    private static List<Bounds> lastIcons = List.of();
    /** Where each stat chip was last drawn, by stat id. */
    private static Map<String, Bounds> lastChips = Map.of();

    /** Which of the opened icon chip's icons is at {@code mx, my}, or -1. */
    static int iconAt(double mx, double my) {
        for (int i = 0; i < lastIcons.size(); i++) if (lastIcons.get(i).contains(mx, my)) return i;
        return -1;
    }

    static Bounds iconBounds(int i) {
        return lastIcons.get(i);
    }

    /** The stat whose chip is at {@code mx, my}, or null. */
    static Map.Entry<String, Bounds> chipAt(double mx, double my) {
        for (Map.Entry<String, Bounds> e : lastChips.entrySet()) if (e.getValue().contains(mx, my)) return e;
        return null;
    }

    /** The icon chip's bounds from the last {@link #render}, or null. */
    static Bounds lastIconChip() {
        return lastIconChip;
    }

    /**
     * One chip per stat from {@code x} along {@code y}, within {@code right}. {@code preview} is the points
     * a hovered block would give, or -1. Every chip is always shown: when the row is too wide the previews
     * go first, then the row shrinks to fit (never below {@value #MIN_SCALE}). Returns the x the row
     * ends at (past its last gap).
     */
    static int render(GuiGraphics g, Font font, List<PerkStats.Stat> stats, int points, int preview,
                      int x, int y, int right, int chipH, int pad, int gap, int bg, int fg, int gold, int a) {
        return render(g, font, null, stats, List.of(), false, 0L, points, preview, x, y, right, chipH, pad, gap, bg, fg, gold, a);
    }

    /**
     * As above, led by the perk's icon chip when it has {@code icons}: one icon at a time, or all of them
     * when {@code expanded} ({@link #iconsShown}). Its on-screen bounds are kept for {@link #lastIconChip}.
     * Labels with an icon for {@code perkId} ({@link PerkStats#statIcon}) are drawn as it; null spells all out.
     */
    static int render(GuiGraphics g, Font font, String perkId, List<PerkStats.Stat> stats, List<ItemStack> icons, boolean expanded,
                      long nowMs, int points, int preview,
                      int x, int y, int right, int chipH, int pad, int gap, int bg, int fg, int gold, int a) {
        int[] shown = iconsShown(icons.size(), expanded, nowMs);
        int iconsW = iconsWidth(shown.length, pad, gap);
        Row row = row(perkId, stats, points, preview);
        List<String> ids = row.ids();
        List<List<Piece>> now = row.now(), then = row.then();
        List<Boolean> onlyThen = row.onlyThen();
        int room = right - x - iconsW;
        // the preview is what hovering is for: shrink a little to keep it before giving it up
        boolean previews = rowWidth(font, now, then, true, pad, gap) * PREVIEW_MIN_SCALE <= room;
        if (!previews) {
            // a chip that only the hovered point adds is a preview: it goes with the others
            for (int i = onlyThen.size() - 1; i >= 0; i--) {
                if (onlyThen.get(i)) { now.remove(i); then.remove(i); onlyThen.remove(i); ids.remove(i); }
            }
        }
        int width = rowWidth(font, now, then, previews, pad, gap);
        float scale = width + iconsW <= right - x ? 1F : Math.max(MIN_SCALE, (right - x) / (float) (width + iconsW));
        g.pose().pushPose();
        g.pose().translate(x, y + chipH * (1F - scale), 0);
        g.pose().scale(scale, scale, 1F);
        int cx = 0;
        lastIconChip = null;
        List<Bounds> iconSpots = new ArrayList<>();
        Map<String, Bounds> chipSpots = new LinkedHashMap<>();
        float chipTop = y + chipH * (1F - scale);
        if (shown.length > 0) {
            int w = iconsW - gap;
            g.fill(cx, 0, cx + w, chipH, ((int) (a * 0.9) << 24) | (bg & 0xFFFFFF));
            int ix = cx + pad, iy = (chipH - ICON) / 2;
            for (int i : shown) {
                item(g, icons.get(i), ix, iy);
                if (expanded) iconSpots.add(spot(x, chipTop, scale, ix, ix + ICON + ICON_GAP, chipH));
                ix += ICON + ICON_GAP;
            }
            lastIconChip = new Bounds(x, Math.round(y + chipH * (1F - scale)),
                x + Math.round(w * scale), Math.round(y + chipH * (1F - scale) + chipH * scale));
            cx += iconsW;
        }
        for (int i = 0; i < now.size(); i++) {
            List<Piece> t = previews ? then.get(i) : List.of();
            int w = pad * 2 + width(font, now.get(i)) + width(font, t);
            g.fill(cx, 0, cx + w, chipH, ((int) (a * 0.9) << 24) | (bg & 0xFFFFFF));
            int ty = (chipH - font.lineHeight) / 2 + 1;
            int iy = (chipH - ICON) / 2;
            int tx = draw(g, font, now.get(i), cx + pad, ty, iy, (a << 24) | (fg & 0xFFFFFF));
            draw(g, font, t, tx, ty, iy, (a << 24) | (gold & 0xFFFFFF));
            chipSpots.put(ids.get(i), spot(x, chipTop, scale, cx, cx + w, chipH));
            cx += w + gap;
        }
        g.pose().popPose();
        lastIcons = List.copyOf(iconSpots);
        lastChips = chipSpots;
        // where the row ends on screen, for anything drawn after it
        return x + Math.round(cx * scale);
    }

    /** Where something from {@code x0} to {@code x1} in a row drawn at {@code x, top} by {@code scale} is on screen. */
    private static Bounds spot(int x, float top, float scale, int x0, int x1, int chipH) {
        return new Bounds(x + Math.round(x0 * scale), Math.round(top), x + Math.round(x1 * scale), Math.round(top + chipH * scale));
    }

    /** The chips' stat ids, their texts at {@code points}, and what a hovered {@code preview} adds to each. */
    private record Row(List<String> ids, List<List<Piece>> now, List<List<Piece>> then, List<Boolean> onlyThen) {}

    private static int iconsWidth(int shown, int pad, int gap) {
        return shown == 0 ? 0 : pad * 2 + shown * (ICON + ICON_GAP) - ICON_GAP + gap;
    }

    private static Row row(String perkId, List<PerkStats.Stat> stats, int points, int preview) {
        List<List<Piece>> now = new ArrayList<>(), then = new ArrayList<>();
        List<Boolean> onlyThen = new ArrayList<>();
        List<String> ids = new ArrayList<>();
        boolean previewing = preview >= 0 && preview != points;
        for (PerkStats.Stat s : stats) {
            PerkStats.Value v = s.valueAt(points);
            PerkStats.Value p = previewing ? s.valueAt(preview) : null;
            if (v == null) {
                // hidden at these points: a chip the hovered point would add shows whole, in gold
                if (p == null) continue;
                now.add(List.of());
                then.add(chip(perkId, s, preview, p));
                ids.add(s.id());
                onlyThen.add(true);
                continue;
            }
            now.add(chip(perkId, s, points, v));
            ids.add(s.id());
            List<Piece> t = new ArrayList<>();
            // a stat the hovered point doesn't change (a Strength level within its band) shows no arrow,
            // nor one the hovered point relabels or hides (another chip carries that change)
            if (p != null && Arrays.equals(s.labelArgsAt(points), s.labelArgsAt(preview))) {
                List<Piece> next = value(p);
                if (!next.equals(value(v)) && !next.isEmpty()) {
                    t.add(Piece.of(" → "));
                    t.addAll(next);
                } else if (s.stepped()) {
                    t.addAll(nextStep(s, points));
                }
            }
            then.add(t);
            onlyThen.add(false);
        }
        return new Row(ids, now, then, onlyThen);
    }

    /**
     * How wide {@link #render} would draw this row at full size, previews and icon chip included: the
     * room it needs to draw unshrunk. 0 when it draws nothing.
     */
    static int fullWidth(Font font, String perkId, List<PerkStats.Stat> stats, int iconCount, boolean expanded, long nowMs,
                         int points, int preview, int pad, int gap) {
        Row r = row(perkId, stats, points, preview);
        int iconsW = iconsWidth(iconsShown(iconCount, expanded, nowMs).length, pad, gap);
        if (r.now().isEmpty()) return Math.max(0, iconsW - gap);
        return iconsW + rowWidth(font, r.now(), r.then(), true, pad, gap);
    }

    /**
     * The narrowest {@link #render} draws this row: previews dropped and shrunk to {@value #MIN_SCALE}.
     * Below this it overruns its {@code right}.
     */
    static int minWidth(Font font, String perkId, List<PerkStats.Stat> stats, int iconCount, boolean expanded, long nowMs,
                        int points, int pad, int gap) {
        return (int) Math.ceil(fullWidth(font, perkId, stats, iconCount, expanded, nowMs, points, -1, pad, gap) * MIN_SCALE);
    }

    /** How wide {@link #render} draws {@code stats} at {@code points} with no preview, unscaled; 0 for none. */
    static int width(Font font, List<PerkStats.Stat> stats, int points, int pad, int gap) {
        List<List<Piece>> now = new ArrayList<>();
        for (PerkStats.Stat s : stats) {
            PerkStats.Value v = s.valueAt(points);
            if (v != null) now.add(chip(null, s, points, v));
        }
        return now.isEmpty() ? 0 : rowWidth(font, now, now, false, pad, gap);
    }

    /** Smallest the chip row shrinks to before chips may overrun. */
    private static final float MIN_SCALE = 0.6F;
    /** Smallest the row shrinks to while still showing the hovered point's previews. */
    private static final float PREVIEW_MIN_SCALE = 0.8F;

    private static int rowWidth(Font font, List<List<Piece>> now, List<List<Piece>> then, boolean previews, int pad, int gap) {
        int w = 0;
        for (int i = 0; i < now.size(); i++) {
            w += pad * 2 + width(font, now.get(i)) + (previews ? width(font, then.get(i)) : 0);
        }
        return w + gap * Math.max(0, now.size() - 1);
    }

    /**
     * A stepped stat the hovered point leaves as it is: its next value and where it comes, "→ 2 at 5 points";
     * nothing when no change comes within {@link PerkStats#LOOK_AHEAD} points.
     */
    private static List<Piece> nextStep(PerkStats.Stat s, int points) {
        int at = s.nextChangeAfter(points);
        if (at < 0) return List.of();
        List<Piece> out = new ArrayList<>();
        out.add(Piece.of(" → "));
        out.addAll(value(s.valueAt(at)));
        out.add(Piece.of(" " + Component.translatable(KEY + "next_at", at).getString()));
        return out;
    }

    /** A chip's pieces: its label at {@code points}, then its value (none for a label-only chip). */
    private static List<Piece> chip(String perkId, PerkStats.Stat s, int points, PerkStats.Value v) {
        List<Piece> value = value(v);
        ItemStack icon = statIcon(perkId, s.id());
        if (icon != null) {
            List<Piece> out = new ArrayList<>(List.of(Piece.of(icon)));
            out.addAll(value);
            return out;
        }
        List<Piece> out = new ArrayList<>(label(s.id(), s.labelArgsAt(points)));
        if (!value.isEmpty()) {
            out.add(Piece.of(" "));
            out.addAll(value);
        }
        return out;
    }

    /** The item drawn for a stat's label on {@code perkId}'s card, or null to spell the label out. */
    private static ItemStack statIcon(String perkId, String statId) {
        ResourceLocation id = perkId == null ? null : PerkStats.statIcon(perkId, statId);
        Item item = id == null ? null : BuiltInRegistries.ITEM.getOptional(id).orElse(null);
        return item == null ? null : new ItemStack(item);
    }

    /** The stat's label, with its arguments filled in and any sprite tokens turned into sprites. */
    private static List<Piece> label(String statId, Object[] args) {
        String text = Component.translatable(KEY + statId, args).getString();
        List<Piece> out = new ArrayList<>();
        int i = 0;
        while (i < text.length()) {
            int open = text.indexOf('{', i);
            if (open < 0) {
                out.add(Piece.of(text.substring(i)));
                break;
            }
            int close = text.indexOf('}', open);
            Icon icon = close < 0 ? null : token(text.substring(open + 1, close));
            if (icon == null) {
                out.add(Piece.of(text.substring(i, open + 1)));
                i = open + 1;
                continue;
            }
            if (open > i) out.add(Piece.of(text.substring(i, open)));
            out.add(Piece.of(icon));
            i = close + 1;
        }
        return out;
    }

    private static Icon token(String name) {
        return switch (name) {
            case "heart" -> Icon.HEART;
            case "half_heart" -> Icon.HALF_HEART;
            case "armour" -> Icon.ARMOUR;
            case "emerald" -> Icon.EMERALD;
            default -> null;
        };
    }

    /** How wide {@link #drawValue} draws {@code v}. */
    static int valueWidth(Font font, PerkStats.Value v) {
        return width(font, value(v));
    }

    /** A stat's value alone, as its chip would show it, on a text line at {@code y}. */
    static void drawValue(GuiGraphics g, Font font, PerkStats.Value v, int x, int y, int colour) {
        draw(g, font, value(v), x, y, y - 1, colour);
    }

    /** A value as text and sprites. */
    private static List<Piece> value(PerkStats.Value v) {
        if (v instanceof PerkStats.Text t) {
            String text = t.text().getString();
            return text.isEmpty() ? List.of() : List.of(Piece.of(text));
        }
        if (v instanceof PerkStats.Or or) return either(value(or.first()), value(or.second()));
        PerkStats.Num n = (PerkStats.Num) v;
        String sign = n.signed() && n.value() > 0 ? "+" : "";
        return switch (n.unit()) {
            case HEARTS -> pair(sign, n.value(), Icon.HEART, Icon.HALF_HEART);
            case ARMOUR -> pair(sign, n.value(), Icon.ARMOUR, Icon.HALF_ARMOUR);
            case EMERALDS -> List.of(Piece.of(sign + (long) Math.floor(n.value()) + " "), Piece.of(Icon.EMERALD));
            case MULTIPLIER -> List.of(Piece.of(sign + Component.translatable(KEY + "unit." + n.unit().key(), number(n.value(), 100.0)).getString()));
            default -> List.of(Piece.of(sign + Component.translatable(KEY + "unit." + n.unit().key(), number(n.value())).getString()));
        };
    }

    /** "a or b", the words from {@code gui.dungeontrain.perks.stat.or} ({@code %1$s or %2$s}) around each side's pieces. */
    private static List<Piece> either(List<Piece> a, List<Piece> b) {
        String pattern = Component.translatable(KEY + "or", "\u0000", "\u0001").getString();
        int ia = pattern.indexOf('\u0000'), ib = pattern.indexOf('\u0001');
        if (ia < 0 || ib < 0) {
            List<Piece> out = new ArrayList<>(a);
            out.add(Piece.of(" / "));
            out.addAll(b);
            return out;
        }
        boolean aFirst = ia < ib;
        int first = Math.min(ia, ib), second = Math.max(ia, ib);
        List<Piece> out = new ArrayList<>();
        if (first > 0) out.add(Piece.of(pattern.substring(0, first)));
        out.addAll(aFirst ? a : b);
        if (second > first + 1) out.add(Piece.of(pattern.substring(first + 1, second)));
        out.addAll(aFirst ? b : a);
        if (second + 1 < pattern.length()) out.add(Piece.of(pattern.substring(second + 1)));
        return out;
    }

    /** Points shown two to an icon (hearts, armour): full icons then a half, or a count and one icon when long. */
    private static List<Piece> pair(String sign, double points, Icon full, Icon half) {
        int whole = (int) Math.floor(points / 2.0);
        boolean halfOne = points - whole * 2.0 >= 1.0;
        if (whole == 0 && !halfOne) return List.of(Piece.of(sign + "0"));
        List<Piece> out = new ArrayList<>();
        if (!sign.isEmpty()) out.add(Piece.of(sign));
        if (whole + (halfOne ? 1 : 0) > MAX_ICONS) {
            out.add(Piece.of(number(points / 2.0) + " × "));
            out.add(Piece.of(full));
            return out;
        }
        for (int i = 0; i < whole; i++) out.add(Piece.of(full));
        if (halfOne) out.add(Piece.of(half));
        return out;
    }

    /** Whole numbers plain, others to one place; minus as a plain hyphen. */
    static String number(double v) {
        return number(v, 10.0);
    }

    /** {@code v} rounded to 1/{@code scale}, without trailing zeros (a multiplier keeps 1.25). */
    static String number(double v, double scale) {
        double r = Math.round(v * scale) / scale;
        if (r == Math.rint(r)) return Long.toString((long) r);
        String s = String.format(Locale.ROOT, scale >= 100 ? "%.2f" : "%.1f", r);
        return s.endsWith("0") ? s.substring(0, s.length() - 1) : s;
    }

    private static int width(Font font, List<Piece> pieces) {
        int w = 0;
        for (Piece p : pieces) w += p.text() == null ? ICON + ICON_GAP : font.width(p.text());
        return w;
    }

    private static int draw(GuiGraphics g, Font font, List<Piece> pieces, int x, int ty, int iy, int colour) {
        for (Piece p : pieces) {
            if (p.text() != null) {
                g.drawString(font, p.text(), x, ty, colour, false);
                x += font.width(p.text());
                continue;
            }
            if (p.item() != null) item(g, p.item(), x, iy);
            else icon(g, p.icon(), x, iy);
            x += ICON + ICON_GAP;
        }
        return x;
    }

    private static void icon(GuiGraphics g, Icon icon, int x, int y) {
        switch (icon) {
            case HEART, HALF_HEART -> {
                g.blitSprite(HEART_CONTAINER, x, y, ICON, ICON);
                g.blitSprite(icon == Icon.HEART ? HEART_FULL : HEART_HALF, x, y, ICON, ICON);
            }
            case ARMOUR -> g.blitSprite(ARMOUR_FULL, x, y, ICON, ICON);
            case HALF_ARMOUR -> g.blitSprite(ARMOUR_HALF, x, y, ICON, ICON);
            case EMERALD -> item(g, new ItemStack(Items.EMERALD), x, y);
        }
    }

    /** An item drawn at the chips' icon size. */
    private static void item(GuiGraphics g, ItemStack stack, int x, int y) {
        g.pose().pushPose();
        g.pose().translate(x, y, 0);
        g.pose().scale(ICON / 16F, ICON / 16F, 1F);
        g.renderItem(stack, 0, 0);
        g.pose().popPose();
    }
}
