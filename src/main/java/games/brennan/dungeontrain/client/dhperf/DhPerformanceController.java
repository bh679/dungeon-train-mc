package games.brennan.dungeontrain.client.dhperf;

import com.mojang.blaze3d.platform.GlUtil;
import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.chat.ChatClick;
import games.brennan.dungeontrain.client.ChatClickActions;
import games.brennan.dungeontrain.client.CinematicCameraController;
import games.brennan.dungeontrain.client.CinematicPreloadGate;
import games.brennan.dungeontrain.client.ClientPortalRoomDepth;
import games.brennan.dungeontrain.client.DistantHorizonsSuppression;
import games.brennan.dungeontrain.client.VersionHudOverlay;
import games.brennan.dungeontrain.client.GraphicsCapabilities;
import games.brennan.dungeontrain.config.ClientDisplayConfig;
import games.brennan.dungeontrain.util.MachineSpecs;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GLCapabilities;
import org.slf4j.Logger;

/**
 * Runs the <b>Distant Horizons performance setting</b> ({@link DhPerformanceMode}) on the client.
 *
 * <p>On AUTO, when a world opens it reads where this machine settled last time, or guesses from the
 * hardware ({@link DhHardwareGuess}); then it measures real play in windows
 * ({@link DhPerformanceSampler}) and moves Distant Horizons along the ladder
 * ({@link DhPerformanceLadder}), saving where it lands. ON hands every setting back; OFF keeps Distant
 * Horizons from drawing or building.</p>
 *
 * <p><b>Customized settings win.</b> On AUTO, if the player's own Distant Horizons settings differ
 * from its defaults (when the world opens, or within a second of changing one), the setting flips itself to
 * ON and stays there: a player who tuned Distant Horizons has made their choice.</p>
 *
 * <p><b>Nothing persists in Distant Horizons.</b> Every change is an in-memory API override, cleared
 * on leaving the world. Only Dungeon Train's own settings file remembers the mode and where AUTO
 * settled.</p>
 *
 * <p>Registered from {@code DungeonTrainClient} behind the Distant Horizons installed check; any
 * Distant Horizons failure degrades to "Distant Horizons is left alone", logged once.</p>
 */
public final class DhPerformanceController {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** The chat line's click action, and what its button sends. */
    public static final String CLICK_ACTION = "dh-performance";
    private static final String CLICK_LEAVE_ALONE = "on";

    /** Time in a world before the first window starts: chunks are still loading. */
    private static final long WARM_UP_NS = 20_000_000_000L;
    /** Time after a change before measuring again: Distant Horizons rebuilds its terrain. */
    private static final long SETTLE_NS = 10_000_000_000L;
    /** {@code Options#framerateLimit} at its top step means no limit. */
    private static final int UNLIMITED_FRAMERATE = 260;
    /** How often AUTO re-reads the player's own Distant Horizons settings, in client ticks. */
    private static final int CUSTOM_CHECK_TICKS = 20;

    /** Dev builds only: count this machine as weak ({@code -Ddungeontrain.dhperf.forceWeak=true}). */
    private static final String FORCE_WEAK_PROPERTY = "dungeontrain.dhperf.forceWeak";
    /** Dev builds only: report this median frame rate instead of the measured one. */
    private static final String FORCE_FPS_PROPERTY = "dungeontrain.dhperf.forceFps";
    /** Dev builds only: report this average server tick, in milliseconds, instead of the measured one. */
    private static final String FORCE_TICK_MS_PROPERTY = "dungeontrain.dhperf.forceTickMs";
    /** Dev builds only: the window length in seconds. */
    private static final String WINDOW_SECONDS_PROPERTY = "dungeontrain.dhperf.windowSeconds";

    private static DhPerformanceSampler sampler = new DhPerformanceSampler();

    /** Whether this world's starting state has been applied. */
    private static boolean started;
    /** Set after the first Distant Horizons failure: stop for the rest of the session. */
    private static boolean broken;
    private static DhPerformanceMode appliedMode;
    private static DhPerformanceLadder.State state = DhPerformanceLadder.State.UNTOUCHED;
    /** A sampled frame of the current window was off the train or inside a dimensional carriage. */
    private static boolean leftTrainThisWindow;
    private static String why = "";
    private static int ticksSinceCustomCheck;
    /** The chat line is owed and waits for the player to be looking at the world. */
    private static boolean tellPending;
    private static long lastFrameNs;
    /** No frames are sampled before this time. */
    private static long sampleFromNs;

    private DhPerformanceController() {}

    /** Bind to the client. Call once, on the client, only when Distant Horizons is loaded. */
    public static void register() {
        NeoForge.EVENT_BUS.addListener(DhPerformanceController::onClientTick);
        NeoForge.EVENT_BUS.addListener(DhPerformanceController::onFrame);
        NeoForge.EVENT_BUS.addListener(DhPerformanceController::onLoggingOut);
        ChatClickActions.register(CLICK_ACTION, args -> {
            if (args.isEmpty() || !args.get(0).equals(CLICK_LEAVE_ALONE)) return;
            ClientDisplayConfig.setDistantHorizonsPerformance(DhPerformanceMode.ON);
            Minecraft mc = Minecraft.getInstance();
            if (mc.player != null) {
                mc.player.displayClientMessage(
                    Component.translatable("chat.dungeontrain.dh_performance.left_alone")
                        .withStyle(ChatFormatting.GRAY), false);
            }
        });
        if (DungeonTrain.isDevBuild()) {
            Long seconds = Long.getLong(WINDOW_SECONDS_PROPERTY);
            if (seconds != null && seconds > 0) sampler = new DhPerformanceSampler(seconds * 1_000_000_000L);
        }
    }

    private static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        leaveWorld();
    }

    private static void leaveWorld() {
        if (!started) return;
        started = false;
        tellPending = false;
        appliedMode = null;
        lastFrameNs = 0;
        sampler.reset();
        leftTrainThisWindow = false;
        guarded(DhQualityOverrides::clear);
        state = DhPerformanceLadder.State.UNTOUCHED;
    }

    private static void onClientTick(ClientTickEvent.Post event) {
        if (broken || !ClientDisplayConfig.isLoaded()) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) {
            leaveWorld();
            return;
        }
        guarded(() -> tick(mc));
    }

    private static void tick(Minecraft mc) {
        if (!DhQualityOverrides.ready()) return;
        DhPerformanceMode mode = ClientDisplayConfig.getDistantHorizonsPerformance();
        if (!started || mode != appliedMode) {
            start(mc, mode);
            return;
        }
        if (mode != DhPerformanceMode.AUTO) return;

        tellWhenSeen(mc);
        // Asked once a second, not through DH's change listeners: those did not fire when DH's own
        // value was set while a world was open (seen in a real client on DH 3.3.3).
        if (++ticksSinceCustomCheck >= CUSTOM_CHECK_TICKS) {
            ticksSinceCustomCheck = 0;
            if (handOverIfCustomized()) return;
        }
        IntegratedServer server = mc.getSingleplayerServer();
        if (server != null && !mc.isPaused()) {
            Double forcedTick = DungeonTrain.isDevBuild() ? forced(FORCE_TICK_MS_PROPERTY) : null;
            sampler.tick(forcedTick != null ? forcedTick : server.getAverageTickTimeNanos() / 1_000_000.0);
        }
        if (!sampler.ready()) return;

        DhPerformanceLadder.Sample sample = sampler.drain(fpsCap(mc)).withOnTrain(!leftTrainThisWindow);
        leftTrainThisWindow = false;
        Double forcedFps = DungeonTrain.isDevBuild() ? forced(FORCE_FPS_PROPERTY) : null;
        if (forcedFps != null) {
            sample = new DhPerformanceLadder.Sample(forcedFps, sample.fpsCap(), sample.avgTickMs(),
                sample.slowTickWindows(), sample.onTrain());
        }
        DhPerformanceLadder.State next = DhPerformanceLadder.next(state, sample);
        LOGGER.info("[DungeonTrain] Distant Horizons performance window: {} fps median (cap {}), tick {} ms, {}, step {} -> {}",
            oneDecimal(sample.medianFps()), sample.fpsCap() > 0 ? oneDecimal(sample.fpsCap()) : "none",
            sample.avgTickMs() < 0 ? "n/a" : oneDecimal(sample.avgTickMs()),
            sample.onTrain() ? "on the train" : "not all on the train", state.step(), next.step());
        if (next.equals(state)) return;
        boolean wasLowered = state.lowered();
        move(next, DhPerformanceLadder.lowFps(sample) ? "low frame rate"
            : next.step() > state.step() ? (state.trial() ? "raise did not hold" : "low tick rate")
            : next.step() < state.step() ? "room to climb" : "raise held");
        save(false);
        if (!wasLowered && state.lowered()) tellOnce(mc);
    }

    /** Apply the starting state for {@code mode} in this world. */
    private static void start(Minecraft mc, DhPerformanceMode mode) {
        started = true;
        tellPending = false;
        appliedMode = mode;
        ticksSinceCustomCheck = 0;
        sampler.reset();
        leftTrainThisWindow = false;
        sampleFromNs = System.nanoTime() + WARM_UP_NS;
        switch (mode) {
            case ON -> move(DhPerformanceLadder.State.UNTOUCHED, "left alone");
            case OFF -> move(DhPerformanceLadder.State.ALL_OFF, "switched off");
            case AUTO -> {
                if (handOverIfCustomized()) return;
                Saved saved = Saved.read(ClientDisplayConfig.getDistantHorizonsPerformanceState());
                if (saved != null && saved.machineKey().equals(machineKey())) {
                    move(saved.state(), "settled earlier");
                    return;
                }
                DhHardwareGuess.Reason reason = hardwareReason();
                boolean weak = reason != DhHardwareGuess.Reason.NONE;
                move(weak ? DhPerformanceLadder.State.WEAK_START : DhPerformanceLadder.State.UNTOUCHED,
                    "hardware guess: " + (weak ? reason : "strong"));
                if (weak) {
                    save(false);
                    tellOnce(mc);
                }
            }
        }
    }

    /** On AUTO with customized Distant Horizons settings: switch to ON for good. True when it did. */
    private static boolean handOverIfCustomized() {
        if (!DhQualityOverrides.customized()) return false;
        LOGGER.info("[DungeonTrain] Distant Horizons settings are customized ({}); its performance setting is now ON",
            DhQualityOverrides.customizedNames());
        ClientDisplayConfig.setDistantHorizonsPerformance(DhPerformanceMode.ON);
        appliedMode = DhPerformanceMode.ON;
        move(DhPerformanceLadder.State.UNTOUCHED, "customized settings");
        return true;
    }

    private static void move(DhPerformanceLadder.State next, String reason) {
        DhPerformanceLadder.State before = state;
        DhQualityOverrides.apply(next);
        state = next;
        why = reason;
        sampler.restart();
        leftTrainThisWindow = false;
        sampleFromNs = Math.max(sampleFromNs, System.nanoTime() + SETTLE_NS);
        DhPerformanceStatus.set(DhPerformanceStatus.format(appliedMode, state, why));
        if (!before.equals(next) || appliedMode != DhPerformanceMode.ON) {
            LOGGER.info("[DungeonTrain] Distant Horizons performance: {}", DhPerformanceStatus.line());
        }
    }

    /**
     * The one chat line, the first time Distant Horizons is lowered on this machine. Only asked for
     * here: a weak machine is lowered while the loading screen is still up, where a chat line would
     * fade unread, so {@link #tellWhenSeen} says it once the player is looking at the world.
     */
    private static void tellOnce(Minecraft mc) {
        if (!alreadyTold()) tellPending = true;
    }

    private static void tellWhenSeen(Minecraft mc) {
        if (!tellPending || mc.player == null || mc.screen != null) return;
        if (CinematicCameraController.isActive() || CinematicPreloadGate.isActive()) return;
        tellPending = false;
        if (alreadyTold() || !state.lowered()) return;
        save(true);
        MutableComponent leave = Component.translatable("chat.dungeontrain.dh_performance.leave_alone")
            .withStyle(s -> s.withColor(ChatFormatting.AQUA).withUnderlined(true)
                .withClickEvent(ChatClick.event(CLICK_ACTION, CLICK_LEAVE_ALONE)));
        mc.player.displayClientMessage(Component.translatable("chat.dungeontrain.dh_performance.lowered")
            .withStyle(ChatFormatting.GOLD).append(" ").append(leave), false);
    }

    private static boolean alreadyTold() {
        Saved saved = Saved.read(ClientDisplayConfig.getDistantHorizonsPerformanceState());
        return saved != null && saved.told();
    }

    /** Remember where AUTO stands on this machine; the chat line stays told once it has been. */
    private static void save(boolean told) {
        ClientDisplayConfig.setDistantHorizonsPerformanceState(
            machineKey() + "|" + state.encode() + "|" + (told || alreadyTold() ? 2 : 1));
    }

    private static void onFrame(RenderFrameEvent.Pre event) {
        if (broken || !started || appliedMode != DhPerformanceMode.AUTO) {
            lastFrameNs = 0;
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        long now = System.nanoTime();
        long last = lastFrameNs;
        lastFrameNs = now;
        if (last == 0 || now < sampleFromNs || !realPlay(mc)) return;
        sampler.frame(now - last);
        if (!onTheTrain(mc)) leftTrainThisWindow = true;
    }

    /** On the train itself: riding it, and not inside a dimensional carriage. */
    private static boolean onTheTrain(Minecraft mc) {
        if (mc.player == null || !VersionHudOverlay.ridingTrain()) return false;
        return !ClientPortalRoomDepth.isInsideStructure(mc.player.getX(), mc.player.getY(), mc.player.getZ());
    }

    /** Whether this frame says something about what Distant Horizons costs. */
    private static boolean realPlay(Minecraft mc) {
        if (mc.level == null || mc.isPaused() || mc.screen != null) return false;
        // An unattended test window is never focused; a forced frame rate stands in for that too.
        boolean unattendedTest = DungeonTrain.isDevBuild() && forced(FORCE_FPS_PROPERTY) != null;
        if (!mc.isWindowActive() && !unattendedTest) return false;
        if (CinematicCameraController.isActive() || CinematicPreloadGate.isActive()) return false;
        // Where Distant Horizons is hidden it is not what a slow frame is paying for; once drawing is
        // off there is nothing left to lower either.
        return !state.drawing() || !DistantHorizonsSuppression.hidingForPlace();
    }

    /** The most frames this client can show in a second; 0 when nothing caps it. */
    private static double fpsCap(Minecraft mc) {
        int limit = mc.getWindow().getFramerateLimit();
        double cap = limit >= UNLIMITED_FRAMERATE ? 0 : limit;
        if (mc.options.enableVsync().get()) {
            int refresh = mc.getWindow().getRefreshRate();
            if (refresh > 0) cap = cap > 0 ? Math.min(cap, refresh) : refresh;
        }
        return cap;
    }

    private static DhHardwareGuess.Reason hardwareReason() {
        if (DungeonTrain.isDevBuild() && Boolean.getBoolean(FORCE_WEAK_PROPERTY)) {
            return DhHardwareGuess.Reason.INTEGRATED_GRAPHICS;
        }
        return DhHardwareGuess.reason(renderer(), MachineSpecs.maxHeapBytes(), videoMemoryMb());
    }

    private static String renderer() {
        try {
            String name = GlUtil.getRenderer();
            return name == null ? "" : name;
        } catch (Throwable t) {
            return "";
        }
    }

    /** Total video memory where the driver says (NVIDIA only); AMD reports free memory, not total. */
    private static long videoMemoryMb() {
        try {
            GLCapabilities caps = GL.getCapabilities();
            if (caps.GL_NVX_gpu_memory_info) {
                // GL_GPU_MEMORY_INFO_DEDICATED_VIDMEM_NVX, in kilobytes.
                return GL11.glGetInteger(0x9047) / 1024L;
            }
        } catch (Throwable ignored) {
            // best-effort
        }
        return DhHardwareGuess.VIDEO_MEMORY_UNKNOWN;
    }

    /** What a settled state belongs to: this graphics chip and this Distant Horizons version. */
    private static String machineKey() {
        String dh = ModList.get().getModContainerById("distanthorizons")
            .map(c -> c.getModInfo().getVersion().toString()).orElse("?");
        return (renderer() + "@" + dh).replace('|', '/');
    }

    /** A dev seam's number, or null when it is unset or not a number. */
    private static Double forced(String property) {
        String text = System.getProperty(property);
        if (text == null) return null;
        try {
            return Double.parseDouble(text.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static String oneDecimal(double v) {
        return String.format(java.util.Locale.ROOT, "%.1f", v);
    }

    private static void guarded(Runnable work) {
        try {
            work.run();
        } catch (Throwable t) {
            broken = true;
            DhQualityOverrides.abandon();
            DhPerformanceStatus.set("unavailable (" + t + ")");
            LOGGER.warn("[DungeonTrain] Distant Horizons performance setting stopped; Distant Horizons is left as it is: {}",
                t.toString());
        }
    }

    /**
     * The saved line: {@code machineKey|state|told}, where told is 2 once the chat line was shown.
     */
    record Saved(String machineKey, DhPerformanceLadder.State state, boolean told) {
        static Saved read(String text) {
            if (text == null || text.isEmpty()) return null;
            String[] parts = text.split("\\|");
            if (parts.length != 3) return null;
            DhPerformanceLadder.State state = DhPerformanceLadder.State.decode(parts[1]);
            return state == null ? null : new Saved(parts[0], state, "2".equals(parts[2]));
        }
    }
}
