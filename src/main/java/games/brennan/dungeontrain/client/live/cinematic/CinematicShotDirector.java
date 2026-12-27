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
import org.slf4j.Logger;

import javax.annotation.Nullable;
import java.util.OptionalInt;

/**
 * Decides, once a tick while the player is live, whether viewers see the player's own view or an
 * outside shot of them on the train (the Stream tab's Cinematic shots setting).
 *
 * <p>A shot starts when the player is somewhere an outside camera can see them
 * ({@link CinematicShotFinder}), nothing is attacking them ({@link CombatWatch}), no menu is open
 * and the game has frame rate and tick speed to spare ({@link CinematicLoadGate}). It ends when any
 * of those stops being true, or when its time is up ({@link CinematicShotRules}); then the stream
 * stays on the player's view for a while. Carriages the player has already passed
 * ({@link CarriageTrail}) get longer shots, more often.</p>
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
    private static final int VIEW_CHECK_EVERY = 4;
    /** Stream frames in a row with no clear camera before the shot is cut. */
    private static final int MISSED_LIMIT = 3;
    /** Walking this far along the carriage from where the shot was framed ends it. */
    private static final double LEASH = 7.0;

    private static final CarriageTrail TRAIL = new CarriageTrail();
    private static final ClientTickRate TICK_RATE = new ClientTickRate();

    private static long tick;
    private static long nextShotTick;
    private static long shotEndTick;
    private static int loadOkStreak;
    private static int lastFps;
    private static double lastTps;
    private static int preferSide = 1;
    private static boolean nextWide;
    private static boolean shotOnPassedCarriage;
    @Nullable private static CinematicShotFinder.Plan plan;
    @Nullable private static CinematicShotCamera camera;
    /** What the director last did and why, for the debug read-out and the tests' log. */
    private static String status = "idle";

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
            if (reason == null && !loadOk) reason = Cut.LOAD;
            if (reason == null) reason = shotProblem(level, player);
            if (reason == null && tick >= shotEndTick) reason = Cut.TIME;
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
        if (tick % FIND_EVERY != 0) return;
        // Every second shot is a wide one; where the land allows none, that turn is a close shot.
        boolean probing = CinematicShotFinder.probeWideDistance > 0;
        CinematicShotFinder.Plan found = nextWide || probing
            ? CinematicShotFinder.find(level, player, preferSide, true) : null;
        if (found == null && !probing) found = CinematicShotFinder.find(level, player, preferSide, false);
        if (found == null) {
            status = "waiting: no visible spot";
            return;
        }
        start(mode, found);
    }

    private static void start(CinematicShots mode, CinematicShotFinder.Plan found) {
        plan = found;
        camera = new CinematicShotCamera(found);
        shotOnPassedCarriage = onPassedCarriage();
        shotEndTick = tick + CinematicShotRules.shotTicks(mode, shotOnPassedCarriage);
        preferSide = -found.side();
        nextWide = !found.wide();
        CinematicStreamPass.arm(LiveStreamController.get().outsideSink(), camera);
        status = "shot: " + found.place();
        log("[DungeonTrain] cinematic shot: {} {} at {} blocks, side {}, {} carriage, up to {} s",
            found.wide() ? "wide" : "close", found.place(),
            Math.round(found.distance()), found.side(), shotOnPassedCarriage ? "passed" : "new",
            (shotEndTick - tick) / 20);
    }

    private static void cut(Cut reason) {
        int frames = CinematicStreamPass.drawn();
        long drawNanos = CinematicStreamPass.lastDrawNanos();
        CinematicStreamPass.disarm();
        plan = null;
        camera = null;
        CinematicShots mode = LiveFeedClientConfig.cinematicShots();
        nextShotTick = tick + CinematicShotRules.waitTicks(mode, onPassedCarriage(), reason);
        if (reason == Cut.LOAD) loadOkStreak = 0;
        status = "waiting: after " + reason;
        log("[DungeonTrain] cinematic shot cut: {}, {} frames, last draw {} ms, next in {} s", reason, frames,
            Math.round(drawNanos / 10_000.0) / 100.0, (nextShotTick - tick) / 20);
    }

    /** What stops any shot, running or not; null when nothing does. */
    @Nullable
    private static Cut blockedBy(Minecraft mc, LocalPlayer player) {
        if (!player.isAlive() || player.isSpectator() || player.isSleeping()) return Cut.STOPPED;
        if (mc.screen != null) return Cut.SCREEN;
        if (!CombatWatch.quiet()) return Cut.COMBAT;
        // An intro, death or arrival camera is already moving the player's own view.
        if (CinematicCameraController.isActive()) return Cut.STOPPED;
        // Unfocused, the frame rate is capped and says nothing about room to spare.
        if (!mc.isWindowActive() && !DungeonTrain.isDevBuild()) return Cut.LOAD;
        // A shader pack's extra passes double with the world draw, and its effects bleed between the two.
        if (GraphicsCapabilities.shaderPackActive()) return Cut.LOAD;
        return null;
    }

    /** What is wrong with the running shot, or null. */
    @Nullable
    private static Cut shotProblem(ClientLevel level, LocalPlayer player) {
        CinematicShotFinder.Plan p = plan;
        CinematicShotCamera cam = camera;
        if (p == null || cam == null) return Cut.STOPPED;
        if (CinematicStreamPass.missed() >= MISSED_LIMIT) return Cut.VIEW_BLOCKED;
        if (tick % VIEW_CHECK_EVERY != 0) return null;
        ClientSubLevel carriage = CinematicShotFinder.carriageUnder(level, player);
        if (carriage != p.carriage()) return Cut.LEFT_SPOT;
        if (Math.abs(CinematicShotFinder.feetLocal(carriage, player).x - p.anchorLocal().x) > LEASH) return Cut.LEFT_SPOT;
        if (tick % FIND_EVERY == 0) {
            CinematicShotFinder.Scan scan = CinematicShotFinder.scan(carriage, player);
            boolean sideStillOpen = p.side() < 0 ? scan.leftOpen() : scan.rightOpen();
            if (scan.place() == CinematicShotFinder.Place.NONE || !sideStillOpen) return Cut.LEFT_SPOT;
        }
        if (!CinematicShotFinder.viewClear(level, player, carriage, cam.cameraLocalNow())) return Cut.VIEW_BLOCKED;
        return null;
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
        return running ? !CinematicLoadGate.mustCut(mode, fps, tps, known)
            : CinematicLoadGate.canStart(mode, fps, tps, known);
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
        loadOkStreak = 0;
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
