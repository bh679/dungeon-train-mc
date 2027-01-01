package games.brennan.dungeontrain.client.live.cinematic;

import com.mojang.blaze3d.platform.GlUtil;
import com.mojang.logging.LogUtils;
import dev.ryanhcode.sable.sublevel.ClientSubLevel;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.client.CinematicCameraController;
import games.brennan.dungeontrain.client.GraphicsCapabilities;
import games.brennan.dungeontrain.client.VersionHudOverlay;
import games.brennan.dungeontrain.client.live.LiveStreamController;
import games.brennan.dungeontrain.client.live.cinematic.CinematicShotRules.Cut;
import games.brennan.dungeontrain.client.snapshot.SnapshotPerformanceGate;
import games.brennan.dungeontrain.config.LiveFeedClientConfig;
import games.brennan.dungeontrain.config.LiveFeedClientConfig.CinematicShots;
import games.brennan.dungeontrain.util.MachineSpecs;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.server.IntegratedServer;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import org.joml.Vector3d;
import org.slf4j.Logger;

import javax.annotation.Nullable;
import java.util.List;
import java.util.OptionalInt;

/**
 * Decides, once a tick while the player is live, whether viewers see the player's own view or an
 * outside shot of them on the train (the Stream tab's Cinematic shots setting).
 *
 * <p>A shot starts when the player is somewhere an outside camera can see them
 * ({@link CinematicShotFinder}), nothing is attacking them ({@link CombatWatch}), no menu is open
 * and the game has frame rate and tick speed to spare ({@link CinematicLoadGate}). It ends when any
 * of those stops being true, or when its time is up ({@link CinematicShotRules}); then the stream
 * stays on the player's view for a while. A menu or a hidden player ends it only once it has run
 * {@link CinematicShotRules#MIN_SHOT}, so viewers never get a shot too short to read. Carriages the player has already passed
 * ({@link CarriageTrail}) get longer shots, more often, and so does a computer that stayed smooth
 * through its last shot ({@link CinematicHeadroom}).</p>
 *
 * <p>A shot may start early: when the player is walking towards a spot that can be seen from outside
 * ({@link CinematicApproach}), the camera looks at that spot and waits for them
 * ({@link CinematicShotRules#ARRIVE_WAIT}). Its time starts counting when they walk in. The way there has
 * to be clear, and it never starts, or stays, with a hostile mob near that way.</p>
 *
 * <p>The drawing itself is {@link CinematicStreamPass}; this class only arms and disarms it. The
 * player's own screen is never touched.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID, value = Dist.CLIENT)
public final class CinematicShotDirector {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** Dev builds: {@code -Ddungeontrain.cinematicPretendWeak=true} makes the first-boot check find a weak computer. */
    private static final String PRETEND_WEAK = "dungeontrain.cinematicPretendWeak";

    private static final int FIND_EVERY = 10;
    /** The way ahead is tried twice a second, on ticks of its own so the two searches never share one. */
    private static final int FIND_AHEAD_EVERY = 10;
    private static final int FIND_AHEAD_TICK = 5;
    private static final int VIEW_CHECK_EVERY = 4;
    /** Stream frames in a row with no clear camera before the shot is cut. */
    private static final int MISSED_LIMIT = 3;
    /** Walking this far along the train from where the shot was framed ends it, on whichever carriage. */
    private static final double LEASH = 16.0;
    /** This far from where the shot was framed there is nothing left to show, minimum or not. */
    private static final double FAR = 32.0;
    /** Moving this far along or off the carriage in one tick is a teleport: the camera must not follow. */
    private static final double JUMP = 8.0;
    /** A jump or the gap between carriages hides the player for less than this; longer ends the shot (1 s). */
    private static final int HIDDEN_GRACE = 20;
    /** A tree going past may hide the player for this long before the shot is cut (0.6 s). */
    private static final int SIGHT_GRACE = 12;

    private static final CarriageTrail TRAIL = new CarriageTrail();
    private static final ClientTickRate TICK_RATE = new ClientTickRate();

    private static long tick;
    private static long nextShotTick;
    private static long shotEndTick;
    /** When the running shot last found the player somewhere that can be seen from its side. */
    private static long lastVisibleTick;
    /** When no land last stood between the running shot's camera and the player. */
    private static long lastSightTick;
    /** While the running shot waits for the player to walk in: when it gives up. 0 once they have, or never had to. */
    private static long arriveBy;
    /** No early shot before this. */
    private static long nextEarlyTick;
    private static int loadOkStreak;
    /** Ticks in a row the running shot has been below its bar. */
    private static int slowTicks;
    private static long shotStartTick;
    /** Where the player was last tick, in the shot's carriage's frame. */
    @Nullable private static Vector3d lastFeet;
    private static int lowestFps;
    private static double lowestTps;
    private static CinematicHeadroom headroom = CinematicHeadroom.UNKNOWN;
    private static int lastFps;
    private static double lastTps;
    private static int preferSide = 1;
    private static boolean nextWide;
    private static boolean shotOnPassedCarriage;
    @Nullable private static CinematicShotFinder.Plan plan;
    @Nullable private static CinematicShotCamera camera;
    /** What the director last did and why, for the debug read-out and the tests' log. */
    private static String status = "idle";

    /** Dev probe only: count the computer as fast enough, since macOS holds a hidden test window at 30 fps. */
    static volatile boolean probeSkipsLoad;

    private CinematicShotDirector() {}

    /** A shot is on viewers' screens right now. */
    public static boolean shooting() {
        return plan != null;
    }

    public static String status() {
        return status;
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        checkHardwareOnce();
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        ClientLevel level = mc.level;
        if (player == null || level == null) {
            if (plan != null) cut(Cut.STOPPED);
            return;
        }
        tick++;
        TICK_RATE.sample(System.nanoTime(), level.getGameTime());
        trackCarriage(player);
        CinematicApproach.track(level, player);

        CinematicShots mode = LiveFeedClientConfig.cinematicShots();
        if (mode == CinematicShots.OFF || !LiveStreamController.get().broadcastingLive()) {
            if (plan != null) cut(Cut.STOPPED);
            loadOkStreak = 0;
            status = mode == CinematicShots.OFF ? "off" : "not live";
            // The first shot of a stream is a close one.
            if (!LiveStreamController.get().broadcastingLive()) nextWide = false;
            return;
        }
        CombatWatch.tick(player);

        Cut reason = blockedBy(mc, player);
        boolean loadOk = loadOk(mc, mode, plan != null);
        loadOkStreak = loadOk ? loadOkStreak + 1 : 0;

        if (plan != null) {
            if (reason != null && !endsNow(reason)) reason = null;
            if (reason == null && !loadOk) reason = Cut.LOAD;
            if (reason == null) reason = shotProblem(level, player);
            if (reason == null && arriveBy == 0 && tick >= shotEndTick) reason = Cut.TIME;
            if (reason != null) cut(reason);
            return;
        }
        if (reason != null) {
            status = "waiting: " + reason;
            return;
        }
        if (tick < nextShotTick) {
            status = "waiting: between shots";
            return;
        }
        if (loadOkStreak < CinematicLoadGate.START_STREAK_TICKS) {
            status = "waiting: load (" + lastFps + " fps, " + Math.round(lastTps * 10) / 10.0 + " ticks/s)";
            return;
        }
        boolean probing = CinematicShotFinder.probeWideDistance > 0;
        if (!probing && tick % FIND_AHEAD_EVERY == FIND_AHEAD_TICK) {
            CinematicShotFinder.Plan ahead = findAhead(level, player);
            if (ahead != null) {
                start(mode, ahead, true);
                return;
            }
        }
        if (tick % FIND_EVERY != 0) return;
        // Every second shot is a wide one; where the land allows none, that turn is a close shot.
        CinematicShotFinder.Plan found = nextWide || probing
            ? CinematicShotFinder.find(level, player, preferSide, true) : null;
        if (found == null && !probing) found = CinematicShotFinder.find(level, player, preferSide, false);
        if (found == null) {
            status = "waiting: no visible spot";
            return;
        }
        start(mode, found, false);
    }

    /** A shot of the spot the player is walking to, or null. Only while they can't be seen where they are. */
    @Nullable
    private static CinematicShotFinder.Plan findAhead(ClientLevel level, LocalPlayer player) {
        if (tick < nextEarlyTick) return null;
        List<CinematicShotFinder.Spot> spots = CinematicApproach.spotsAhead(level, player);
        for (boolean wide : nextWide ? new boolean[] {true, false} : new boolean[] {false}) {
            for (CinematicShotFinder.Spot spot : spots) {
                CinematicShotFinder.Plan found = CinematicShotFinder.find(level, player, spot, preferSide, wide, true);
                if (found != null) return found;
            }
        }
        return null;
    }

    private static void start(CinematicShots mode, CinematicShotFinder.Plan found, boolean early) {
        plan = found;
        camera = new CinematicShotCamera(found, early);
        arriveBy = early ? tick + CinematicShotRules.ARRIVE_WAIT : 0;
        shotOnPassedCarriage = onPassedCarriage();
        shotEndTick = tick + CinematicShotRules.shotTicks(mode, shotOnPassedCarriage, headroom);
        shotStartTick = tick;
        lastFeet = null;
        slowTicks = 0;
        lowestFps = Integer.MAX_VALUE;
        lowestTps = Double.MAX_VALUE;
        lastVisibleTick = tick;
        lastSightTick = tick;
        preferSide = -found.side();
        nextWide = !found.wide();
        CinematicStreamPass.arm(LiveStreamController.get().outsideSink(), camera);
        status = (early ? "early shot: " : "shot: ") + found.place();
        log("[DungeonTrain] cinematic shot: {} {} at {} blocks, side {}, {} carriage, {} computer, up to {} s{}",
            found.wide() ? "wide" : "close", found.place(),
            Math.round(found.distance()), found.side(), shotOnPassedCarriage ? "passed" : "new",
            headroom.smooth() ? "smooth" : "ordinary",
            (shotEndTick - tick) / 20, early ? ", early: waiting for the player" : "");
    }

    /** The player walked into an early shot: its time starts now, and the camera follows them. */
    private static void arrive(CinematicShotCamera cam, CinematicShotFinder.Place place) {
        long left = arriveBy - tick;
        arriveBy = 0;
        shotOnPassedCarriage = onPassedCarriage();
        shotEndTick = tick + CinematicShotRules.shotTicks(LiveFeedClientConfig.cinematicShots(), shotOnPassedCarriage, headroom);
        lastVisibleTick = tick;
        cam.follow();
        status = "shot: " + place;
        log("[DungeonTrain] cinematic shot: the player walked in after {} s, up to {} s from here",
            Math.round((CinematicShotRules.ARRIVE_WAIT - left) / 2.0) / 10.0, (shotEndTick - tick) / 20);
    }

    private static void cut(Cut reason) {
        int frames = CinematicStreamPass.drawn();
        long drawNanos = CinematicStreamPass.lastDrawNanos();
        CinematicStreamPass.disarm();
        plan = null;
        camera = null;
        arriveBy = 0;
        if (reason == Cut.NO_SHOW) nextEarlyTick = tick + CinematicShotRules.NO_SHOW_PAUSE;
        CinematicShots mode = LiveFeedClientConfig.cinematicShots();
        headroom = headroom.after(reason, tick - shotStartTick, lowestFps, lowestTps);
        nextShotTick = tick + CinematicShotRules.waitTicks(mode, onPassedCarriage(), headroom, reason);
        if (reason == Cut.LOAD) loadOkStreak = 0;
        status = "waiting: after " + reason;
        log("[DungeonTrain] cinematic shot cut: {} after {} s, {} frames, last draw {} ms, {} fps, {} ticks/s, lowest {} fps, {}, next in {} s",
            reason, (tick - shotStartTick) / 20.0, frames, Math.round(drawNanos / 10_000.0) / 100.0, lastFps, Math.round(lastTps * 10) / 10.0,
            lowestFps, headroom, (nextShotTick - tick) / 20);
    }

    /** What stops any shot, running or not; null when nothing does. */
    @Nullable
    private static Cut blockedBy(Minecraft mc, LocalPlayer player) {
        if (!player.isAlive() || player.isSpectator() || player.isSleeping()) return Cut.STOPPED;
        if (!CombatWatch.quiet()) return Cut.COMBAT;
        // An intro, death or arrival camera is already moving the player's own view.
        if (CinematicCameraController.isActive()) return Cut.STOPPED;
        // Unfocused, the frame rate is capped and says nothing about room to spare.
        if (!mc.isWindowActive() && !DungeonTrain.isDevBuild()) return Cut.STOPPED;
        // A shader pack's extra passes double with the world draw, and its effects bleed between the two.
        if (GraphicsCapabilities.shaderPackActive()) return Cut.STOPPED;
        // Last: a new shot waits a menu out, and must still see everything above.
        if (mc.screen != null) return Cut.SCREEN;
        return null;
    }

    /** Whether the running shot ends for {@code cut} already, or runs out its minimum first. */
    private static boolean endsNow(Cut cut) {
        return CinematicShotRules.endsNow(cut, tick - shotStartTick);
    }

    /** What is wrong with the running shot, or null. */
    @Nullable
    private static Cut shotProblem(ClientLevel level, LocalPlayer player) {
        CinematicShotFinder.Plan p = plan;
        CinematicShotCamera cam = camera;
        if (p == null || cam == null) return Cut.STOPPED;
        if (endsNow(Cut.VIEW_BLOCKED)) cam.minimumOver();
        // No picture at all is never waited out.
        if (CinematicStreamPass.missed() >= MISSED_LIMIT) return Cut.VIEW_BLOCKED;
        // The camera rides the carriage it was framed on, even once the player is on the next one.
        ClientSubLevel carriage = p.carriage();
        if (carriage.isRemoved()) return Cut.LEFT_SPOT;
        Vector3d feet = CinematicShotFinder.feetLocal(carriage, player);
        boolean jumped = lastFeet != null && feet.distance(lastFeet) > JUMP;
        lastFeet = feet;
        if (jumped || feet.distance(p.anchorLocal()) > FAR) return Cut.LEFT_SPOT;
        double fromAnchor = Math.abs(feet.x - p.anchorLocal().x);
        if (arriveBy > 0 && tick % VIEW_CHECK_EVERY == 0 && fromAnchor <= LEASH
                && visibleFrom(p.side(), level, player)
                && CinematicShotFinder.carriagesClear(level, player, carriage, feet, cam.cameraLocalNow())) {
            arrive(cam, p.place());
        }
        boolean waiting = arriveBy > 0;
        if (waiting && tick >= arriveBy) return Cut.NO_SHOW;
        // The fight about to start there is watched from the player's own eyes.
        if (waiting && tick % FIND_AHEAD_EVERY == 0
                && CinematicApproach.hostileOnWay(level, player, carriage, p.anchorLocal())) return Cut.COMBAT;
        if (!waiting) {
            if (tick % FIND_EVERY == 0 && visibleFrom(p.side(), level, player)) lastVisibleTick = tick;
            if (tick - lastVisibleTick >= HIDDEN_GRACE && endsNow(Cut.LEFT_SPOT)) return Cut.LEFT_SPOT;
        }
        if (tick % VIEW_CHECK_EVERY != 0) return null;
        if (!waiting && fromAnchor > LEASH && endsNow(Cut.LEFT_SPOT)) return Cut.LEFT_SPOT;
        Vector3d lens = cam.cameraLocalNow();
        if (!CinematicShotFinder.cameraClear(level, player, carriage, lens)) return Cut.VIEW_BLOCKED;
        if (CinematicShotFinder.sightClear(level, player, carriage, waiting ? p.anchorLocal() : feet, lens)) lastSightTick = tick;
        if (tick - lastSightTick >= SIGHT_GRACE && endsNow(Cut.VIEW_BLOCKED)) return Cut.VIEW_BLOCKED;
        return null;
    }

    /** The player stands on some carriage, in a spot open to the camera's side of the train. */
    private static boolean visibleFrom(int side, ClientLevel level, LocalPlayer player) {
        ClientSubLevel underfoot = CinematicShotFinder.carriageUnder(level, player);
        if (underfoot == null) return false;
        CinematicShotFinder.Scan scan = CinematicShotFinder.scan(underfoot, player);
        return scan.place() != CinematicShotFinder.Place.NONE && (side < 0 ? scan.leftOpen() : scan.rightOpen());
    }

    private static boolean loadOk(Minecraft mc, CinematicShots mode, boolean running) {
        int fps = mc.getFps();
        IntegratedServer own = mc.getSingleplayerServer();
        double tps;
        boolean known;
        if (own != null) {
            tps = SnapshotPerformanceGate.tpsFromTickNanos(own.getAverageTickTimeNanos());
            known = true;
        } else {
            tps = TICK_RATE.tps();
            known = tps >= 0;
        }
        lastFps = fps;
        lastTps = tps;
        if (probeSkipsLoad) return true;
        if (!running) return CinematicLoadGate.canStart(mode, fps, tps, known);
        lowestFps = Math.min(lowestFps, fps);
        if (known) lowestTps = Math.min(lowestTps, tps);
        slowTicks = CinematicLoadGate.tooSlow(mode, fps, tps, known) ? slowTicks + 1 : 0;
        return !CinematicLoadGate.mustCut(mode, slowTicks, fps, tps, known);
    }

    private static void trackCarriage(LocalPlayer player) {
        if (!player.isAlive()) {
            TRAIL.reset();
            return;
        }
        OptionalInt carriage = VersionHudOverlay.carriageIndex();
        if (carriage.isPresent()) TRAIL.visit(carriage.getAsInt());
    }

    private static boolean onPassedCarriage() {
        OptionalInt carriage = VersionHudOverlay.carriageIndex();
        return carriage.isPresent() && TRAIL.passed(carriage.getAsInt());
    }

    @SubscribeEvent
    public static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        if (plan != null) cut(Cut.STOPPED);
        TRAIL.reset();
        TICK_RATE.reset();
        nextShotTick = 0;
        nextEarlyTick = 0;
        CinematicApproach.reset();
        loadOkStreak = 0;
        headroom = CinematicHeadroom.UNKNOWN;
    }

    /**
     * Once, the first time the game runs with this setting: a computer that looks too weak gets
     * Cinematic shots turned off straight away. The player can turn it back on, and is never
     * overruled again.
     */
    private static void checkHardwareOnce() {
        if (LiveFeedClientConfig.cinematicHardwareChecked()) return;
        String gpu;
        try {
            gpu = GlUtil.getRenderer();
        } catch (Throwable t) {
            gpu = null;
        }
        boolean weak = CinematicHardwareCheck.weak(MachineSpecs.cores(), MachineSpecs.maxHeapBytes(),
            MachineSpecs.physicalMemoryBytes(), gpu);
        if (DungeonTrain.isDevBuild() && Boolean.getBoolean(PRETEND_WEAK)) weak = true;
        LiveFeedClientConfig.recordCinematicHardwareCheck(weak);
        LOGGER.info("[DungeonTrain] cinematic shots first check: {} cores, {} MB game memory, {} MB computer memory, graphics '{}' -> {}",
            MachineSpecs.cores(), MachineSpecs.maxHeapBytes() >> 20, MachineSpecs.physicalMemoryBytes() >> 20, gpu,
            weak ? "weak, turned off" : "fine, left on Auto");
    }

    private static void log(String message, Object... args) {
        if (DungeonTrain.isDevBuild()) LOGGER.info(message, args);
        else LOGGER.debug(message, args);
    }
}
