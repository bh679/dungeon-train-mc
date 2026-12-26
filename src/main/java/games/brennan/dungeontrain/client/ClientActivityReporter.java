package games.brennan.dungeontrain.client;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.client.menu.editorscreen.ReviewScreen;
import games.brennan.dungeontrain.mixin.client.BookViewScreenAccessor;
import games.brennan.dungeontrain.net.BurritoScreenTimePacket;
import games.brennan.dungeontrain.client.menu.CommandMenuGuiScreen;
import games.brennan.dungeontrain.client.menu.CommandMenuState;
import games.brennan.dungeontrain.client.menu.editorscreen.EditorGuiScreen;
import games.brennan.dungeontrain.net.ClientInputPacket;
import games.brennan.dungeontrain.net.EditorMenuOpenPacket;
import games.brennan.dungeontrain.net.DungeonTrainNet;
import games.brennan.dungeontrain.net.PlayerPausedPacket;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.BookViewScreen;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;

import javax.annotation.Nullable;
import java.util.HashSet;
import java.util.Set;

/**
 * Reports the activity the server cannot see, for
 * {@link games.brennan.dungeontrain.event.PlayerActivityTracker}: the pause screen opening and
 * closing, and — the reason this class is more than a pause reporter — <b>anything the player does
 * while a screen is open</b>.
 *
 * <p>With a screen up (inventory, a container, a DT menu) the camera does not turn, so the player's
 * server-side yaw and pitch sit perfectly still no matter how much the mouse moves. The server's
 * 30-second mouse rule would call that idle and stop the clock on someone busy sorting their
 * inventory. So while a screen is open, cursor movement is forwarded as look activity and clicks
 * and key presses as input activity.</p>
 *
 * <p>The pause state is reported from the screen events themselves, not from the next client tick.
 * Packets sent as a screen closes ({@code BookReadClosedPacket}, {@code PhotographViewClosedPacket})
 * go out from other {@code ScreenEvent.Closing} handlers; reporting a tick later let them reach the
 * server first, where they were judged as sent by a paused — so AFK — player. The tick check stays as
 * a fallback for any screen change that bypasses {@code setScreen}.</p>
 *
 * <p><b>Books.</b> Screen input proves presence only for so long into a pause (the server's cap,
 * {@code PlayerActivityTracker#countsAsMenuPresence}), measured from {@link #presenceSinceMs}. On a
 * book, turning to a page not yet seen in this opening restarts that measure, so a long read stays
 * present one page at a time. Only unseen pages count, and only for {@link #BOOK_PRESENCE_MAX_MS}
 * into the opening, so flipping back and forth or a macro on one book cannot hold presence forever.</p>
 *
 * <p>Everything here is edge- or rate-limited: the pause packet only on a state change, the
 * activity packets at most once a second. The server's clocks only care whether something happened
 * inside a window measured in tens of seconds, so a faster stream would buy nothing.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID, value = Dist.CLIENT)
public final class ClientActivityReporter {

    /** At most one activity packet of each kind per second. */
    private static final int REPORT_COOLDOWN_TICKS = 20;

    /** Cursor movement (pixels) below this is jitter, not the player using the menu. */
    private static final double CURSOR_EPSILON_PX = 1.0;

    /** Last pause state sent to the server. Nothing is sent until this changes. */
    private static boolean reportedPaused = false;

    /**
     * When the current pause began (wall clock) and what began it — the pause menu or another
     * screen. Fixed for the whole spell, so browsing from the pause menu into Options and the sound
     * sliders is still the pause menu. Sent with screen input so the server can cap how long it
     * counts as proof of presence.
     */
    private static long pausedSinceMs = 0L;
    private static byte pauseKind = ClientInputPacket.PAUSE_NONE;

    /**
     * What screen input's proof of presence is measured from: the start of the pause, moved on each
     * time a book shows a page not yet seen in this opening. See the class note.
     */
    private static long presenceSinceMs = 0L;

    /** New book pages stop renewing presence this long (60 min) into one opening. */
    static final long BOOK_PRESENCE_MAX_MS = 3_600_000L;

    /** The book whose pages {@link #seenPages} holds; null when no book is open. */
    @Nullable
    private static BookViewScreen trackedBook = null;
    private static final Set<Integer> seenPages = new HashSet<>();

    /**
     * The screen an {@code Opening} event is replacing the current one with, kept for the
     * {@code Closing} event that {@code Minecraft.setScreen} fires straight after it. Null when the
     * screen is closing to the world.
     */
    @Nullable
    private static Screen pendingOpening = null;

    /**
     * When the current spell on a burrito-counted screen began (wall clock), or {@link #NO_SEGMENT}.
     * Counted: any pause screen except the pause menu and the settings reached from it. See
     * {@link #trackBurritoScreen}.
     */
    static final long NO_SEGMENT = -1L;
    private static long burritoScreenSinceMs = NO_SEGMENT;

    /** Is the X menu up, or a screen reached from it? And what the server last heard about that. */
    private static boolean inEditorMenu = false;
    private static boolean reportedEditorMenu = false;

    /** The pause menu has been up since the world was last showing: every screen until then is the menu's. */
    private static boolean inGameMenu = false;

    private static double lastCursorX = Double.NaN;
    private static double lastCursorY = Double.NaN;

    /**
     * Client-tick counter, and the tick each kind of report was last sent on. Seeded one cooldown
     * in the past so the first report is due immediately — NOT to {@link Integer#MIN_VALUE}, whose
     * distance from a small tick count overflows int and comes out negative, wedging the limiter
     * shut for good.
     */
    private static int clientTick = 0;
    private static int lastLookReportTick = -REPORT_COOLDOWN_TICKS;
    private static int lastInputReportTick = -REPORT_COOLDOWN_TICKS;

    private ClientActivityReporter() {}

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null || mc.getConnection() == null) {
            // Left the world — the server drops our state on logout; start clean on the next join.
            reportedPaused = false;
            pauseKind = ClientInputPacket.PAUSE_NONE;
            pendingOpening = null;
            burritoScreenSinceMs = NO_SEGMENT;   // left mid-screen: nowhere to send it
            inGameMenu = false;
            inEditorMenu = false;
            reportedEditorMenu = false;
            trackedBook = null;
            seenPages.clear();
            lastCursorX = Double.NaN;
            lastCursorY = Double.NaN;
            clientTick = 0;
            lastLookReportTick = -REPORT_COOLDOWN_TICKS;
            lastInputReportTick = -REPORT_COOLDOWN_TICKS;
            return;
        }
        clientTick++;

        // Fallback only: the screen events below normally report the change before anything else
        // the screen sends, and this finds nothing left to say.
        reportPaused(mc.screen);
        trackBookPage(mc.screen);
        reportEditorMenu(mc.screen);

        // Only meaningful with a screen open. Without one the camera turns with the mouse and the
        // server samples that directly — no need to say anything.
        if (mc.screen == null) {
            lastCursorX = Double.NaN;
            lastCursorY = Double.NaN;
            return;
        }
        double x = mc.mouseHandler.xpos();
        double y = mc.mouseHandler.ypos();
        boolean moved = !Double.isNaN(lastCursorX)
            && (Math.abs(x - lastCursorX) > CURSOR_EPSILON_PX
                || Math.abs(y - lastCursorY) > CURSOR_EPSILON_PX);
        lastCursorX = x;
        lastCursorY = y;
        if (moved && due(lastLookReportTick)) {
            lastLookReportTick = clientTick;
            DungeonTrainNet.sendToServer(ClientInputPacket.unpaused(false));
        }
    }

    /**
     * A screen is about to open. LOWEST so the screen seen is the one that actually opens, after
     * any handler has swapped or cancelled it (cancelled events never reach here).
     */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onScreenOpening(ScreenEvent.Opening event) {
        Screen next = event.getNewScreen();
        // setScreen fires Closing for the outgoing screen next — only if there is one.
        pendingOpening = event.getCurrentScreen() != null ? next : null;
        reportPaused(next);
    }

    /**
     * A screen is closing. HIGHEST so the un-pause goes out before any packet another
     * {@code Closing} handler sends for the same screen.
     */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onScreenClosing(ScreenEvent.Closing event) {
        Screen next = nextScreen(pendingOpening, event.getScreen());
        pendingOpening = null;
        reportPaused(next);
    }

    /**
     * Which screen follows the one closing? The one the matching {@code Opening} named, or none
     * (back to the world). A pending screen equal to the closing one is left over from when that
     * screen itself opened, not a replacement.
     */
    @Nullable
    static <S> S nextScreen(@Nullable S pendingOpening, S closing) {
        return pendingOpening != null && pendingOpening != closing ? pendingOpening : null;
    }

    /**
     * Tell the server whether {@code screen} — the one now showing, or about to — pauses, only when
     * that differs from what it last heard.
     */
    private static void reportPaused(@Nullable Screen screen) {
        trackBurritoScreen(screen);
        boolean paused = screen != null && screen.isPauseScreen();
        if (paused == reportedPaused) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null || mc.getConnection() == null) return;
        reportedPaused = paused;
        if (paused) {
            pausedSinceMs = System.currentTimeMillis();
            presenceSinceMs = pausedSinceMs;
            pauseKind = screen instanceof PauseScreen
                ? ClientInputPacket.PAUSE_GAME_MENU : ClientInputPacket.PAUSE_SCREEN;
        } else {
            pauseKind = ClientInputPacket.PAUSE_NONE;
        }
        DungeonTrainNet.sendToServer(new PlayerPausedPacket(paused));
    }

    @SubscribeEvent
    public static void onScreenMouseButton(ScreenEvent.MouseButtonPressed.Pre event) {
        reportInput();
    }

    /** Pre, not Post: Post only fires for keys the screen ignored, which misses Esc, Enter and arrows. */
    @SubscribeEvent
    public static void onScreenKeyPressed(ScreenEvent.KeyPressed.Pre event) {
        reportInput();
    }

    /** Clicking and typing in a menu is real input — the 5-minute clock should hear about it. */
    private static void reportInput() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null || mc.getConnection() == null) return;
        if (!due(lastInputReportTick)) return;
        lastInputReportTick = clientTick;
        DungeonTrainNet.sendToServer(reportedPaused
            ? new ClientInputPacket(true, pauseKind, pausedForMs(System.currentTimeMillis(), presenceSinceMs))
            : ClientInputPacket.unpaused(true));
    }

    /** Tell the server when the X menu opens or closes: time in it is building time. */
    private static void reportEditorMenu(@Nullable Screen screen) {
        boolean menuShowing = CommandMenuState.isOpen()
            || screen instanceof EditorGuiScreen || screen instanceof ReviewScreen || screen instanceof CommandMenuGuiScreen;
        inEditorMenu = inEditorMenu(inEditorMenu, menuShowing, screen != null);
        if (inEditorMenu == reportedEditorMenu) return;
        reportedEditorMenu = inEditorMenu;
        DungeonTrainNet.sendToServer(new EditorMenuOpenPacket(inEditorMenu));
    }

    /** The menu itself is showing, or a screen that has been up without a break since it was. */
    static boolean inEditorMenu(boolean wasInMenu, boolean menuShowing, boolean anyScreen) {
        return menuShowing || (wasInMenu && anyScreen);
    }

    /**
     * Note the page an open book shows. The first page of an opening is only remembered; a page not
     * yet seen renews presence ({@link #renewedPresenceSince}) and tells the server at once, past the
     * cooldown: the turn's own click went out a moment earlier, measured before the renewal.
     */
    private static void trackBookPage(@Nullable Screen screen) {
        if (!(screen instanceof BookViewScreen book)) {
            trackedBook = null;
            seenPages.clear();
            return;
        }
        int page = ((BookViewScreenAccessor) (Object) book).dungeontrain$getCurrentPage();
        if (book != trackedBook) {
            trackedBook = book;
            seenPages.clear();
            seenPages.add(page);
            return;
        }
        if (!seenPages.add(page) || !reportedPaused || pauseKind != ClientInputPacket.PAUSE_SCREEN) return;
        long now = System.currentTimeMillis();
        long renewed = renewedPresenceSince(presenceSinceMs, pausedSinceMs, now);
        if (renewed == presenceSinceMs) return;
        presenceSinceMs = renewed;
        lastInputReportTick = clientTick;
        DungeonTrainNet.sendToServer(new ClientInputPacket(true, pauseKind, pausedForMs(now, presenceSinceMs)));
    }

    /**
     * Where presence is measured from after a book shows a new page at {@code nowMs}: now, unless the
     * opening began {@link #BOOK_PRESENCE_MAX_MS} or more ago, when it stays where it was.
     */
    static long renewedPresenceSince(long presenceSinceMs, long pausedSinceMs, long nowMs) {
        return nowMs - pausedSinceMs < BOOK_PRESENCE_MAX_MS ? nowMs : presenceSinceMs;
    }

    /**
     * Time a spell on a pausing screen other than the pause menu, and send it when it ends, for the
     * Everything Burrito's play clock ({@code BurritoScreenTimePacket}). The server stops ticking that
     * clock for every pause screen, since a single-player server stands still behind one; this gives
     * back the books, photos and popups. The pause menu, and any screen reached from it, never counts.
     */
    private static void trackBurritoScreen(@Nullable Screen screen) {
        boolean pausing = screen != null && screen.isPauseScreen();
        if (!pausing) {
            inGameMenu = false;
        } else if (screen instanceof PauseScreen) {
            inGameMenu = true;
        }
        long now = System.currentTimeMillis();
        boolean counting = pausing && !inGameMenu;
        if (counting && burritoScreenSinceMs == NO_SEGMENT) {
            burritoScreenSinceMs = now;
        } else if (!counting && burritoScreenSinceMs != NO_SEGMENT) {
            long ms = segmentMs(burritoScreenSinceMs, now);
            burritoScreenSinceMs = NO_SEGMENT;
            Minecraft mc = Minecraft.getInstance();
            if (ms > 0L && mc.player != null && mc.player.isAlive() && mc.getConnection() != null) {
                DungeonTrainNet.sendToServer(new BurritoScreenTimePacket(ms));
            }
        }
    }

    /** A screen spell's length, never negative (clock steps back). */
    static long segmentMs(long sinceMs, long nowMs) {
        return Math.max(0L, nowMs - sinceMs);
    }

    /**
     * Is the current pause the pause menu, or a settings screen reached from it? {@link AfkAutoPause}
     * never opens the pause menu over itself.
     */
    public static boolean onGameMenu() {
        return reportedPaused && pauseKind == ClientInputPacket.PAUSE_GAME_MENU;
    }

    /** How long the pause has lasted, clamped to an int and never negative (clock steps back). */
    static int pausedForMs(long nowMs, long sinceMs) {
        return (int) Math.max(0L, Math.min(Integer.MAX_VALUE, nowMs - sinceMs));
    }

    private static boolean due(int lastSentTick) {
        return due(clientTick, lastSentTick, REPORT_COOLDOWN_TICKS);
    }

    /**
     * Is a report due? Pure so the seeding can be tested — a sentinel far enough below zero makes
     * this subtraction overflow and silently disable every report.
     */
    static boolean due(int nowTick, int lastSentTick, int cooldownTicks) {
        return nowTick - lastSentTick >= cooldownTicks;
    }
}
