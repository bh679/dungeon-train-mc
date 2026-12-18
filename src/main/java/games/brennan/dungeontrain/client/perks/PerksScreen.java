package games.brennan.dungeontrain.client.perks;

import games.brennan.dungeontrain.net.DungeonTrainNet;
import games.brennan.dungeontrain.net.PerkSpendPacket;
import games.brennan.dungeontrain.net.PerkUnlockPacket;
import games.brennan.dungeontrain.perks.PerkRegistry;
import games.brennan.dungeontrain.perks.PerkSolidLinks;
import games.brennan.dungeontrain.perks.PerkTree;
import games.brennan.dungeontrain.perks.PerkTreeLoader;
import games.brennan.dungeontrain.perks.PerkUnlocks;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;
import org.lwjgl.glfw.GLFW;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.function.ToIntFunction;

/**
 * The perks constellation, working the way the web page's test mode does ({@code perks.js}; see
 * {@code docs/design/perks-menu.md}). Hovering a star shows its card; clicking it acts: unlock it,
 * add a point, or unlock it again for room for one more. Every class starts hidden and appears once a
 * tier 1 perk in it is unlocked; the Classes list down the right edge shows, hides and previews
 * classes. The classes on the circle share it, and stars swing to a new layout. The two counters at
 * the bottom right hold the Advancement Points and Active Points.
 *
 * <p>Every action is a packet the server judges ({@link PerkUnlockPacket}, {@link PerkSpendPacket}); the
 * screen reacts to the re-synced state (animation, sound, HUD line), never its own guess. Not a pause
 * screen: the train keeps moving while you choose.</p>
 */
@OnlyIn(Dist.CLIENT)
public final class PerksScreen extends Screen {

    /** The sky's night blue, the colour the menu opens on; the death scene fades into it. */
    public static final int SKY_BG = SkyPalette.BG;

    /**
     * How a perk's details show. {@link DetailsMode#BAR} is on: a permanent bar along the bottom with
     * Unlock and Activate buttons, clicking a star keeps it in the bar. {@link DetailsMode#CARD_STRICT}
     * (built, off) is the floating card that closes the moment the mouse leaves the star.
     * {@link DetailsMode#CARD} is the web test mode's floating card, clicking a star acts.
     */
    enum DetailsMode { CARD, CARD_STRICT, BAR }

    static final DetailsMode DETAILS = DetailsMode.BAR;

    private static final long FADE_MS = 200;
    private static final long CARD_LINGER_MS = 250;
    private static final int CLOSE_W = 12;
    /** Labels fade in over this long once the stars stop moving. */
    private static final long LABEL_FADE_MS = 250;
    private static final double DOUBLE_CLICK_MS = 300;
    private static final int CLOSEST_ZOOM_MAX_GUI_SCALE = 9;

    private final PerkTree tree;
    private final boolean fromApple;
    private final StarField stars;
    private final PerkCard card;
    private final ClassesList classesList;
    private final PerkCounters counters;
    private final PerkDetailsBar bar;
    private final SkyLayout layout = new SkyLayout();
    private final ZoomControl zoomControl = new ZoomControl();
    private final Map<String, Long> unlockedAt = new HashMap<>();
    private final Map<String, Long> pointAt = new HashMap<>();
    private final long openedAt = Util.getMillis();
    private final UUID player;
    /** Set when the menu opened on death, ahead of the recap; null for the menu opened in play. */
    private final DeathPerksPhase death;
    /** The layers' fade-in: one at a time on death, all up at once in play. */
    private final MenuReveal reveal;
    /** Space may skip the death build-up: it wasn't held as the menu opened, or has been let go since. */
    private boolean spaceArmed = !com.mojang.blaze3d.platform.InputConstants.isKeyDown(
        Minecraft.getInstance().getWindow().getWindow(), GLFW.GLFW_KEY_SPACE);
    private long frameAt;

    private SkyView view;
    private int fittedWidth = -1, fittedHeight = -1;
    private PerkMenuSnapshot last = PerkMenuSnapshot.EMPTY;
    private Set<String> off;
    private String preview;
    private String glow;
    private String selected;
    private String hovered;
    private String cardFor;
    private int zoomHover = -1;
    private long labelsSettledAt = -1;
    private long cardLeftAt = -1;
    private PerkTree drawn;
    private ClassVisibility vis;
    private boolean dragging;
    private double dragMoved;
    private long lastSkyClickAt;
    /** The class clicked in the Classes list to stay in the bar, as a hover would; null when none. */
    private String selectedClass;
    private String lastStarClick;
    private long lastStarClickAt;
    private String eyeHover;
    private boolean headingHover;
    /** The class titles drawn on the sky last frame, for hovering and clicking them. */
    private List<ClassTitlePainter.Title> titles = List.of();
    /** Every class title and perk name drawn last frame, as {@code {x0, y0, x1, y1}} in GUI units. */
    private volatile List<float[]> drawnLabels = List.of();
    private String titleHover;
    private boolean titleEyeHover;
    private long spentAt;
    private boolean firstSnapshot = true;
    /**
     * The sky alone, for the constellation blocks' patch of sky ({@link #forSky()}): no header, lists,
     * counters, bar, card or tooltips, and no sounds or HUD lines of its own. The real menu, open at the
     * same time, makes those.
     */
    private final boolean skyOnly;

    private PerksScreen(boolean fromApple, DeathPerksPhase death) {
        this(fromApple, death, false);
    }

    private PerksScreen(boolean fromApple, DeathPerksPhase death, boolean skyOnly) {
        super(Component.translatable("gui.dungeontrain.perks.title"));
        this.skyOnly = skyOnly;
        this.death = death;
        Minecraft mc = Minecraft.getInstance();
        this.tree = PerkTreeLoader.get();
        this.fromApple = fromApple;
        this.stars = new StarField(openedAt);
        this.card = new PerkCard(tree, mc.font);
        this.classesList = new ClassesList(tree, mc.font);
        this.counters = new PerkCounters(mc.font);
        this.bar = new PerkDetailsBar(tree, mc.font, card, this::unlockAction, this::activateAction);
        this.player = mc.player != null ? mc.player.getUUID() : new UUID(0, 0);
        // a first-timer (no perk unlocked yet) starts with no class selected, whatever this computer
        // saved for another world
        boolean firstTime = PerkMenuSnapshot.current().unlocks().isEmpty();
        this.off = firstTime ? allClasses() : ClassChoiceStore.load(player).orElseGet(this::allClasses);
        this.drawn = tree;
        this.reveal = death != null ? death.reveal() : MenuReveal.allUp();
        bar.unlockOnly(death != null);
        counters.unlockOnly(death != null);
        // unlock points are spent after death only: in play the menu activates, and shows no unlock points
        bar.activeOnly(death == null);
        counters.activeOnly(death == null);
        card.activeOnly(death == null);
    }

    /** The height the sky gets: the screen, less the details bar when it is on. */
    private int skyH() {
        return skyHeight(height);
    }

    /**
     * The height the sky gets on a {@code height}-tall screen: less the details bar when it is on. The
     * sky copy ({@link #skyOnly}) has no bar but fits the same way, so its stars and names are drawn at
     * the 2D menu's size ({@link SkyViewAccess}).
     */
    static int skyHeight(int height) {
        return DETAILS == DetailsMode.BAR ? height - PerkDetailsBar.HEIGHT : height;
    }

    /**
     * The constellation as the menu draws it, and nothing else of the menu: for drawing into a texture
     * ({@code tributeroom.ScreenToTexture}) hung in the sky by the constellation blocks. Never shown as
     * {@code mc.screen}. Hover it by passing the crosshair's point on the sky as the mouse.
     */
    /**
     * Every star drawn last frame, as {@code {x, y, radius}} in GUI units on this screen: what the
     * constellation patch clears blocks in front of. Empty before the first frame.
     */
    /** Sky copy: every visible star as {@code {x, y, hitRadius, tier}} in GUI units (the Engine is tier 0). */
    public java.util.List<float[]> drawnStars() {
        PerkTree d = drawn;
        ClassVisibility v = vis;
        SkyView sv = view;
        if (d == null || v == null || sv == null) return List.of();
        java.util.List<float[]> out = new java.util.ArrayList<>();
        for (PerkTree.Perk p : d.perks()) {
            if (v.hidden(p)) continue;
            out.add(new float[] {(float) sv.toScreenX(p.x(), width), (float) sv.toScreenY(p.y(), skyH()),
                (float) SkyPalette.hitRadius(p, sv.zoom()), p.isRoot() ? 0 : p.tier()});
        }
        return java.util.List.copyOf(out);
    }

    /** Sky copy: every class title and perk name drawn last frame, as {@code {x0, y0, x1, y1}} in GUI units. */
    public java.util.List<float[]> drawnLabels() {
        return drawnLabels;
    }

    public static PerksScreen forSky() {
        return new PerksScreen(false, null, true);
    }

    private Set<String> allClasses() {
        Set<String> all = new HashSet<>();
        ClassVisibility.liveClasses(tree).forEach(c -> all.add(c.id()));
        return Set.copyOf(all);
    }

    /** Open the menu over the game. {@code fromApple}: an apple was just eaten (header mode). */
    public static void open(boolean fromApple) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return;
        if (mc.screen instanceof PerksScreen) return;
        mc.setScreen(new PerksScreen(fromApple, null));
        mc.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.AMETHYST_BLOCK_CHIME, 0.8F, 0.4F));
    }

    /**
     * Open the menu as the first thing on death, unlocking only; moving on opens {@code next} (the death
     * recap). A life with points in perks opens on the points page first ({@link DeathPerksPhase}).
     */
    public static void openForDeath(Supplier<Screen> next) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) {
            mc.setScreen(next.get());
            return;
        }
        PerkMenuSnapshot atDeath = PerkMenuSnapshot.current();
        games.brennan.dungeontrain.net.DeathStatsPacket stats = games.brennan.dungeontrain.client.DeathStatsCache.get();
        int[] life = stats == null ? null : new int[] {stats.lifeUnlockAdvancements(), stats.lifeUnlockPoints()};
        DeathStory story = DeathStory.of(life, atDeath, mc.options.languageCode);
        games.brennan.dungeontrain.client.SeenOnceMarker storySeen = games.brennan.dungeontrain.client.SeenOnceMarker.deathPerksStory();
        mc.setScreen(new PerksScreen(false, new DeathPerksPhase(atDeath, story, next, Util.getMillis(),
            storySeen.isFirstEver(), storySeen::markSeen)));
        // The tribute room stands behind this menu while it plays, so Next Screen moves straight in.
        games.brennan.dungeontrain.client.tributeroom.TributeTvVisit.prepare();
        mc.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.AMETHYST_BLOCK_CHIME, 0.8F, 0.4F));
    }

    /** A refusal from the server for the open menu, if any. */
    public static void onRefused(String perkId, String reasonKey) {
        if (Minecraft.getInstance().screen instanceof PerksScreen s) s.refused(perkId, reasonKey);
        else {
            games.brennan.dungeontrain.client.constellation.ConstellationSky.onRefused(perkId, reasonKey);
            games.brennan.dungeontrain.client.enginestar.EngineStarInput.onServerRefused(perkId, reasonKey);
        }
    }

    @Override
    protected void init() {
        // A new canvas size (the tribute TV's texture, not the window) gets a fresh fit; a resize of
        // the same canvas keeps the player's pan and zoom, clamped.
        boolean sameCanvas = fittedWidth == width && fittedHeight == skyH();
        view = view == null || !sameCanvas ? SkyView.fit(width, skyH()) : view.clamped(width, skyH());
        fittedWidth = width;
        fittedHeight = skyH();
        bar.invalidate();
    }

    /** Whether this menu opened on a death (unlocking only), not in play. */
    public boolean isDeathMenu() {
        return death != null;
    }

    /**
     * In play the menu pauses like the Esc menu: the train stops while the player looks over their
     * perks. The death menu does not: the run is over, and the death camera and tribute room keep
     * moving behind it.
     */
    @Override
    public boolean isPauseScreen() {
        return death == null;
    }

    @Override
    public void onClose() {
        if (lockedOpen()) return;
        Minecraft mc = Minecraft.getInstance();
        // Not before the menu is finished: a close while it still builds up, or while the points
        // drain, brings the rest of it up instead — the room comes after the perks, never during.
        // Already on the tribute TV: Next Screen pressed on the picture swaps the TV to the recap.
        if (death != null && games.brennan.dungeontrain.client.tributeroom.TributeTvVisit.showRecap(this)) return;
        // On death Next brings the recap up on the window; its Exit or Done moves into the tribute room
        // (standing ready behind it), the TV carrying on with that page. The menu is kept for the TV's ✦.
        if (death != null && mc.player != null && mc.player.isDeadOrDying()) {
            games.brennan.dungeontrain.client.tributeroom.TributeTvVisit.holdPerks(this);
            PerksHud.onMenuClosed();
            mc.setScreen(death.next());
            return;
        }
        // Not before the menu is finished: a close while it still builds up, or while the points
        // drain, brings the rest of it up instead.
        if (death != null && !death.finished(Util.getMillis())) {
            death.advance(Util.getMillis());
            return;
        }
        PerksHud.onMenuClosed();
        if (death != null) mc.setScreen(death.next());
        else super.onClose();
    }

    /** A player's first cosmic apple point: the menu stays open until it goes into a perk ({@link FirstPerkLock}). */
    private boolean lockedOpen() {
        return fromApple && death == null && !skyOnly && spentAt == 0 && FirstPerkLock.holds();
    }

    /** The death menu takes no input while it is still building up. */
    private boolean deathPage() {
        return death != null && !death.menuLive(Util.getMillis());
    }

    /** A click or key while the death menu builds up: everything comes up now (never the first time). */
    private void advanceDeath() {
        if (!death.skippable()) return;
        death.advance(Util.getMillis());
        play(SoundEvents.UI_BUTTON_CLICK.value(), 0.3F, 1.0F);
    }

    /** How far {@code s} has faded in this frame, with the open fade. */
    private double layer(MenuReveal.Stage s, double fade) {
        return reveal.alpha(s, frameAt) * fade;
    }

    /** The mouse is on the Classes heading, and the list is up (on the first death it waits for an unlock). */
    private boolean onHeading(double mx, double my) {
        return reveal.alpha(MenuReveal.Stage.CLASS_LIST, frameAt) > 0.03 && classesList.headingAt(mx, my);
    }

    /** The layer a perk's star, name and lines come in with: points this life, unlocked, or the rest. */
    private MenuReveal.Stage stageOf(PerkTree.Perk p, PerkMenuSnapshot snap) {
        if (death != null && death.carried().points(p.id()) > 0) return MenuReveal.Stage.ACTIVE;
        if (p.isRoot() || snap.isUnlocked(p.id())) return MenuReveal.Stage.UNLOCKED;
        return MenuReveal.Stage.CLASSES;
    }


    // ---- state -----------------------------------------------------------------------------------------

    /**
     * The sky copy's share of a point landing: the star's flash and the menu's chime, only while no
     * screen is open over the world (an open menu chimes for itself).
     */
    private void spentInSky(PerkMenuSnapshot now, long ms) {
        if (Minecraft.getInstance().screen != null) return;
        for (Map.Entry<String, Integer> e : now.active().entrySet()) {
            int before = last.points(e.getKey());
            if (e.getValue() <= before) continue;
            pointAt.put(e.getKey(), ms);
            play(SoundEvents.AMETHYST_BLOCK_CHIME, 0.8F, 1.2F + 0.05F * before);
        }
    }

    // ---- the sky copy, driven from the world (crosshair, clicks, the bar over the hotbar) ----------------

    /** Sky copy: the perk star under the crosshair, or null. Never the Engine. */
    public String hoveredPerk() {
        return skyOnly && hovered != null && !PerkTree.ROOT.equals(hovered) ? hovered : null;
    }

    /**
     * Sky copy: what the crosshair at {@code (mx, my)} is on, from the last frame drawn, with the same
     * precedence {@link #render} hovers by: a class title (and its hide icon) over a star (the Engine
     * included), else empty sky ({@code ""}). Two points on the same thing give equal keys, so the picture
     * redraws early only when the hover would change. Null for the full menu.
     */
    public String skyTargetAt(int mx, int my) {
        if (!skyOnly) return null;
        ClassTitlePainter.Title title = titleAt(mx, my);
        if (title != null) return title.eyeHits(mx, my) ? "t:" + title.cls() + ":eye" : "t:" + title.cls();
        String star = drawn == null ? null : starAt(mx, my);
        return star != null ? "s:" + star : "";
    }

    /** Sky copy: keep the hovered star in the bar, or let go when the crosshair is on empty sky. */
    public void skySelect() {
        if (skyOnly) selected = hoveredPerk();
    }

    /** Sky copy: the star kept in the bar, or null. */
    public String selectedPerk() {
        return skyOnly ? selected : null;
    }

    /** Sky copy: let the kept star go (stepping out of the patch). */
    public void skyDeselect() {
        if (skyOnly) selected = null;
    }

    /**
     * Sky copy: put a point into the hovered star, as the menu's Activate does. Saying why not when it
     * can't take one. False when no star is under the crosshair (the click is the world's).
     */
    public boolean skySpend() {
        String id = hoveredPerk();
        PerkTree.Perk p = id == null ? null : tree.perk(id).orElse(null);
        if (p == null) return false;
        selected = id;
        PerkMenuSnapshot s = last;
        int level = s.unlockLevel(id);
        if (level <= 0) refused(id, "gui.dungeontrain.perks.refused.locked");
        else if (s.points(id) >= level) refused(id, "gui.dungeontrain.perks.refused.full");
        else activateAction(p);
        return true;
    }

    /** Sky copy: the server's refusal, in the bar. */
    public void skyRefused(String perkId, String reasonKey) {
        if (skyOnly) refused(perkId, reasonKey);
    }

    /** Sky copy: is there a star for the bar (hovered or kept)? */
    public boolean skyBarHasPerk() {
        return skyBarPerk() != null;
    }

    private PerkTree.Perk skyBarPerk() {
        if (!skyOnly) return null;
        String id = hoveredPerk() != null ? hoveredPerk() : selected;
        PerkTree.Perk p = id == null ? null : tree.perk(id).orElse(null);
        return p != null && vis != null && vis.hidden(p) ? null : p;
    }

    /**
     * Sky copy: the details bar along the foot of the real screen ({@code w} by {@code h} GUI units),
     * over the hotbar. Its buttons are drawn but cannot be pressed: there is no pointer in the world.
     */
    public void renderSkyBar(GuiGraphics g, int w, int h, double fade, float partialTick) {
        if (!skyOnly || fade <= 0.03) return;
        PerkTree.Perk p = skyBarPerk();
        bar.update(w, h, p, p != null && p.id().equals(selected), null, last);
        bar.render(g, last, fade);
        for (net.minecraft.client.gui.components.Button b : bar.buttons()) b.render(g, -10_000, -10_000, partialTick);
        renderActivePointsChip(g, w, h - PerkDetailsBar.HEIGHT, last.activePoints(), fade);
    }

    private static final int CHIP_H = 18, CHIP_PAD = 6, CHIP_ICON = 12, CHIP_GAP = 4, CHIP_MARGIN = 8;
    private static final int CHIP_BG = 0x1B1F36, CHIP_EDGE = 0xE4B95A;

    /**
     * The cosmic active points to spend, in a tab at the bar's right end (the apple and the count),
     * since the sky has no counters of its own.
     */
    private void renderActivePointsChip(GuiGraphics g, int screenW, int barTop, int points, double fade) {
        int a = (int) Math.round(Math.max(0, Math.min(1, fade)) * 255);
        if (a <= 8) return;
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
        g.renderItem(new net.minecraft.world.item.ItemStack(games.brennan.dungeontrain.registry.ModItems.COSMIC_APPLE.get()), 0, 0);
        g.pose().popPose();
        g.drawString(font, n, x + CHIP_PAD + CHIP_ICON + CHIP_GAP, y + (CHIP_H - 8) / 2 + 1, (a << 24) | 0xFFFFFF, false);
    }

    private PerkMenuSnapshot snapshot() {
        long ms = Util.getMillis();
        PerkMenuSnapshot now = death == null ? PerkMenuSnapshot.current() : death.view(PerkMenuSnapshot.current(), ms);
        if (death != null) death.notePlayed(ms);
        // the drain: a falling chime as each point leaves
        if (!firstSnapshot && death != null && now.ranksBought() < last.ranksBought()) {
            play(SoundEvents.AMETHYST_BLOCK_CHIME, 0.5F, 0.6F + 0.04F * Math.min(now.ranksBought(), 20));
        }
        if (!firstSnapshot && skyOnly) spentInSky(now, ms);
        if (!firstSnapshot && !skyOnly) {
            for (String id : now.unlocked()) {
                int before = last.unlockLevel(id), after = now.unlockLevel(id);
                if (after <= before) continue;
                unlockedAt.put(id, ms);
                reveal.onUnlock(ms);
                play(SoundEvents.PLAYER_LEVELUP, 0.7F, 1.0F);
                tree.perk(id).ifPresent(p -> {
                    PerksHud.show(Component.translatable("gui.dungeontrain.perks.hud_unlocked", card.name(p)), colourOf(id));
                    // the first unlock of a tier 1 perk shows its class (web testAct)
                    if (before == 0 && p.tier() == 1 && p.cls() != null && off.contains(p.cls())) setOff(without(off, p.cls()));
                });
            }
            for (Map.Entry<String, Integer> e : now.active().entrySet()) {
                int before = last.points(e.getKey());
                if (e.getValue() > before) {
                    pointAt.put(e.getKey(), ms);
                    play(SoundEvents.AMETHYST_BLOCK_CHIME, 0.8F, 1.2F + 0.05F * before);
                    tree.perk(e.getKey()).ifPresent(p -> PerksHud.show(
                        Component.translatable("gui.dungeontrain.perks.hud_points", card.name(p), e.getValue()), colourOf(e.getKey())));
                    spentAt = ms;
                    games.brennan.dungeontrain.client.SeenOnceMarker.firstPerkActivation().markSeen();
                }
            }
        }
        if (skyOnly) followMenuChoice(now, ms);
        firstSnapshot = false;
        last = now;
        return now;
    }

    private Map<String, Integer> solidFor;
    private Set<PerkTree.Link> solidLinks = Set.of();

    /**
     * The chords gone solid this life ({@link PerkSolidLinks}), worked out again only when the points change.
     * On death they come from every point held at death, so none switches while the rings drain.
     */
    private Set<PerkTree.Link> solidLinks(PerkMenuSnapshot snap) {
        Map<String, Integer> active = death == null ? snap.active() : death.carried().active();
        if (active != solidFor) {
            solidFor = active;
            solidLinks = PerkSolidLinks.of(tree, active.keySet());
        }
        return solidLinks;
    }

    private long choiceReadAt = Long.MIN_VALUE;

    /**
     * The sky-only copy shows the classes the real menu shows. The menu keeps the player's shown and
     * hidden classes in {@link ClassChoiceStore} (and reveals a class there when its first tier 1 perk is
     * unlocked); read it about once a second. With nothing saved yet (the menu never opened), show the
     * classes that have an unlocked tier 1 perk, as the menu would on first opening.
     */
    private void followMenuChoice(PerkMenuSnapshot now, long ms) {
        if (ms - choiceReadAt < 1000) return;
        choiceReadAt = ms;
        off = ClassChoiceStore.load(player).orElseGet(() -> {
            Set<String> hidden = new HashSet<>(allClasses());
            for (PerkTree.Perk p : tree.perks()) {
                if (p.tier() == 1 && p.cls() != null && now.isUnlocked(p.id())) hidden.remove(p.cls());
            }
            return Set.copyOf(hidden);
        });
    }

    private static Set<String> without(Set<String> set, String id) {
        Set<String> next = new HashSet<>(set);
        next.remove(id);
        return Set.copyOf(next);
    }

    private static Set<String> with(Set<String> set, String id) {
        Set<String> next = new HashSet<>(set);
        next.add(id);
        return Set.copyOf(next);
    }

    private void setOff(Set<String> next) {
        off = next;
        ClassChoiceStore.save(player, off);
    }

    private int colourOf(String id) {
        return tree.perk(id).map(p -> SkyPalette.classColour(tree, p)).orElse(SkyPalette.GOLD);
    }

    private void play(SoundEvent sound, float volume, float pitch) {
        Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(sound, pitch, volume));
    }

    private void refused(String perkId, String reasonKey) {
        long now = Util.getMillis();
        card.refused(perkId, reasonKey, now);
        bar.refused(perkId, reasonKey, now);
        if (reasonKey.endsWith(".no_active")) counters.shake(PerkCounters.Kind.ACTIVE, now);
        else if (reasonKey.endsWith(".points") || reasonKey.endsWith(".gate") || reasonKey.endsWith(".gate_short")) {
            counters.shake(PerkCounters.Kind.UNLOCK, now);
        }
        // a shut path: the stars it still needs flash, the way back goes red, and a "no"
        if (PathDenial.isPathKey(reasonKey)) PathDenial.deny(tree, last, perkId, PathDenial.isActiveKey(reasonKey), now);
        else play(SoundEvents.UI_BUTTON_CLICK.value(), 0.5F, 0.6F);
    }

    /**
     * A click on a star in the card modes (web {@code testClick}): on death, unlock it (again, once full);
     * in play, add a point while it holds fewer than its unlock level. Short of points, the matching
     * counter shakes and nothing is sent.
     */
    private void act(PerkTree.Perk p) {
        if (p.isRoot()) return;
        if (death != null) {
            unlockAction(p);
            return;
        }
        activateAction(p);
    }

    /** Unlock {@code p} (first time, or again for room for one more point). */
    private void unlockAction(PerkTree.Perk p) {
        if (p.isRoot() || death == null) return;
        PerkMenuSnapshot s = last;
        long now = Util.getMillis();
        PerkRegistry.bootstrap();
        if (!PerkRegistry.isBuilt(p.id())) {
            refused(p.id(), "gui.dungeontrain.perks.refused.not_built");
            return;
        }
        int level = s.unlockLevel(p.id());
        if (!tree.reachableNow(p.id(), s::isUnlocked)) {
            refused(p.id(), "gui.dungeontrain.perks.card.needs_path");
            return;
        }
        if (!PerkUnlocks.allowed(level + 1, s.unlockSpent(tree))) {
            refused(p.id(), "gui.dungeontrain.perks.refused.gate_short");
            return;
        }
        if (s.unlockPoints() < p.unlockCost()) {
            refused(p.id(), "gui.dungeontrain.perks.refused.points");
            return;
        }
        DungeonTrainNet.sendToServer(new PerkUnlockPacket(p.id()));
    }

    /** Put one point into {@code p}. */
    private void activateAction(PerkTree.Perk p) {
        if (p.isRoot() || death != null) return;
        PerkMenuSnapshot s = last;
        int level = s.unlockLevel(p.id());
        if (level <= 0 || s.points(p.id()) >= level) return;
        if (!tree.activeReachable(p.id(), other -> s.points(other) > 0)) {
            refused(p.id(), "gui.dungeontrain.perks.card.needs_active_path");
            return;
        }
        if (!s.canAffordRank()) {
            refused(p.id(), "gui.dungeontrain.perks.refused.no_active");
            return;
        }
        DungeonTrainNet.sendToServer(new PerkSpendPacket(p.id()));
    }

    // ---- render ----------------------------------------------------------------------------------------

    @Override
    public void render(GuiGraphics g, int rawX, int rawY, float partialTick) {
        // over the Unlock tab or the Next taking its place, nothing behind it is hovered: the sky, titles,
        // names and lists see no mouse
        boolean onTab = !skyOnly && (bar.tabContains(rawX, rawY) || (nextCentred(last) && overNext(rawX, rawY)));
        int mouseX = onTab ? -10_000 : rawX, mouseY = onTab ? -10_000 : rawY;
        frameAt = Util.getMillis();
        PerkMenuSnapshot snap = snapshot();
        long now = frameAt;
        double fade = Math.min(1.0, (now - openedAt) / (double) FADE_MS);
        java.util.function.ToDoubleFunction<PerkTree.Perk> perkFade = p -> layer(stageOf(p, snap), fade);

        classesList.reveal(snap.unlocks());
        int cardRight = classesList.layout(width);
        int countersTop = counters.layout(width, skyH(), snap.unlockPoints(), snap.activePoints());
        String listHover = skyOnly ? null : classesList.classAt(mouseX, mouseY);
        eyeHover = skyOnly ? null : classesList.eyeAt(mouseX, mouseY, off);
        headingHover = !skyOnly && onHeading(mouseX, mouseY);
        ClassTitlePainter.Title onTitle = titleAt(mouseX, mouseY);
        titleHover = onTitle == null ? null : onTitle.cls();
        titleEyeHover = onTitle != null && onTitle.eyeHits(mouseX, mouseY) && !off.contains(onTitle.cls());
        if (selectedClass != null && off.contains(selectedClass)) selectedClass = null;
        zoomHover = zoomControl.at(mouseX, mouseY);
        String classHover = listHover != null ? listHover : titleHover;
        // The sky copy hovers but never previews: a preview swings the stars and labels to a new
        // layout, which slides the title out from under a crosshair that cannot follow it, ends the
        // hover, swings back, and so on. Labels there stay put whatever is hovered.
        preview = !skyOnly && classHover != null && off.contains(classHover) ? classHover : null;

        // held unlock points only open up the sky on death, where they can be spent
        // in play the menu only activates, so a perk not yet unlocked stays off the sky
        ClassVisibility rules = new ClassVisibility(tree, off, preview, snap.unlocks(), snap.active(), death != null ? snap.unlockPoints() : 0);
        vis = (death == null ? rules.activating() : rules).showing(PathDenial.pathNow(now));
        drawn = tree.withPositions(layout.positions(tree, vis, now));
        boolean overChrome = !skyOnly && (card.contains(mouseX, mouseY) || bar.tabContains(mouseX, mouseY)
            || classesList.rowHover(mouseX, mouseY) != null || headingHover);
        hovered = overChrome || titleHover != null ? null : starAt(mouseX, mouseY);
        if (hovered != null && !PerkTree.ROOT.equals(hovered)) reveal.onHover(now); // a perk, not the Engine
        // a hovered class (in the list or its title) shows, else a hovered star, else the class clicked to stay
        String classShown = classHover != null ? classHover : hovered == null ? selectedClass : null;
        glow = classShown;
        if (skyOnly) { /* no bar or card */ }
        else if (DETAILS == DetailsMode.BAR) updateBar(snap, deathPage() ? null : classShown);
        else updateCard(snap, now, mouseX, mouseY, cardRight, countersTop);

        g.fill(0, 0, width, height, SkyPalette.BG);
        double gx = view.toScreenX(PerkTree.CENTRE, width), gy = view.toScreenY(PerkTree.CENTRE, skyH());
        // the web's soft centre glow (radial, gold, fading out by a third of the sky)
        double skyFade = layer(MenuReveal.Stage.STARS, fade);
        SkyDraw.glow(g, gx, gy, 256 * view.zoom(), SkyDraw.withAlpha(SkyPalette.GOLD, 0.07 * skyFade));
        stars.render(g, view, width, skyH(), now, skyFade);
        LinkPainter.render(g, drawn, snap, solidLinks(snap), vis, view, width, skyH(), perkFade);
        // perk names take their spots first; the class titles then move around them
        boolean spendable = fromApple && snap.canAffordRank() && spentAt == 0;
        Map<String, int[]> names = layoutNames(List.of());
        // titles keep clear of every class's names as if all were shown, so they stay put when one is
        List<NameLayout.Box> nameBoxes = SkyNames.allClassNameBoxes(sky());
        // labels hide while stars swing to a new layout, then fade in once they settle
        if (layout.moving()) labelsSettledAt = -1;
        else if (labelsSettledAt < 0) labelsSettledAt = now;
        double labelFade = labelsSettledAt < 0 ? 0 : Math.min(1.0, (now - labelsSettledAt) / (double) LABEL_FADE_MS) * fade;
        boolean labels = labelFade > 0.03; // Minecraft draws near-zero alpha text fully opaque, so skip it
        if (!labels) titles = List.of();
        double titleFade = labelFade * reveal.alpha(MenuReveal.Stage.CLASSES, now);
        if (labels && titleFade > 0.03) {
            titles = ClassTitlePainter.render(g, font, drawn, vis, glow, view, width, skyH(), titleFade, nameBoxes,
                titleHover, titleEyeHover);
        } else {
            titles = List.of();
        }
        if (labels) SkyNames.renderLeaders(g, sky(), names, labelFade * reveal.alpha(MenuReveal.Stage.UNLOCKED, now));

        double lowestStar = Double.NEGATIVE_INFINITY;
        SkyDraw.beginBatch(); // every star in one draw: StarPainter.render draws only SkyDraw shapes
        try {
            for (PerkTree.Perk p : drawn.perks()) {
                if (vis.hidden(p)) continue;
                lowestStar = Math.max(lowestStar, view.toScreenY(p.y(), skyH()) + SkyPalette.hitRadius(p, view.zoom()));
                double starFade = perkFade.applyAsDouble(p);
                if (starFade <= 0) continue;
                boolean sel = p.id().equals(selected), hov = p.id().equals(hovered) || p.id().equals(cardFor);
                boolean glows = glow != null && glow.equals(p.cls());
                StarPainter.render(g, font, drawn, p, snap, view, width, skyH(),
                    new StarPainter.Look(hov, sel, names.get(p.id()), spendable, vis.ghost(p), glows, death != null),
                    unlockedAt, pointAt, now, starFade);
            }
        } finally {
            SkyDraw.endBatch();
        }
        // names after every star, so no dot covers a label
        List<float[]> labelBoxes = new java.util.ArrayList<>();
        for (ClassTitlePainter.Title t : titles) {
            NameLayout.Box b = t.box();
            labelBoxes.add(new float[] {(float) b.x0(), (float) b.y0(), (float) b.x1(), (float) b.y1()});
        }
        for (PerkTree.Perk p : labels ? drawn.perks() : List.<PerkTree.Perk>of()) {
            int[] at = names.get(p.id());
            if (at == null || vis.hidden(p)) continue;
            double nameFade = labelFade * reveal.alpha(stageOf(p, snap), now);
            if (nameFade <= 0.03) continue;
            StarPainter.renderName(g, font, drawn, p, snap, at, glow != null && glow.equals(p.cls()), vis.ghost(p), nameFade);
            labelBoxes.add(new float[] {at[0], at[1],
                at[0] + (float) Math.ceil(font.width(PerkNames.perk(p)) * SkyPalette.NAME_SCALE),
                at[1] + (float) Math.ceil(font.lineHeight * SkyPalette.NAME_SCALE)});
        }
        drawnLabels = List.copyOf(labelBoxes);

        if (skyOnly) {
            g.flush();
            return;
        }
        if (skyFade > 0.03) renderHeader(g, snap, now, skyFade, layer(MenuReveal.Stage.POINTS, fade), mouseX, mouseY);
        // only a class clicked to stay gets the pill; a hovered title or perk, or the kept perk, outlines its class
        String keptPerkClass = selected == null ? null : tree.perk(selected).map(PerkTree.Perk::cls).orElse(null);
        String hoverMarked = titleHover != null ? titleHover
            : hovered != null ? tree.perk(hovered).map(PerkTree.Perk::cls).orElse(null) : keptPerkClass;
        double listFade = layer(MenuReveal.Stage.CLASS_LIST, fade), pointsFade = layer(MenuReveal.Stage.POINTS, fade);
        if (listFade > 0.03) {
            classesList.render(g, snap, off, listHover, selectedClass, hoverMarked,
                classesList.rowHover(mouseX, mouseY), selectedClass, eyeHover, headingHover, listFade);
        }
        if (pointsFade > 0.03) counters.render(g, snap.unlockPoints(), snap.activePoints(), now, pointsFade);
        g.flush(); // titles and names are batched: push them out so the card paints over them
        if (DETAILS == DetailsMode.BAR) {
            bar.mouse(rawX, rawY);
            double barFade = layer(MenuReveal.Stage.BAR, fade);
            if (barFade > 0.03) bar.render(g, snap, barFade);
            if (nextCentred(snap)) {
                PointsCarriedPanel.nextButton(g, font, Component.translatable("gui.dungeontrain.perks.death.next"),
                    nextX(snap), nextY(snap), NEXT_W, NEXT_H, overNext(rawX, rawY), barFade);
            }
            renderStoryLine(g, now, fade, gx, lowestStar);
        }
        else card.render(g, now);
        g.flush();
        super.render(g, rawX, rawY, partialTick);
        HoverBox.flush(g);

        if (deathPage()) return;
        if (zoomHover >= 0) g.renderTooltip(font, zoomControl.tooltip(zoomHover), mouseX, mouseY);
        if (eyeHover != null || titleEyeHover) g.renderTooltip(font, ClassesList.hideTooltip(), mouseX, mouseY);
        if (headingHover) g.renderTooltip(font, classesList.headingTooltip(off), classesList.headingTooltipX(), mouseY);
        PerkCounters.Kind counter = counters.at(mouseX, mouseY);
        if (counter != null) g.renderComponentTooltip(font, PerkCounters.tooltip(counter), mouseX, mouseY);
    }

    /**
     * The bar shows the hovered star, else the one clicked to stay. Its buttons act only on the one
     * clicked to stay: a hovered star is shown, never bought.
     */
    private void updateBar(PerkMenuSnapshot snap, String hoveredClass) {
        String id = hovered != null ? hovered : selected;
        PerkTree.Perk p = id == null ? null : tree.perk(id).orElse(null);
        if (p != null && vis.hidden(p)) p = null;
        // not in yet (the death menu's build-up): no perk, so no buttons to click unseen
        if (reveal.alpha(MenuReveal.Stage.BAR, frameAt) <= 0) {
            p = null;
            hoveredClass = null;
        }
        List<net.minecraft.client.gui.components.Button> before = bar.buttons();
        bar.noUnlock(nextCentred(snap));
        if (bar.update(width, height, hoveredClass == null ? p : null, p != null && p.id().equals(selected), hoveredClass, snap)) {
            before.forEach(this::removeWidget);
            bar.buttons().forEach(this::addRenderableWidget);
        }
    }

    /**
     * The card follows the hovered star and stays while the mouse is on the star or the card, closing
     * {@link #CARD_LINGER_MS} after it leaves both (web {@code hoverShow}/{@code hoverHide}). With no hover
     * it shows the keyboard selection.
     */
    private void updateCard(PerkMenuSnapshot snap, long now, int mx, int my, int right, int bottom) {
        if (hovered != null) {
            cardFor = hovered;
            cardLeftAt = -1;
        } else if (DETAILS == DetailsMode.CARD_STRICT) {
            cardFor = null; // option 1: the card closes the moment the mouse leaves the star
        } else if (cardFor != null && card.contains(mx, my)) {
            cardLeftAt = -1;
        } else if (cardFor != null && !cardFor.equals(selected)) {
            if (cardLeftAt < 0) cardLeftAt = now;
            if (now - cardLeftAt > CARD_LINGER_MS) cardFor = null;
        }
        String id = cardFor != null ? cardFor : selected;
        PerkTree.Perk p = id == null ? null : tree.perk(id).orElse(null);
        if (p == null || vis.hidden(p)) {
            card.close();
            return;
        }
        card.open(p, drawn, snap, view, width, skyH(), right, bottom);
    }

    /** Gap between the lowest star and a story line under it. */
    private static final int STORY_GAP = 10;

    /**
     * The death menu's story line. The lines that tell what is coming in sit just under the lowest
     * star drawn ({@code lowestStar}, centred on the sky's middle {@code cx}); "select a perk" sits
     * where the details bar comes in once a perk is hovered.
     */
    private void renderStoryLine(GuiGraphics g, long now, double fade, double cx, double lowestStar) {
        if (death == null) return;
        int beat = reveal.lineAt(now);
        Component line = death.story().line(beat);
        double alpha = reveal.lineAlpha(now) * fade;
        if (line == null || alpha <= 0.03) return;
        int top = height - PerkDetailsBar.HEIGHT;
        int lines = font.split(line, width - 40).size();
        int block = lines * (font.lineHeight + 2);
        int y = top + (PerkDetailsBar.HEIGHT - block) / 2 + 1;
        int x = width / 2;
        if (beat != MenuReveal.BEAT_SELECT && lowestStar > Double.NEGATIVE_INFINITY) {
            y = Math.min((int) Math.round(lowestStar) + STORY_GAP, top - block - 4);
            x = (int) Math.round(cx);
        }
        games.brennan.dungeontrain.client.LoadingScreenTheme.drawTip(g, font, line, x, y, width - 40, (float) alpha);
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        // the sky is the background
    }

    private void renderHeader(GuiGraphics g, PerkMenuSnapshot snap, long now, double fade, double nextFade, int mouseX, int mouseY) {
        int alpha = (int) (fade * 255) << 24;
        int x = 8, y = (SkyView.HEADER - font.lineHeight) / 2 + 1;
        g.drawString(font, title, x, y, (SkyPalette.GOLD & 0xFFFFFF) | alpha, true);
        x = zoomControl.layout(x + font.width(title) + 8, SkyView.HEADER / 2, closestZoom() ? 3 : 2) + 12;
        zoomControl.render(g, view.step(width, skyH(), closestZoom()), zoomHover, fade);
        if (fromApple && snap.canAffordRank() && spentAt == 0) {
            boolean none = snap.unlocked().isEmpty();
            Component line = none ? Component.translatable("gui.dungeontrain.perks.unlock_first")
                : Component.translatable("gui.dungeontrain.perks.point_to_spend", snap.activePoints());
            double pulse = 0.75 + 0.25 * Math.sin(now / 600.0);
            g.drawString(font, line, x, y, (SkyPalette.GOLD & 0xFFFFFF) | ((int) (pulse * fade * 255) << 24), true);
        }
        if (death != null) {
            g.drawString(font, Component.translatable("gui.dungeontrain.perks.death.unlock_hint"), x, y,
                (SkyPalette.GOLD & 0xFFFFFF) | alpha, true);
            if (nextFade > 0.03 && !nextCentred(snap)) {
                PointsCarriedPanel.nextButton(g, font, Component.translatable("gui.dungeontrain.perks.death.skip"),
                    nextX(snap), nextY(snap), NEXT_W, NEXT_H, overNext(mouseX, mouseY), nextFade);
            }
            return;
        }
        if (lockedOpen()) return;
        g.drawString(font, "x", width - 8 - font.width("x"), y, (SkyPalette.MUTED & 0xFFFFFF) | alpha, false);
    }

    private static final int NEXT_W = 80, NEXT_H = 18, NEXT_Y = 3;

    /** Every point spent, at least one of them in this menu: Next stands on the bar where the Unlock tab was. */
    private boolean nextCentred(PerkMenuSnapshot s) {
        return death != null && s.unlockPoints() <= 0 && death.spentHere(s);
    }

    /**
     * Opened by eating a cosmic apple, and its last point is spent, at least one of them in this opening:
     * no rank is affordable any more. Opened from P, the pause menu or the advancements screen never
     * counts, nor does opening with nothing to spend, so the sky can be browsed.
     */
    private boolean allSpent() {
        return fromApple && death == null && spentAt != 0 && !last.canAffordRank();
    }

    /** The death menu's way on: Skip in the header's top right, until {@link #nextCentred}. */
    private int nextX(PerkMenuSnapshot s) {
        return nextCentred(s) ? width / 2 - NEXT_W / 2 : width - 8 - NEXT_W;
    }

    private int nextY(PerkMenuSnapshot s) {
        return nextCentred(s) ? height - PerkDetailsBar.HEIGHT - NEXT_H : NEXT_Y;
    }

    /** Over the death menu's Skip or Next button. */
    private boolean overNext(double mx, double my) {
        if (death == null) return false;
        int x = nextX(last), y = nextY(last);
        return mx >= x && mx < x + NEXT_W && my >= y && my < y + NEXT_H;
    }

    private SkyNames.Sky sky() {
        return new SkyNames.Sky(font, tree, drawn, vis, view, width, skyH());
    }

    private Map<String, int[]> layoutNames(List<NameLayout.Box> titles) {
        ToIntFunction<PerkTree.Perk> rank = p -> {
            if (p.id().equals(selected)) return 0;
            if (p.id().equals(hovered) || p.id().equals(cardFor)) return 1;
            if (glow != null && glow.equals(p.cls())) return 2;
            if (last.unlockLevel(p.id()) > 0) return 3;
            return 4;
        };
        // fully zoomed out: no names by default, only the hovered or kept star and a hovered class
        boolean zoomedOut = view.step(width, skyH(), closestZoom()) == 0;
        return SkyNames.layoutNames(sky(), glow, zoomedOut, rank, titles);
    }

    private boolean linked(String a, String b) {
        for (PerkTree.Link l : tree.linksOf(a)) if (l.other(a).equals(b)) return true;
        return false;
    }

    /** The drawn, visible star under the mouse, or null. */
    private String starAt(double mx, double my) {
        if (my < SkyView.HEADER || my >= skyH() || vis == null) return null;
        String best = null;
        double bestD = Double.MAX_VALUE;
        for (PerkTree.Perk p : drawn.perks()) {
            if (vis.hidden(p)) continue;
            double dx = view.toScreenX(p.x(), width) - mx, dy = view.toScreenY(p.y(), skyH()) - my;
            double d = Math.hypot(dx, dy);
            if (d <= SkyPalette.hitRadius(p, view.zoom()) && d < bestD) {
                best = p.id();
                bestD = d;
            }
        }
        return best;
    }

    // ---- input -----------------------------------------------------------------------------------------

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (deathPage()) {
            if (games.brennan.dungeontrain.client.RefocusClickGuard.swallow()) return true;
            advanceDeath();
            return true;
        }
        // an apple's menu with nothing left to spend: any click closes it
        if (!skyOnly && allSpent()) {
            play(SoundEvents.UI_BUTTON_CLICK.value(), 0.3F, 1.0F);
            onClose();
            return true;
        }
        if (super.mouseClicked(mx, my, button)) return true;
        // a greyed Unlock or Activate whose path is shut: show what it needs on the stars
        PerkDetailsBar.ShutPath shut = DETAILS == DetailsMode.BAR && button == 0 ? bar.shutPathAt(mx, my, last) : null;
        if (shut != null) {
            if (shut.activate()) activateAction(shut.perk());
            else unlockAction(shut.perk());
            return true;
        }
        if (bar.tabContains(mx, my)) return true; // a greyed or outlined tab: nothing behind it takes the click
        if (button == 0 && overNext(mx, my)) {
            play(SoundEvents.UI_BUTTON_CLICK.value(), 0.3F, 1.0F);
            onClose();
            return true;
        }
        if (button == 0 && death == null && mx >= width - 8 - CLOSE_W && my < SkyView.HEADER) {
            onClose();
            return true;
        }
        int step = zoomControl.at(mx, my);
        if (button == 0 && step >= 0) {
            view = view.atStep(step, width, skyH(), closestZoom());
            play(SoundEvents.UI_BUTTON_CLICK.value(), 0.3F, 1.0F);
            return true;
        }
        if (DETAILS == DetailsMode.BAR && bar.contains(mx, my)) return true;
        if (card.contains(mx, my) || classesList.rowHover(mx, my) != null || classesList.headingAt(mx, my) || titleAt(mx, my) != null
            || counters.at(mx, my) != null) return true;
        if (button == 0 || button == 2) {
            dragging = true;
            dragMoved = 0;
        }
        return true;
    }

    @Override
    public boolean mouseReleased(double mx, double my, int button) {
        if (deathPage()) return true;
        if (super.mouseReleased(mx, my, button)) return true;
        if (bar.tabContains(mx, my)) { // never a star behind the Unlock tab
            dragging = false;
            return true;
        }
        boolean wasDrag = dragging && dragMoved > 3;
        dragging = false;
        // right-click a star: unlock it (again, once full), on death only
        if (button == 1 && !(DETAILS == DetailsMode.BAR && bar.contains(mx, my))) {
            String id = starAt(mx, my);
            if (id != null) tree.perk(id).ifPresent(this::unlockAction);
            return true;
        }
        if (button != 0 || wasDrag || my < SkyView.HEADER) return true;
        // the heading: show every class, or hide them all once none is hidden
        if (onHeading(mx, my)) {
            setOff(ClassVisibility.toggleAll(off, classesList.ids()));
            if (selectedClass != null && off.contains(selectedClass)) selectedClass = null;
            play(SoundEvents.UI_BUTTON_CLICK.value(), 0.3F, 1.0F);
            return true;
        }
        ClassTitlePainter.Title title = titleAt(mx, my);
        String eye = classesList.eyeAt(mx, my, off);
        if (eye == null && title != null && title.eyeHits(mx, my) && !off.contains(title.cls())) eye = title.cls();
        if (eye != null) {
            setOff(with(off, eye));
            if (eye.equals(selectedClass)) selectedClass = null;
            play(SoundEvents.UI_BUTTON_CLICK.value(), 0.3F, 1.0F);
            return true;
        }
        // a hidden class: show it; a shown one: keep it in the bar (click again to let go)
        String cls = classesList.classAt(mx, my);
        if (cls == null && title != null) cls = title.cls();
        if (cls != null) {
            if (off.contains(cls)) setOff(without(off, cls));
            selectedClass = cls.equals(selectedClass) && !off.contains(cls) ? null : cls;
            selected = null;
            play(SoundEvents.UI_BUTTON_CLICK.value(), 0.3F, 1.0F);
            return true;
        }
        if (DETAILS == DetailsMode.BAR && bar.contains(mx, my)) {
            bar.click(mx, my);
            return true;
        }
        if (counters.at(mx, my) == PerkCounters.Kind.UNLOCK) {
            openAdvancements();
            return true;
        }
        if (card.contains(mx, my) || counters.at(mx, my) != null) return true;
        String id = starAt(mx, my);
        long now = Util.getMillis();
        if (id != null) {
            selected = id;
            selectedClass = null;
            boolean twice = id.equals(lastStarClick) && now - lastStarClickAt < DOUBLE_CLICK_MS;
            lastStarClick = twice ? null : id;
            lastStarClickAt = now;
            // the bar: a click keeps the star in it, a double click puts a point in it; the cards: a click acts
            if (DETAILS != DetailsMode.BAR) tree.perk(id).ifPresent(this::act);
            else if (twice) tree.perk(id).ifPresent(this::activateAction);
            else play(SoundEvents.UI_BUTTON_CLICK.value(), 0.3F, 1.0F);
        } else {
            if (now - lastSkyClickAt < DOUBLE_CLICK_MS) view = SkyView.fit(width, skyH());
            lastSkyClickAt = now;
            selected = null;
            selectedClass = null;
        }
        return true;
    }

    /** The third, closest zoom step is offered only at a GUI scale of {@value #CLOSEST_ZOOM_MAX_GUI_SCALE} or less. */
    private static boolean closestZoom() {
        return Minecraft.getInstance().getWindow().getGuiScale() <= CLOSEST_ZOOM_MAX_GUI_SCALE;
    }

    /** The class title (or its hide icon) under the mouse, from the last frame drawn; null when none. */
    private ClassTitlePainter.Title titleAt(double mx, double my) {
        for (ClassTitlePainter.Title t : titles) {
            if (t.hits(mx, my) || t.cls().equals(titleHover) && t.eyeHits(mx, my)) return t;
        }
        return null;
    }

    /** The Advancement Points counter opens the advancements screen; closing it comes back here. */
    private void openAdvancements() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return;
        play(SoundEvents.UI_BUTTON_CLICK.value(), 0.3F, 1.0F);
        mc.setScreen(new net.minecraft.client.gui.screens.advancements.AdvancementsScreen(mc.player.connection.getAdvancements(), this));
    }

    @Override
    public boolean mouseDragged(double mx, double my, int button, double dx, double dy) {
        if (!dragging || deathPage()) return super.mouseDragged(mx, my, button, dx, dy);
        dragMoved += Math.abs(dx) + Math.abs(dy);
        view = view.panned(dx, dy, width, skyH());
        return true;
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double scrollX, double scrollY) {
        if (scrollY == 0) return false;
        // zoom around the mouse only while it is over the drawn stars; elsewhere (or on the bar) the
        // view keeps its centre
        double ax = width / 2.0, ay = SkyView.HEADER + (skyH() - SkyView.HEADER) / 2.0;
        if (overStars(mx, my)) { ax = mx; ay = my; }
        view = view.zoomedAt(scrollY > 0 ? SkyView.ZOOM_STEP : 1 / SkyView.ZOOM_STEP, ax, ay, width, skyH(), closestZoom());
        return true;
    }

    /** Inside the screen box around the drawn, visible stars (a star's hit radius of margin), above the bar. */
    private boolean overStars(double mx, double my) {
        if (vis == null || my >= skyH() || my < SkyView.HEADER) return false;
        double minX = Double.MAX_VALUE, minY = Double.MAX_VALUE, maxX = -Double.MAX_VALUE, maxY = -Double.MAX_VALUE;
        for (PerkTree.Perk p : drawn.perks()) {
            if (vis.hidden(p)) continue;
            double x = view.toScreenX(p.x(), width), y = view.toScreenY(p.y(), skyH()), r = SkyPalette.hitRadius(p, view.zoom());
            minX = Math.min(minX, x - r); maxX = Math.max(maxX, x + r);
            minY = Math.min(minY, y - r); maxY = Math.max(maxY, y + r);
        }
        return mx >= minX && mx <= maxX && my >= minY && my <= maxY;
    }

    @Override
    public boolean keyReleased(int keyCode, int scanCode, int modifiers) {
        if (keyCode == GLFW.GLFW_KEY_SPACE) spaceArmed = true;
        return super.keyReleased(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        // Lifted off the tribute TV: Esc puts the menu back on it rather than closing it.
        if (keyCode == GLFW.GLFW_KEY_ESCAPE
            && games.brennan.dungeontrain.client.tributeroom.TributeTvVisit.leaveZoom(this)) return true;
        if (deathPage()) {
            // Space too, but only a fresh press: it is the jump key, and may still be held (repeating)
            // from the death scene
            boolean space = keyCode == GLFW.GLFW_KEY_SPACE && spaceArmed;
            if (space || keyCode == GLFW.GLFW_KEY_ESCAPE || keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER) advanceDeath();
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_ESCAPE && bar.closePane()) return true;
        if (PerksHotkeyClient.key().matches(keyCode, scanCode) || keyCode == GLFW.GLFW_KEY_ESCAPE) {
            onClose();
            return true;
        }
        switch (keyCode) {
            case GLFW.GLFW_KEY_UP, GLFW.GLFW_KEY_DOWN, GLFW.GLFW_KEY_LEFT, GLFW.GLFW_KEY_RIGHT -> {
                arrow(keyCode);
                return true;
            }
            case GLFW.GLFW_KEY_TAB -> {
                hopClass((modifiers & GLFW.GLFW_MOD_SHIFT) != 0 ? -1 : 1);
                return true;
            }
            case GLFW.GLFW_KEY_HOME -> {
                view = SkyView.fit(width, skyH());
                selected = PerkTree.ROOT;
                cardFor = null;
                return true;
            }
            case GLFW.GLFW_KEY_ENTER, GLFW.GLFW_KEY_KP_ENTER, GLFW.GLFW_KEY_SPACE -> {
                if (selected != null) tree.perk(selected).ifPresent(this::act);
                return true;
            }
            case GLFW.GLFW_KEY_BACKSPACE -> {
                selected = null;
                cardFor = null;
                return true;
            }
            case GLFW.GLFW_KEY_EQUAL, GLFW.GLFW_KEY_KP_ADD -> { zoomKey(SkyView.ZOOM_STEP); return true; }
            case GLFW.GLFW_KEY_MINUS, GLFW.GLFW_KEY_KP_SUBTRACT -> { zoomKey(1 / SkyView.ZOOM_STEP); return true; }
            default -> { }
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    private PerkTree.Perk drawnPerk(String id) {
        return drawn.perk(id).orElse(drawn.root());
    }

    private void zoomKey(double factor) {
        PerkTree.Perk p = drawnPerk(selected == null ? PerkTree.ROOT : selected);
        view = view.zoomedAt(factor, view.toScreenX(p.x(), width), view.toScreenY(p.y(), skyH()), width, skyH(), closestZoom());
    }

    private void arrow(int keyCode) {
        double ax = keyCode == GLFW.GLFW_KEY_RIGHT ? 1 : keyCode == GLFW.GLFW_KEY_LEFT ? -1 : 0;
        double ay = keyCode == GLFW.GLFW_KEY_DOWN ? 1 : keyCode == GLFW.GLFW_KEY_UP ? -1 : 0;
        if (selected == null) {
            view = view.panned(-ax * 40, -ay * 40, width, skyH());
            return;
        }
        PerkTree.Perk from = drawn.perk(selected).orElse(null);
        if (from == null) return;
        String best = SkyNav.pick(drawn, vis, from, ax, ay, true);
        if (best == null) best = SkyNav.pick(drawn, vis, from, ax, ay, false);
        if (best != null) {
            selected = best;
            cardFor = null;
            PerkTree.Perk p = drawnPerk(best);
            if (!onScreen(p)) view = view.centredOn(p.x(), p.y(), width, skyH());
        }
    }

    /** Tab: the next class on the circle (shown classes, or hidden ones with a drawn perk). */
    private void hopClass(int dir) {
        PerkTree.Perk p = SkyNav.hopTarget(tree, drawn, vis, selected, dir);
        if (p == null) return;
        selected = p.id();
        cardFor = null;
        view = view.centredOn(p.x(), p.y(), width, skyH());
    }

    private boolean onScreen(PerkTree.Perk p) {
        double sx = view.toScreenX(p.x(), width), sy = view.toScreenY(p.y(), skyH());
        return sx > 20 && sx < width - 20 && sy > SkyView.HEADER + 20 && sy < skyH() - 20;
    }

    @Override
    public boolean shouldCloseOnEsc() {
        return true;
    }
}
