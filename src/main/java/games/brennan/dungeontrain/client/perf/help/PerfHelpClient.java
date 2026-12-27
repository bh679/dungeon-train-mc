package games.brennan.dungeontrain.client.perf.help;

import com.google.gson.JsonObject;
import com.mojang.logging.LogUtils;
import games.brennan.discordpresence.config.DiscordPresenceClientConfig;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.client.CinematicCameraController;
import games.brennan.dungeontrain.client.CinematicPreloadGate;
import games.brennan.dungeontrain.client.bugresponse.BugResponse;
import games.brennan.dungeontrain.client.bugresponse.LagTips;
import games.brennan.dungeontrain.client.perf.FrameCap;
import games.brennan.dungeontrain.net.DungeonTrainNet;
import games.brennan.dungeontrain.net.PerformanceHelpPacket;
import games.brennan.dungeontrain.perfhelp.PerfHelpEvent;
import games.brennan.dungeontrain.perfhelp.PerfSource;
import games.brennan.dungeontrain.perfhelp.PerfTip;
import net.minecraft.client.Minecraft;
import net.minecraft.client.server.IntegratedServer;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import org.slf4j.Logger;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Feeds {@link PerfHelpWatch} from this client: the messages that give performance advice call {@link #advised},
 * their buttons {@link #clicked}, and real play is timed here. What the watch has to say goes to the server
 * ({@link PerformanceHelpPacket}), which posts it. Nothing is followed for a player who does not allow internet use.
 * Never throws into its callers.
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID, value = Dist.CLIENT)
public final class PerfHelpClient {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** Dev builds only: seconds of play before the follow-up. */
    private static final String FOLLOW_UP_PROPERTY = "dungeontrain.perfhelp.followupSeconds";
    /** Dev builds only: count play in an unfocused window, which an unattended test's always is. */
    private static final String UNFOCUSED_PROPERTY = "dungeontrain.perfhelp.unfocused";

    /** Time in a world before frames count: chunks are still loading. */
    private static final long WARM_UP_NS = 20_000_000_000L;
    /** A gap this long is the machine asleep or the game stopped, not a slow frame. */
    private static final long LONGEST_FRAME_NS = 5_000_000_000L;
    /** Nothing is sent this soon after joining: the server must first hear that the player allows it. */
    private static final long SEND_AFTER_NS = 5_000_000_000L;
    private static final int TICKS_PER_LOOK = 20;
    private static final int LOOKS_PER_SAVE = 60;

    private static final FrameHistory HISTORY = new FrameHistory();
    /** Null until the first world of this game start. */
    @Nullable private static PerfHelpWatch watch;
    private static UUID owner;
    private static long lastFrameNs;
    private static long joinedNs;
    private static int ticks;
    private static int looks;
    private static boolean broken;

    private PerfHelpClient() {}

    // ---- Called by the messages ----

    /** Performance advice was just put in front of the player. */
    public static void advised(PerfSource source, List<PerfTip> tips) {
        guarded(() -> {
            Minecraft mc = Minecraft.getInstance();
            if (!DiscordPresenceClientConfig.isGranted()) return;
            load();
            long now = System.currentTimeMillis();
            int cap = (int) Math.round(FrameCap.current(mc));
            if (watch.advise(source, tips, HISTORY.measure(cap, now), PerfSettingsReader.read(mc), now)) save();
        });
    }

    /** The answer to a lag report was shown: what it suggests is the advice, and nothing is none. */
    public static void advised(PerfSource source, BugResponse.Result result) {
        guarded(() -> {
            List<PerfTip> tips = new ArrayList<>();
            if (result.kind() == BugResponse.Kind.LAG_TIPS) {
                LagTips.applicable(null).forEach(t -> PerfTip.byId(t.id()).ifPresent(tips::add));
            }
            if (result.behind() || result.kind() == BugResponse.Kind.FIXED) tips.add(PerfTip.UPDATE);
            if (!tips.isEmpty()) advised(source, tips);
        });
    }

    /** A button on a tip was pressed, wherever that tip was shown. */
    public static void clicked(String tipId) {
        Optional<PerfTip> tip = PerfTip.byId(tipId);
        guarded(() -> tip.ifPresent(t -> { if (watch != null) watch.click(t, System.currentTimeMillis()); }));
    }

    /** The player turned down what {@code source} suggested. */
    public static void declined(PerfSource source) {
        guarded(() -> { if (watch != null) watch.decline(source, System.currentTimeMillis()); });
    }

    // ---- Watching ----

    @SubscribeEvent
    public static void onLoggingIn(ClientPlayerNetworkEvent.LoggingIn event) {
        guarded(PerfHelpClient::load);
        joinedNs = System.nanoTime();
        lastFrameNs = 0;
    }

    /** Loads on the first call: a message shown as a world opens may come before this class's own login event. */
    private static void load() {
        UUID player = Minecraft.getInstance().getUser().getProfileId();
        if (watch != null && player.equals(owner)) return;
        owner = player;
        JsonObject saved = PerfHelpStore.read(player);
        try {
            watch = saved == null ? fresh() : PerfHelpWatch.fromJson(saved, PerfHelpClient::newId, followUpSeconds());
        } catch (RuntimeException e) {
            LOGGER.warn("[DungeonTrain] Saved performance watch makes no sense, starting afresh: {}", e.toString());
            watch = fresh();
        }
    }

    private static PerfHelpWatch fresh() {
        return new PerfHelpWatch(PerfHelpClient::newId, followUpSeconds());
    }

    private static String newId() {
        return UUID.randomUUID().toString().replace("-", "").substring(0, 16);
    }

    private static int followUpSeconds() {
        Integer seconds = DungeonTrain.isDevBuild() ? Integer.getInteger(FOLLOW_UP_PROPERTY) : null;
        return seconds != null && seconds > 0 ? seconds : PerfHelpWatch.FOLLOW_UP_SECONDS;
    }

    @SubscribeEvent
    public static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        lastFrameNs = 0;
        guarded(() -> { if (watch != null && watch.active()) save(); });
    }

    @SubscribeEvent
    public static void onFrame(RenderFrameEvent.Pre event) {
        long now = System.nanoTime();
        long last = lastFrameNs;
        if (broken || watch == null || now - joinedNs < WARM_UP_NS || !realPlay(Minecraft.getInstance())) {
            lastFrameNs = 0;
            return;
        }
        lastFrameNs = now;
        long took = now - last;
        if (last == 0 || took > LONGEST_FRAME_NS) return;
        HISTORY.frame(took, System.currentTimeMillis());
        watch.frame(took);
    }

    /** Whether this frame says how the game runs: play the player is looking at. */
    private static boolean realPlay(Minecraft mc) {
        if (mc.level == null || mc.player == null || mc.isPaused() || mc.screen != null) return false;
        if (!mc.isWindowActive() && !unfocusedCounts()) return false;
        return !CinematicCameraController.isActive() && !CinematicPreloadGate.isActive();
    }

    private static boolean unfocusedCounts() {
        return DungeonTrain.isDevBuild() && Boolean.getBoolean(UNFOCUSED_PROPERTY);
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        if (broken || watch == null || ++ticks < TICKS_PER_LOOK) return;
        ticks = 0;
        guarded(() -> look(Minecraft.getInstance()));
    }

    /** Once a second. */
    private static void look(Minecraft mc) {
        if (mc.level == null || mc.player == null) return;
        IntegratedServer server = mc.getSingleplayerServer();
        if (server != null && lastFrameNs != 0) {
            double tickMs = server.getAverageTickTimeNanos() / 1_000_000.0;
            HISTORY.tick(tickMs);
            watch.tick(tickMs);
        }
        if (!watch.active()) return;
        watch.look(PerfSettingsReader.read(mc), mc.screen != null, (int) Math.round(FrameCap.current(mc)), System.currentTimeMillis());
        boolean said = send(mc);
        if (said || ++looks >= LOOKS_PER_SAVE) {
            looks = 0;
            save();
        }
    }

    /** Hand over what is waiting, if there is a server to take it. True when something went. */
    private static boolean send(Minecraft mc) {
        if (mc.getConnection() == null || System.nanoTime() - joinedNs < SEND_AFTER_NS) return false;
        List<PerfHelpEvent> events = watch.take();
        for (PerfHelpEvent e : events) {
            LOGGER.info("[DungeonTrain] Performance help: {} {} (watch {})", e.kind(), e.source(), e.watchId());
            DungeonTrainNet.sendToServer(new PerformanceHelpPacket(e));
        }
        return !events.isEmpty();
    }

    private static void save() {
        PerfHelpStore.save(owner, watch.toJson());
    }

    private static void guarded(Runnable work) {
        if (broken) return;
        try {
            work.run();
        } catch (Throwable t) {
            broken = true;
            LOGGER.warn("[DungeonTrain] Following performance advice stopped for this session", t);
        }
    }
}
