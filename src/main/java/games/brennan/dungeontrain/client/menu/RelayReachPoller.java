package games.brennan.dungeontrain.client.menu;

import com.mojang.logging.LogUtils;
import games.brennan.discordpresence.config.DiscordPresenceClientConfig;
import games.brennan.dungeontrain.DungeonTrain;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.TitleScreen;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import org.slf4j.Logger;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Keeps {@link RelayReach} current while the title screen is showing: one small {@code GET /ping} when a
 * recheck is due, sent off-thread so no frame waits on it.
 *
 * <p>Asks nothing while the player has internet features off, in a world, or on any other screen.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID, value = Dist.CLIENT)
public final class RelayReachPoller {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** How often (client ticks) the clock is looked at: once a second. */
    private static final int CHECK_TICKS = 20;
    private static final Duration TIMEOUT = Duration.ofSeconds(5);

    private static final HttpClient HTTP = HttpClient.newBuilder()
            .version(HttpClient.Version.HTTP_1_1)
            .connectTimeout(TIMEOUT)
            .build();

    private static final AtomicBoolean IN_FLIGHT = new AtomicBoolean();
    private static int ticks;

    private RelayReachPoller() {}

    /** What the New World button should show right now. Cheap: two field reads. */
    public static RelayReach.State state() {
        return RelayReach.stateOf(RelayReach.reading(), internetAllowed());
    }

    /** The reason that goes with {@link #state()}. */
    public static RelayReach.Reason reason() {
        return RelayReach.reasonOf(state(), RelayReach.cause(), IN_FLIGHT.get());
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        if (++ticks % CHECK_TICKS != 0) return;
        try {
            if (!(Minecraft.getInstance().screen instanceof TitleScreen)) return;
            if (!internetAllowed()) return;
            if (!RelayReach.recheckDue(RelayReach.reading(), System.currentTimeMillis())) return;
            ping();
        } catch (Throwable t) {
            LOGGER.debug("[DungeonTrain] server reach check skipped: {}", t.toString());
        }
    }

    private static void ping() {
        String url = RelayReach.pingUrl(DungeonTrain.relayBaseUrl());
        if (url == null) {
            RelayReach.answered(false);
            return;
        }
        if (!IN_FLIGHT.compareAndSet(false, true)) return;
        try {
            HttpRequest req = HttpRequest.newBuilder(URI.create(url)).timeout(TIMEOUT).GET().build();
            HTTP.sendAsync(req, HttpResponse.BodyHandlers.discarding())
                    .whenComplete((resp, err) -> {
                        boolean ok = err == null && resp.statusCode() / 100 == 2;
                        if (!ok) {
                            LOGGER.debug("[DungeonTrain] server reach check failed: {}",
                                    err != null ? err.toString() : "HTTP " + resp.statusCode());
                        }
                        if (ok) {
                            RelayReach.answered(true);
                            IN_FLIGHT.set(false);
                            return;
                        }
                        // Work out why before the answer lands, so the button never shows a stale reason.
                        NetworkDiagnosis.run().whenComplete((found, diagErr) -> {
                            RelayReach.diagnosed(found);
                            RelayReach.answered(false);
                            IN_FLIGHT.set(false);
                        });
                    });
        } catch (RuntimeException e) {
            IN_FLIGHT.set(false);
            RelayReach.answered(false);
            LOGGER.debug("[DungeonTrain] server reach check could not be sent: {}", e.toString());
        }
    }

    private static boolean internetAllowed() {
        try {
            return DiscordPresenceClientConfig.isGranted();
        } catch (Throwable t) {
            return false;
        }
    }
}
