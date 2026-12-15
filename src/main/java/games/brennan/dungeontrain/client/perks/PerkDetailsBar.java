package games.brennan.dungeontrain.client.perks;

import games.brennan.dungeontrain.perks.PerkRegistry;
import games.brennan.dungeontrain.perks.PerkStats;
import games.brennan.dungeontrain.perks.PerkTree;
import games.brennan.dungeontrain.perks.PerkUnlocks;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;

import java.util.List;
import java.util.Map;
import java.util.Locale;
import java.util.function.Consumer;

/**
 * The permanent details bar along the bottom of the perks menu: the hovered perk, or the one clicked
 * to keep it there. Name and class on the left with a stripe in the class colour, the description in
 * the middle, and on the right where the perk stands ({@code Points P / L}) with Unlock and Activate
 * buttons. Disabled buttons say why in their tooltip; the hint line under the points says what to do.
 */
@OnlyIn(Dist.CLIENT)
final class PerkDetailsBar {

    static final int HEIGHT = 54;
    /** An aura's effect icons when the row above them is free; else they are as tall as the chips. */
    private static final int AURA_ICON = 18;
    private static final int PAD = 8, LINE = 10, BUTTON_W = 34, BUTTON_H = 16, GAP = 4, STRIPE = 3;
    private static final int MIN_LEFT = 90, DOT_W = 8;
    private static final int SEG_H = 5, GRAPH_H = 7;
    private static final int CHIP_H = 11, CHIP_PAD = 4, CHIP_GAP = 4, CHIP_BG = 0x1B1F36;
    private static final float CLASS_SCALE = 0.75F;
    private static final int CARD_H = 18, CARD_GAP = 3, CARD_ROWS = 2, CARD_PAD = 4, CARD_MIN_W = 40;
    private static final int BLOCK_W = 6, BLOCK_H = 3;
    /** Deep indigo, a shade off the sky so the bar reads as its own surface. */
    private static final int BG = 0xF20D0B2A;
    private static final int EDGE = 0xFF3A3F6A;
    private static final String KEY = "gui.dungeontrain.perks.bar.";

    private final PerkTree tree;
    private final Font font;
    private final PerkCard text;
    private final Consumer<PerkTree.Perk> unlock;
    private final Consumer<PerkTree.Perk> activate;

    private int top, width;
    private PerkTree.Perk perk;
    private boolean locked;
    private String classShown;
    private String refusalKey;
    private String refusedFor;
    private long refusedAt;
    private static final long REFUSAL_MS = 2000;
    private UnlockTab unlockButton;
    /** Why the Unlock tab can't be pressed, said in the bar under it; null when it can. */
    private Component unlockReason;
    /** Where the mouse was last, for the Unlock tab's stat preview. */
    private double mouseX = -1, mouseY = -1;
    private Button activateButton;
    /** Teleport Player's Call a player button, or null. */
    private Button callButton;
    private static final int CALL_W = 78;
    private static final String CALL_KEY = "gui.dungeontrain.warlock.call.";
    /** The death screen's menu: Unlock only, no Activate and no Active Points. */
    private boolean unlockOnly;
    private boolean noUnlock;
    /** The menu in play: the tab is Activate, not Unlock; unlock points are spent after death. */
    private boolean activeOnly;
    private String builtFor = "";
    private PointsGraph graph;
    private int graphX, graphY, graphW, graphHover = -1;

    PerkDetailsBar(PerkTree tree, Font font, PerkCard text, Consumer<PerkTree.Perk> unlock, Consumer<PerkTree.Perk> activate) {
        this.tree = tree;
        this.font = font;
        this.text = text;
        this.unlock = unlock;
        this.activate = activate;
    }

    /** The screen re-initialised and dropped its widgets: rebuild the buttons on the next update. */
    void invalidate() {
        builtFor = "";
    }

    /** Show why an action on {@code perkId} was refused, in place of its status line, for a moment. */
    void refused(String perkId, String key, long now) {
        refusedFor = perkId;
        refusalKey = key;
        refusedAt = now;
    }

    int top() {
        return top;
    }

    boolean contains(double mx, double my) {
        return my >= top;
    }

    /** Unlock only: the Activate button and every Active Points line drop out. */
    void unlockOnly(boolean on) {
        if (on == unlockOnly) return;
        unlockOnly = on;
        builtFor = "";
    }

    /** Activate only: the tab activates, in Cosmic Apples, and the right-hand Activate button drops out. */
    void activeOnly(boolean on) {
        if (on == activeOnly) return;
        activeOnly = on;
        builtFor = "";
    }

    /** The death menu's points are all spent: the Unlock tab and why-not line give way to its Next button. */
    void noUnlock(boolean on) {
        if (on == noUnlock) return;
        noUnlock = on;
        builtFor = "";
    }

    /** The buttons, rebuilt when the perk or its state changes; empty while nothing is shown. */
    List<Button> buttons() {
        List<Button> out = new java.util.ArrayList<>(3);
        if (unlockButton != null) out.add(unlockButton);
        if (activateButton != null) out.add(activateButton);
        if (callButton != null) out.add(callButton);
        return out;
    }

    /**
     * Teleport Player's Call a player button: shown with points in the perk, outside the death menu.
     * Greyed, saying why, while there is no one to call or the perk is cooling down.
     */
    private Button callButton(PerkTree.Perk shown, PerkMenuSnapshot snap) {
        if (!showsCall(shown, snap)) return null;
        int bx = width - PAD - (BUTTON_W + GAP) * buttonCount() - CALL_W, by = top + (HEIGHT - BUTTON_H) / 2;
        Button button = Button.builder(Component.translatable(CALL_KEY + "button"),
            b -> games.brennan.dungeontrain.client.warlock.TeleportCallClient.open())
            .bounds(bx, by, CALL_W, BUTTON_H).build();
        int wait = games.brennan.dungeontrain.client.warlock.TeleportCallClient.cooldownSeconds();
        boolean noOne = games.brennan.dungeontrain.client.warlock.TeleportCallClient.listed()
            && games.brennan.dungeontrain.client.warlock.TeleportCallClient.entries().isEmpty();
        if (noOne || wait > 0) {
            button.active = false;
            button.setTooltip(Tooltip.create(noOne ? Component.translatable(CALL_KEY + "no_one")
                : Component.translatable("gui.dungeontrain.warlock.ready_in", Component.translatable("gui.dungeontrain.perks.stat.unit.seconds", wait))));
        }
        return button;
    }

    private boolean showsCall(PerkTree.Perk shown, PerkMenuSnapshot snap) {
        return shown != null && !unlockOnly && !noUnlock
            && games.brennan.dungeontrain.perks.effects.warlock.WarlockPerks.TELEPORT_PLAYER.equals(shown.id())
            && PerkRegistry.isBuilt(shown.id()) && snap.points(shown.id()) > 0;
    }

    /** What the call button shows, so the bar rebuilds it when that changes; keeps its list fresh meanwhile. */
    private String callKey(PerkTree.Perk shown, PerkMenuSnapshot snap) {
        if (!showsCall(shown, snap)) return "";
        games.brennan.dungeontrain.client.warlock.TeleportCallClient.keepFresh();
        return games.brennan.dungeontrain.client.warlock.TeleportCallClient.version() + ":"
            + games.brennan.dungeontrain.client.warlock.TeleportCallClient.cooldownSeconds();
    }

    /** How many buttons sit at the right of the bar: Activate, unless unlocking only (Unlock is the tab above). */
    private int buttonCount() {
        return unlockOnly || activeOnly ? 0 : 1;
    }

    /** A greyed control under the mouse whose perk's path is shut, and whether it puts in an active point. */
    record ShutPath(PerkTree.Perk perk, boolean activate) {}

    /**
     * Under the mouse, the greyed tab (Unlock on death, Activate in play) or the greyed Activate button,
     * greyed because its perk's path is shut: the perk and which rule, so the click can say why on the stars
     * ({@link PathDenial}). Null for anything else, which a greyed control still swallows silently.
     */
    ShutPath shutPathAt(double mx, double my, PerkMenuSnapshot snap) {
        PerkTree.Perk p = perk;
        if (p == null || p.isRoot()) return null;
        boolean onTab = greyedUnder(unlockButton, mx, my), onButton = greyedUnder(activateButton, mx, my);
        if (!onTab && !onButton) return null;
        boolean activate = onButton || activeOnly;
        PerkRegistry.bootstrap();
        if (!PerkRegistry.isBuilt(p.id())) return null;
        if (!activate) return tree.reachableNow(p.id(), snap::isUnlocked) ? null : new ShutPath(p, false);
        int level = snap.unlockLevel(p.id());
        if (level <= 0 || snap.points(p.id()) >= level) return null;
        return tree.activeReachable(p.id(), other -> snap.points(other) > 0) ? null : new ShutPath(p, true);
    }

    private static boolean greyedUnder(Button b, double mx, double my) {
        return b != null && !b.active && mx >= b.getX() && mx < b.getX() + b.getWidth() && my >= b.getY()
            && my < b.getY() + b.getHeight();
    }

    /** Over the Unlock tab standing on the bar's top edge. */
    boolean tabContains(double mx, double my) {
        // by bounds, not isMouseOver, which ignores a greyed tab
        Button t = unlockButton;
        return t != null && mx >= t.getX() && mx < t.getX() + t.getWidth() && my >= t.getY() && my < t.getY() + t.getHeight();
    }

    /**
     * Lay out for this frame. Returns true when the buttons were rebuilt (the screen swaps its widgets).
     */
    boolean update(int screenW, int screenH, PerkTree.Perk shown, boolean isLocked, String hoveredClass, PerkMenuSnapshot snap) {
        width = screenW;
        top = screenH - HEIGHT;
        perk = shown;
        locked = isLocked;
        classShown = shown == null ? hoveredClass : null;
        if (shown == null || isLocked) panes.keptPerk(shown == null ? null : shown.id());
        String key = shown == null ? "" : shown.id() + "|" + isLocked + "|" + snap.unlockLevel(shown.id()) + "|" + snap.points(shown.id())
            + "|" + snap.unlockPoints() + "|" + snap.activePoints() + "|" + screenW + "x" + screenH;
        key += "|" + callKey(shown, snap) + "|" + paneShown();
        if (key.equals(builtFor)) return false;
        builtFor = key;
        callButton = callButton(shown, snap);
        if (shown == null || shown.isRoot() || noUnlock || paneShown()) {
            unlockButton = null;
            activateButton = null;
            unlockReason = null;
            return true;
        }
        PerkRegistry.bootstrap();
        if (!PerkRegistry.isBuilt(shown.id())) {
            // not built yet: the tab says so itself, in menu, death screen and play alike, with nothing under it
            unlockButton = UnlockTab.comingSoon(font, screenW / 2, top, Component.translatable("gui.dungeontrain.perks.coming_soon"));
            unlockReason = null;
            activateButton = null;
            return true;
        }
        // Unlock: the tab centred on the bar's top edge, naming the level it buys; why not, under it in the bar.
        // Small and grey until the perk's points are filled, though it can still be pressed; points are gone
        // at death, so the death screen's menu has nothing to fill
        if (activeOnly) {
            buildActivateTab(shown, isLocked, snap);
            return true;
        }
        int level = snap.unlockLevel(shown.id());
        boolean unfilled = !unlockOnly && level > 0 && snap.points(shown.id()) < level;
        unlockButton = UnlockTab.centred(font, screenW / 2, top, Component.translatable(KEY + "unlock"),
            level + 1, shown.unlockCost(), unfilled, b -> unlock.accept(shown));
        Component why = unlockBlocked(shown, snap);
        if (!isLocked) {
            // a hovered perk is shown, never bought: an outline when it could be unlocked once
            // selected, grey when it couldn't or isn't filled; Activate stays away
            unlockButton.look(why == null && !unfilled ? UnlockTab.Look.AVAILABLE : UnlockTab.Look.BLOCKED);
            unlockReason = null;
            activateButton = null;
            return true;
        }
        unlockReason = why;
        unlockButton.look(why != null ? UnlockTab.Look.BLOCKED : unfilled ? UnlockTab.Look.UNFILLED : UnlockTab.Look.READY);
        if (unlockOnly) {
            activateButton = null;
            return true;
        }
        activateButton = activateButton(shown, snap);
        return true;
    }

    /**
     * In play the tab is Activate, in the Unlock tab's place: the badge is the point it puts in, the cost
     * in Cosmic Apples. A hovered perk gets the outline when a point could go in once selected; the
     * selected one says why not under the tab, as Unlock does.
     */
    private void buildActivateTab(PerkTree.Perk shown, boolean isLocked, PerkMenuSnapshot snap) {
        activateButton = null;
        unlockButton = UnlockTab.activate(font, width / 2, top, Component.translatable(KEY + "activate"),
            Math.min(snap.points(shown.id()), Math.max(0, snap.unlockLevel(shown.id()) - 1)) + 1, snap.nextRankCost(),
            b -> activate.accept(shown));
        Component why = activateBlocked(shown, snap);
        if (!isLocked) {
            unlockButton.look(why == null ? UnlockTab.Look.AVAILABLE : UnlockTab.Look.BLOCKED);
            unlockReason = null;
            return;
        }
        unlockReason = why;
        unlockButton.look(why == null ? UnlockTab.Look.READY : UnlockTab.Look.BLOCKED);
    }

    /** The Activate button at the bar's right, greyed with why when it can't be pressed. */
    private Button activateButton(PerkTree.Perk shown, PerkMenuSnapshot snap) {
        int bx = width - PAD - BUTTON_W, by = top + (HEIGHT - BUTTON_H) / 2;
        Button button = new CostButton(bx, by, BUTTON_W, BUTTON_H, CostButton.Currency.APPLE, snap.nextRankCost(),
            Component.translatable(KEY + "activate"), b -> activate.accept(shown));
        Component activateWhy = activateBlocked(shown, snap);
        button.active = activateWhy == null;
        if (activateWhy != null) button.setTooltip(Tooltip.create(activateWhy));
        return button;
    }

    /** Why Unlock can't be pressed now, or null when it can. Unlocks a locked perk, or again for one more point. */
    private Component unlockBlocked(PerkTree.Perk p, PerkMenuSnapshot s) {
        PerkRegistry.bootstrap();
        if (!PerkRegistry.isBuilt(p.id())) return Component.translatable("gui.dungeontrain.perks.not_built");
        int level = s.unlockLevel(p.id());
        if (!tree.reachableNow(p.id(), s::isUnlocked)) return Component.translatable("gui.dungeontrain.perks.card.needs_path");
        int spent = s.unlockSpent(tree);
        if (level > 0 && !PerkUnlocks.allowed(level + 1, spent)) {
            return Component.translatable("gui.dungeontrain.perks.card.gate", PerkCard.ap(PerkUnlocks.spentNeeded(level + 1) - spent),
                PerkUnlocks.levelLimit(spent));
        }
        if (s.unlockPoints() < p.unlockCost()) return Component.translatable("gui.dungeontrain.perks.card.you_hold", s.unlockPoints());
        return null;
    }

    /** Why Activate can't be pressed now, or null when it can. Adds a point while below the unlock level. */
    private Component activateBlocked(PerkTree.Perk p, PerkMenuSnapshot s) {
        PerkRegistry.bootstrap();
        if (!PerkRegistry.isBuilt(p.id())) return Component.translatable("gui.dungeontrain.perks.not_built");
        int level = s.unlockLevel(p.id());
        if (level <= 0) return Component.translatable("gui.dungeontrain.perks.refused.locked");
        if (s.points(p.id()) >= level) return Component.translatable(KEY + "full");
        if (!tree.activeReachable(p.id(), other -> s.points(other) > 0)) {
            return Component.translatable("gui.dungeontrain.perks.card.needs_active_path");
        }
        if (!s.canAffordRank()) return Component.translatable("gui.dungeontrain.perks.card.next_cost", s.nextRankCost(), s.activePoints());
        return null;
    }

    /** Width of the left column: wide enough for every line in it, never narrower than {@link #MIN_LEFT}. */
    private int leftColumn(String... lines) {
        int w = MIN_LEFT;
        for (String l : lines) w = Math.max(w, font.width(l) + 12);
        return w;
    }

    /** A thin vertical rule between the bar's sections. */
    private void divider(GuiGraphics g, int x, int a) {
        g.fill(x, top + PAD - 2, x + 1, top + HEIGHT - PAD + 2, ((int) (a * 0.8) << 24) | (EDGE & 0xFFFFFF));
    }

    /**
     * A class hovered in the Classes list. Left column: its name over one segment per perk. Right of a divider:
     * one card per perk in two rows, filling columns left to right, each showing its points as blocks.
     * What doesn't fit ends in a "+N" card.
     */
    private void renderClass(GuiGraphics g, PerkMenuSnapshot snap, int a) {
        PerkTree.PerkClass c = tree.perkClass(classShown).orElse(null);
        if (c == null) return;
        List<PerkTree.Perk> perks = tree.perksOf(c.id());
        g.fill(0, top + 1, STRIPE, top + HEIGHT, (a << 24) | (c.colour() & 0xFFFFFF));
        int x = PAD + STRIPE, y = top + PAD;
        g.drawString(font, PerkNames.cls(c), x, y, (a << 24) | (c.colour() & 0xFFFFFF), true);
        int column = leftColumn(PerkNames.cls(c));
        renderSegments(g, snap, perks, c.colour(), x, y + LINE + 4, column - 12, a);
        int split = x + column;
        divider(g, split, a);

        int left = split + 8, right = width - PAD;
        int colW = 0;
        for (PerkTree.Perk p : perks) colW = Math.max(colW, cardWidth(p, snap));
        colW = Math.min(colW, Math.max(CARD_MIN_W, right - left));
        int cols = Math.max(1, (right - left + CARD_GAP) / (colW + CARD_GAP));
        int fits = cols * CARD_ROWS;
        int y0 = top + 1 + (HEIGHT - 1 - CARD_ROWS * CARD_H - (CARD_ROWS - 1) * CARD_GAP) / 2;
        for (int i = 0; i < perks.size(); i++) {
            int cx = left + i / CARD_ROWS * (colW + CARD_GAP), cy = y0 + i % CARD_ROWS * (CARD_H + CARD_GAP);
            if (i == fits - 1 && perks.size() > fits) {
                card(g, cx, cy, colW, null, snap, 0, "+" + (perks.size() - i), a);
                break;
            }
            card(g, cx, cy, colW, perks.get(i), snap, c.colour(), null, a);
        }
    }

    /**
     * The class's perks as one graph: active ones filled in the class colour, unlocked ones with no point
     * outlined, locked ones dark ({@link PointsGraph} turns it into a bar when the blocks get too thin).
     */
    private void renderSegments(GuiGraphics g, PerkMenuSnapshot snap, List<PerkTree.Perk> perks, int colour,
                                int x, int y, int maxW, int a) {
        int active = 0, unlocked = 0;
        for (PerkTree.Perk p : perks) {
            if (snap.points(p.id()) > 0) active++;
            else if (snap.unlockLevel(p.id()) > 0) unlocked++;
        }
        new PointsGraph(active, unlocked, perks.size() - active - unlocked, perks.size())
            .render(g, font, x, y, maxW, SEG_H, colour, a / 255.0, -1, 0.75F);
    }

    /** Wide enough for the name, or for its point blocks if they run longer. */
    private int cardWidth(PerkTree.Perk p, PerkMenuSnapshot snap) {
        int level = snap.unlockLevel(p.id());
        int blocks = PointsGraph.forPerk(snap.points(p.id()), level, 0).naturalWidth(BLOCK_W, BLOCK_H);
        return CARD_PAD * 2 + Math.max(font.width(text.name(p)), blocks);
    }

    /**
     * One perk's card, {@code w} wide in its column: the name, and under it its points the way a star's ring
     * shows them: stars for completed fifties, moons for completed fives, then the five being filled (one block per point). Edged and faintly
     * filled in the class colour once unlocked; dark and muted while locked. A null perk draws {@code more}.
     */
    private void card(GuiGraphics g, int x, int y, int w, PerkTree.Perk p, PerkMenuSnapshot snap, int colour,
                      String more, int a) {
        int level = p == null ? 0 : snap.unlockLevel(p.id());
        boolean on = level > 0;
        int fill = on ? SkyDraw.withAlpha(colour, 0.14 * a / 255.0) : ((int) (a * 0.6) << 24) | (SkyPalette.PANEL & 0xFFFFFF);
        int edge = on ? SkyDraw.withAlpha(colour, 0.85 * a / 255.0) : ((int) (a * 0.9) << 24) | (EDGE & 0xFFFFFF);
        int h = CARD_H;
        g.fill(x + 1, y + 1, x + w - 1, y + h - 1, fill);
        g.fill(x + 1, y, x + w - 1, y + 1, edge);
        g.fill(x + 1, y + h - 1, x + w - 1, y + h, edge);
        g.fill(x, y + 1, x + 1, y + h - 1, edge);
        g.fill(x + w - 1, y + 1, x + w, y + h - 1, edge);
        int tx = x + CARD_PAD, ty = y + 2;
        if (p == null) {
            g.drawString(font, more, tx, y + (h - font.lineHeight) / 2 + 1, (a << 24) | (SkyPalette.MUTED & 0xFFFFFF), false);
            return;
        }
        String name = font.plainSubstrByWidth(text.name(p), w - CARD_PAD * 2);
        g.drawString(font, name, tx, ty, (a << 24) | ((on ? SkyPalette.FG : SkyPalette.MUTED) & 0xFFFFFF), false);
        if (!on) return;
        int points = snap.points(p.id()), room = w - CARD_PAD * 2;
        PointsGraph cardGraph = PointsGraph.forPerk(points, level, 0);
        int gw = Math.min(room, cardGraph.naturalWidth(BLOCK_W, BLOCK_H));
        cardGraph
            .render(g, font, tx, y + h - 2 - BLOCK_H, Math.max(gw, room / 2), BLOCK_H, colour, a / 255.0, -1, 0.5F);
    }

    /**
     * The Engine hovered or kept: how many points are active against how many the unlocked perks can
     * hold, and what each currency does, each beside its icon.
     */
    private void renderEngine(GuiGraphics g, PerkMenuSnapshot snap, int a) {
        g.fill(0, top + 1, STRIPE, top + HEIGHT, (a << 24) | (SkyPalette.GOLD & 0xFFFFFF));
        int holds = 0;
        for (int level : snap.unlocks().values()) holds += Math.max(0, level);
        int x = PAD + STRIPE, y = top + PAD - 1, icon = 8, tx = x + icon + 5;
        if (unlockOnly) {
            g.blit(PerkCounters.ADVANCEMENT_ICON, x, y + LINE + 1, icon, icon, 0, 0, PerkCounters.ICON_TEX, PerkCounters.ICON_TEX,
                PerkCounters.ICON_TEX, PerkCounters.ICON_TEX);
            g.drawString(font, Component.translatable(KEY + "engine.advancements"), tx, y + LINE + 2,
                ((int) (a * 0.85) << 24) | (SkyPalette.FG & 0xFFFFFF), false);
            return;
        }
        g.drawString(font, Component.translatable(KEY + "engine.active", snap.ranksBought(), holds), x, y,
            (a << 24) | (SkyPalette.FG & 0xFFFFFF), false);
        int y2 = y + LINE + 2, y3 = y2 + LINE + 1;
        g.blit(PerkCounters.ADVANCEMENT_ICON, x, y2 - 1, icon, icon, 0, 0, PerkCounters.ICON_TEX, PerkCounters.ICON_TEX,
            PerkCounters.ICON_TEX, PerkCounters.ICON_TEX);
        g.drawString(font, Component.translatable(KEY + "engine.advancements"), tx, y2, ((int) (a * 0.85) << 24) | (SkyPalette.FG & 0xFFFFFF), false);
        g.pose().pushPose();
        g.pose().translate(x, y3 - 1, 0);
        g.pose().scale(0.5F, 0.5F, 1F);
        g.renderItem(new net.minecraft.world.item.ItemStack(games.brennan.dungeontrain.registry.ModItems.COSMIC_APPLE.get()), 0, 0);
        g.pose().popPose();
        g.drawString(font, Component.translatable(KEY + "engine.apples"), tx, y3, ((int) (a * 0.85) << 24) | (SkyPalette.FG & 0xFFFFFF), false);
    }

    /** Favourite Author's "Following N (M active)" button, where it was last drawn; null when not shown. */
    private FollowingChip.Hit followingHit;
    /** The perk's second screen, in the details' place while open. */
    private final PerkPaneHost panes = new PerkPaneHost();

    /** Leave a second screen for the details (Esc). Returns whether one was open. */
    boolean closePane() {
        boolean was = paneShown();
        if (was) panes.close();
        return was;
    }

    private boolean paneShown() {
        return perk != null && panes.showing(perk.id());
    }

    void render(GuiGraphics g, PerkMenuSnapshot snap, double fade) {
        int a = (int) (fade * 255);
        for (Button b : buttons()) b.setAlpha((float) fade);
        g.fill(0, top, width, top + HEIGHT, (Math.min(a, BG >>> 24) << 24) | (BG & 0xFFFFFF));
        g.fill(0, top, width, top + 1, (a << 24) | (EDGE & 0xFFFFFF));
        if (perk == null && classShown != null) {
            renderClass(g, snap, a);
            return;
        }
        if (perk == null) {
            // Opened with P before anything is unlocked: nothing here can be used yet, so say so
            // instead of inviting a click. The death screen's menu (where unlocking happens) keeps the hint.
            // In game with perks unlocked and an apple point to spend: count what's unlocked and active.
            boolean notReady = activeOnly && snap.unlocked().isEmpty();
            boolean canActivate = activeOnly && !notReady && snap.activePoints() > 0;
            int unlocked = snap.unlocked().size();
            int active = snap.active().size();
            Component hint = notReady ? Component.translatable(KEY + "not_ready")
                : canActivate && active == 0 ? Component.translatable(KEY + "no_active", unlocked)
                : canActivate ? Component.translatable(KEY + "some_active", unlocked, active)
                : Component.translatable(KEY + "hint");
            int colour = ((int) (a * 0.8) << 24) | (SkyPalette.MUTED & 0xFFFFFF);
            java.util.List<net.minecraft.util.FormattedCharSequence> lines = font.split(hint, Math.max(40, width - 2 * STRIPE - 24));
            int lineH = font.lineHeight + 2;
            int y = top + (HEIGHT - lines.size() * lineH) / 2 + 2;
            for (net.minecraft.util.FormattedCharSequence line : lines) {
                g.drawString(font, line, (width - font.width(line)) / 2, y, colour, false);
                y += lineH;
            }
            return;
        }
        PerkTree.Perk p = perk;
        if (p.isRoot()) {
            renderEngine(g, snap, a);
            return;
        }
        boolean comingSoon = !PerkRegistry.isBuilt(p.id());
        int colour = comingSoon ? SkyPalette.MUTED : SkyPalette.classColour(tree, p);
        g.fill(0, top + 1, STRIPE, top + HEIGHT, (a << 24) | (colour & 0xFFFFFF));

        PerkPane pane = comingSoon ? null : PerkPane.of(p.id());
        if (pane != null && paneShown()) {
            panes.render(g, font, pane, text.name(p), colour, PAD + STRIPE, width - PAD, top, CHIP_H, CHIP_PAD,
                unlockOnly ? snap.unlockLevel(p.id()) : snap.points(p.id()), !unlockOnly, a, mouseX, mouseY);
            return;
        }
        // top row: the name, the points graph across the row, then the class and tier
        int x = PAD + STRIPE, y = top + 5;
        int contentRight = width - PAD - (BUTTON_W + GAP) * buttonCount() - (callButton != null ? CALL_W + GAP : 0) - 6;
        String name = text.name(p);
        g.drawString(font, name, x, y, (a << 24) | (colour & 0xFFFFFF), true);
        String cls = tree.perkClass(p.cls()).map(PerkNames::cls).orElse("").toUpperCase(Locale.ROOT)
            + " · " + Component.translatable(KEY + "tier", p.tier()).getString().toUpperCase(Locale.ROOT) + (locked ? "  •" : "");
        int clsW = (int) Math.ceil(font.width(cls) * CLASS_SCALE);
        g.pose().pushPose();
        g.pose().translate(contentRight - clsW, y + 2, 0);
        g.pose().scale(CLASS_SCALE, CLASS_SCALE, 1F);
        g.drawString(font, cls, 0, 0, (a << 24) | (SkyPalette.MUTED & 0xFFFFFF), false);
        g.pose().popPose();
        graphX = x + font.width(name) + 8;
        graphY = y;
        graphW = Math.max(0, contentRight - clsW - 8 - graphX);
        graph = unlockOnly && snap.points(p.id()) == 0 ? PointsGraph.forUnlocks(snap.unlockLevel(p.id()), 1) : perkGraph(p, snap);
        if (comingSoon) {
            // no points to show: a perk that isn't built yet carries a tag where its graph would be
            Component tag = Component.translatable("gui.dungeontrain.perks.coming_soon").withStyle(ChatFormatting.ITALIC);
            g.drawString(font, tag, graphX, y, (a << 24) | (SkyPalette.MUTED & 0xFFFFFF), false);
            graphW = 0;
        } else if (graphW > 0) {
            graph.render(g, font, graphX, graphY, graphW, GRAPH_H, colour, a / 255.0, graphHover, 1F);
        }

        // below: the description, then the per-point line; a refusal takes the last line, in red;
        // the perk's key stats as chips along the bottom
        int dy = y + LINE + 2, mw = contentRight - x;
        List<PerkStats.Stat> stats = PerkStats.of(p.id());
        games.brennan.dungeontrain.perks.aura.AuraDef aura = comingSoon ? null : games.brennan.dungeontrain.perks.aura.Auras.of(p.id());
        int chipY = top + HEIGHT - 4 - CHIP_H;
        // unlocking only (points are gone at death): what you've unlocked, filled; in play, the points in it now
        int statPoints = unlockOnly ? snap.unlockLevel(p.id()) : snap.points(p.id());
        List<net.minecraft.world.item.ItemStack> icons = StatChips.stacks(PerkStats.icons(p.id()));
        boolean footFree = stats.isEmpty() && icons.isEmpty() && aura == null && unlockReason == null;
        int max = ((footFree ? top + HEIGHT : chipY) - 1 - dy) / LINE;
        // a second screen's button takes the right end of the foot row
        int footRight = pane == null ? contentRight : contentRight - PerkPaneHost.buttonWidth(font, pane, CHIP_PAD) - CHIP_GAP;
        // the chips and the "why not" line share the foot of the bar and never overlap (FootRowLayout)
        boolean refused = refusalKey != null && p.id().equals(refusedFor) && net.minecraft.Util.getMillis() - refusedAt < REFUSAL_MS;
        int auraIcon = AURA_ICON;
        FootRowLayout.Placement foot = footPlacement(p, snap, stats, icons, aura, auraIcon, statPoints, x, footRight);
        if (aura != null && (refused || foot.reasonAbove() || !p.point().isEmpty() || font.width(text.descText(p)) > mw
            || AuraChips.fullWidth(font, aura, statPoints, !unlockOnly, auraIcon, CHIP_PAD, CHIP_GAP) > footRight - x)) {
            // something needs the row above the effects, or they are too many to draw large: they keep to the foot row
            auraIcon = CHIP_H;
            foot = footPlacement(p, snap, stats, icons, aura, auraIcon, statPoints, x, footRight);
        }
        int room = refused || foot.reasonAbove() ? max - 1 : max;
        int shown = 0;
        for (FormattedCharSequence l : font.split(Component.literal(text.descText(p)), mw)) {
            if (shown >= room) break;
            g.drawString(font, l, x, dy + shown++ * LINE, (a << 24) | (SkyPalette.FG & 0xFFFFFF), false);
        }
        if (!p.point().isEmpty()) {
            for (FormattedCharSequence l : font.split(Component.translatable("gui.dungeontrain.perks.per_point", text.pointText(p)), mw)) {
                if (shown >= room) break;
                g.drawString(font, l, x, dy + shown++ * LINE, (a << 24) | (SkyPalette.MUTED & 0xFFFFFF), false);
            }
        }
        if (refused) {
            String why = font.plainSubstrByWidth(Component.translatable(refusalKey).getString(), mw);
            g.drawString(font, why, x, dy + (max - 1) * LINE, (a << 24) | 0xFFC9C9, false);
        }
        // a hovered point's preview of an aura takes the line's place beside the effects
        boolean auraPreview = aura != null && !foot.reasonAbove() && unlockPreview(p, snap) < 0 && previewPoints(-1) > statPoints;
        if (unlockReason != null && !auraPreview && !(refused && foot.reasonAbove())) {
            // why the tab is greyed: beside the chips at the foot, or on the row above them (a refusal takes that row)
            renderReason(g, foot, x, footRight, foot.reasonAbove() ? dy + (max - 1) * LINE : top + HEIGHT - font.lineHeight - 3, a);
        }
        int chipRight = auraPreview ? footRight : foot.chipRight();
        int chipsEnd = stats.isEmpty() && icons.isEmpty() ? x
            : renderStats(g, stats, icons, statPoints, unlockPreview(p, snap), x, chipY, chipRight, a);
        followingHit = null;
        if (FollowingChip.shows(p.id(), snap.unlockLevel(p.id()))) {
            // on the free line under the description when there is one, else after the chips
            boolean lineFree = shown < room;
            int fy = lineFree ? dy + shown * LINE - 1 : chipY;
            followingHit = FollowingChip.render(g, font, lineFree ? x : chipsEnd, fy, lineFree ? contentRight : chipRight,
                CHIP_H, CHIP_PAD, a, mouseX, mouseY);
        }
        panes.renderButton(g, font, pane, contentRight, chipY, CHIP_H, CHIP_PAD, a, mouseX, mouseY);
        if (aura != null) {
            AuraChips.render(g, font, aura, statPoints, previewPoints(unlockPreview(p, snap)), x, chipY + CHIP_H, chipRight,
                auraIcon, CHIP_H, CHIP_PAD, CHIP_GAP, colour, SkyPalette.GOLD, a, !unlockOnly, mouseX, mouseY);
        }
        if (!stats.isEmpty() || !icons.isEmpty()) renderHover(p, pane, statPoints, chipY - 2, a);
    }

    /** What the icon or stat chip under the mouse is: an icon's details, or the word a chip's icon stands for. */
    private void renderHover(PerkTree.Perk p, PerkPane pane, int points, int bottom, int a) {
        int icon = pane != null && pane.detailsIcons() ? StatChips.iconAt(mouseX, mouseY) : -1;
        if (icon >= 0) {
            StatChips.Bounds at = StatChips.iconBounds(icon);
            pane.iconDetails(font, icon, points, (at.x0() + at.x1()) / 2, bottom, width, a);
            return;
        }
        Map.Entry<String, StatChips.Bounds> chip = StatChips.chipAt(mouseX, mouseY);
        if (chip == null || PerkStats.statIcon(p.id(), chip.getKey()) == null) return;
        HoverBox.show(font, Component.translatable("gui.dungeontrain.perks.stat." + chip.getKey()), null, List.of(),
            (chip.getValue().x0() + chip.getValue().x1()) / 2, bottom, width, a);
    }

    /**
     * With the Unlock tab hovered, the points the level it names holds when full (its stats at 100%);
     * otherwise -1. Never for Activate, nor a coming-soon perk.
     */
    private int unlockPreview(PerkTree.Perk p, PerkMenuSnapshot snap) {
        if (activeOnly || !PerkRegistry.isBuilt(p.id()) || !tabContains(mouseX, mouseY)) return -1;
        return snap.unlockLevel(p.id()) + 1;
    }

    /**
     * The stat chips at the perk's points now; with a graph block or the Unlock tab hovered, each previews
     * that value in gold ({@link StatChips}).
     */
    private int renderStats(GuiGraphics g, List<PerkStats.Stat> stats, List<net.minecraft.world.item.ItemStack> icons,
                            int points, int unlockPreview, int x, int y, int right, int a) {
        int preview = previewPoints(unlockPreview);
        return StatChips.render(g, font, perk.id(), stats, icons, iconsExpanded(), net.minecraft.Util.getMillis(), points, preview,
            x, y, right, CHIP_H, CHIP_PAD, CHIP_GAP, CHIP_BG, SkyPalette.FG, SkyPalette.GOLD, a);
    }

    /** The icon chip opens to its whole list once the perk is kept, or while the mouse is on it. */
    private boolean iconsExpanded() {
        StatChips.Bounds was = StatChips.lastIconChip();
        PerkPane pane = perk == null ? null : PerkPane.of(perk.id());
        return locked || (pane != null && pane.detailsIcons()) || (was != null && was.contains(mouseX, mouseY));
    }

    /** Where the foot row's chips end and the "why not" line goes, measured from what will be drawn. */
    private FootRowLayout.Placement footPlacement(PerkTree.Perk p, PerkMenuSnapshot snap, List<PerkStats.Stat> stats,
                                                  List<net.minecraft.world.item.ItemStack> icons,
                                                  games.brennan.dungeontrain.perks.aura.AuraDef aura, int auraIcon,
                                                  int points, int x, int right) {
        int reasonW = unlockReason == null ? 0 : font.width(unlockReason);
        if (reasonW == 0) return FootRowLayout.place(x, right, width, 0, 0, 0, CHIP_GAP);
        int preview = previewPoints(unlockPreview(p, snap));
        long now = net.minecraft.Util.getMillis();
        int full = 0, min = 0;
        if (!stats.isEmpty() || !icons.isEmpty()) {
            full = StatChips.fullWidth(font, p.id(), stats, icons.size(), iconsExpanded(), now, points, preview, CHIP_PAD, CHIP_GAP);
            min = StatChips.minWidth(font, p.id(), stats, icons.size(), iconsExpanded(), now, points, CHIP_PAD, CHIP_GAP);
        }
        if (aura != null) {
            // the effects are also their switches, so the line makes way rather than shrink them
            full = Math.max(full, AuraChips.fullWidth(font, aura, points, !unlockOnly, auraIcon, CHIP_PAD, CHIP_GAP));
            min = full;
        }
        return FootRowLayout.place(x, right, width, full, Math.min(min, full), reasonW, CHIP_GAP);
    }

    /**
     * The "why not" line where {@code foot} puts it: beside the chips (full size, or shrunk to fit), or shrunk
     * (then cut) on the row above them. Shrunk text keeps its baseline at the bottom of its row.
     */
    private void renderReason(GuiGraphics g, FootRowLayout.Placement foot, int x, int right, int y, int a) {
        int colour = ((int) (a * 0.9) << 24) | (SkyPalette.MUTED & 0xFFFFFF);
        float scale = foot.reasonScale();
        if (scale >= 1F) {
            g.drawString(font, unlockReason, foot.reasonX(), y, colour, false);
            return;
        }
        String text = unlockReason.getString();
        if (foot.reasonAbove()) {
            int room = (int) ((right - x) / scale);
            if (font.width(text) > room) text = font.plainSubstrByWidth(text, room - font.width("…")) + "…";
        }
        g.pose().pushPose();
        g.pose().translate(foot.reasonX(), y + font.lineHeight * (1F - scale), 0);
        g.pose().scale(scale, scale, 1F);
        g.drawString(font, text, 0, 0, colour, false);
        g.pose().popPose();
    }

    /** The points a hovered Unlock tab or graph block would give, or -1. */
    private int previewPoints(int unlockPreview) {
        return unlockPreview >= 0 ? unlockPreview
            : graph != null && graph.holdsPoints(graphW, GRAPH_H, graphHover) ? graph.pointsAt(graphHover) : -1;
    }

    /** A perk's points as stars (fifties), moons (fives) and the five being filled, and one dark block for the next unlock. */
    private static PointsGraph perkGraph(PerkTree.Perk p, PerkMenuSnapshot snap) {
        int level = snap.unlockLevel(p.id()), points = Math.min(snap.points(p.id()), level);
        return PointsGraph.forPerk(points, level, 1);
    }

    /** The mouse moved: light the graph block under it. */
    void mouse(double mx, double my) {
        mouseX = mx;
        mouseY = my;
        // lit only where a click acts: a block that takes a point, never one that would need unlocking
        boolean acts = !unlockOnly && !paneShown() && overGraph(mx, my) && graph.at(graphW, GRAPH_H, mx - graphX) != PointsGraph.Kind.LOCKED;
        graphHover = acts ? graph.indexAt(graphW, GRAPH_H, mx - graphX) : -1;
    }

    private boolean overGraph(double mx, double my) {
        return graph != null && perk != null && !perk.isRoot() && graphW > 0
            && my >= graphY - 2 && my < graphY + GRAPH_H + 2 && mx >= graphX && mx < graphX + graphW;
    }

    /**
     * A click in the bar: on the graph, a filled or outlined block adds a point (never while unlocking
     * only). Unlocking is the Unlock tab's alone: a dark block does nothing. Returns true when it acted.
     */
    boolean click(double mx, double my) {
        if (perk != null && panes.click(perk.id(), mx, my)) {
            net.minecraft.client.Minecraft.getInstance().getSoundManager().play(
                net.minecraft.client.resources.sounds.SimpleSoundInstance.forUI(net.minecraft.sounds.SoundEvents.UI_BUTTON_CLICK.value(), 1.0F, 0.3F));
            return true;
        }
        if (paneShown()) return false;
        if (perk != null && AuraChips.click(perk.id(), mx, my)) return true;
        if (followingHit != null && followingHit.contains(mx, my)) {
            FollowingChip.open();
            return true;
        }
        if (unlockOnly || !overGraph(mx, my)) return false;
        PointsGraph.Kind k = graph.at(graphW, GRAPH_H, mx - graphX);
        if (k == PointsGraph.Kind.LOCKED || k == null && (!graph.layout(graphW, GRAPH_H).bar() || graph.open == 0)) return false;
        activate.accept(perk);
        return true;
    }
}
