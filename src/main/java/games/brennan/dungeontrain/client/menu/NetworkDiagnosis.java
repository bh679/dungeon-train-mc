package games.brennan.dungeontrain.client.menu;

import com.mojang.logging.LogUtils;
import org.slf4j.Logger;

import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Enumeration;
import java.util.List;
import java.util.concurrent.CompletableFuture;

/**
 * Works out why the Dungeon Train server could not be reached, for the New World button's hover line: no
 * network on this computer, no internet beyond it, or the internet is fine and only the server is out of
 * reach. Runs only after a failed check, off the game thread, and only for players who allow internet
 * features ({@link RelayReachPoller} asks nothing otherwise).
 *
 * <p>"Is the internet up" is asked of two well-known connectivity-check addresses, one of them reachable
 * from mainland China where the other is blocked; either answering counts. Nothing about the player is
 * sent: both are plain GETs with no body.</p>
 */
final class NetworkDiagnosis {

    private static final Logger LOGGER = LogUtils.getLogger();

    private static final List<String> INTERNET_PROBES = List.of(
            "https://www.google.com/generate_204",
            "http://www.msftconnecttest.com/connecttest.txt");

    /** Gate 2 seam: a comma-separated list of addresses to ask in place of {@link #INTERNET_PROBES}. */
    static final String PROBES_PROPERTY = "dungeontrain.reachProbeUrls";

    private static final Duration TIMEOUT = Duration.ofSeconds(4);

    private static final HttpClient HTTP = HttpClient.newBuilder()
            .version(HttpClient.Version.HTTP_1_1)
            .connectTimeout(TIMEOUT)
            .followRedirects(HttpClient.Redirect.NEVER)
            .build();

    private NetworkDiagnosis() {}

    /** The cause, worked out off-thread. Never completes exceptionally. */
    static CompletableFuture<RelayReach.Cause> run() {
        return CompletableFuture.supplyAsync(NetworkDiagnosis::hasNetwork)
                .thenCompose(hasNetwork -> hasNetwork
                        ? internetAnswers().thenApply(up -> RelayReach.causeOf(true, up))
                        : CompletableFuture.completedFuture(RelayReach.causeOf(false, false)))
                .exceptionally(t -> {
                    LOGGER.debug("[DungeonTrain] network diagnosis failed: {}", t.toString());
                    return RelayReach.Cause.SERVER;
                });
    }

    /**
     * Whether any real network interface is up with a routable address. Tunnels and other virtual
     * interfaces with only link-local addresses do not count. Unknown reads as yes, so a platform quirk
     * can never claim the Wi-Fi is off.
     */
    private static boolean hasNetwork() {
        try {
            Enumeration<NetworkInterface> all = NetworkInterface.getNetworkInterfaces();
            if (all == null) return true;
            while (all.hasMoreElements()) {
                NetworkInterface nic = all.nextElement();
                if (!nic.isUp() || nic.isLoopback() || nic.isVirtual()) continue;
                Enumeration<InetAddress> addresses = nic.getInetAddresses();
                while (addresses.hasMoreElements()) {
                    if (routable(addresses.nextElement())) return true;
                }
            }
            return false;
        } catch (Exception e) {
            LOGGER.debug("[DungeonTrain] could not list network interfaces: {}", e.toString());
            return true;
        }
    }

    /** An address a packet could leave this computer from. Pure. */
    static boolean routable(InetAddress address) {
        return address != null && !address.isLoopbackAddress() && !address.isLinkLocalAddress()
                && !address.isAnyLocalAddress();
    }

    /** True when any probe gets any HTTP answer at all. */
    private static CompletableFuture<Boolean> internetAnswers() {
        List<CompletableFuture<Boolean>> asked = probes().stream().map(NetworkDiagnosis::answers).toList();
        return CompletableFuture.allOf(asked.toArray(CompletableFuture[]::new))
                .thenApply(done -> asked.stream().anyMatch(CompletableFuture::join));
    }

    static List<String> probes() {
        String override = System.getProperty(PROBES_PROPERTY);
        if (override == null || override.isBlank()) return INTERNET_PROBES;
        return java.util.Arrays.stream(override.split(",")).map(String::strip).filter(u -> !u.isEmpty()).toList();
    }

    private static CompletableFuture<Boolean> answers(String url) {
        try {
            HttpRequest req = HttpRequest.newBuilder(URI.create(url)).timeout(TIMEOUT).GET().build();
            return HTTP.sendAsync(req, HttpResponse.BodyHandlers.discarding())
                    .thenApply(resp -> true)
                    .exceptionally(t -> false);
        } catch (RuntimeException e) {
            return CompletableFuture.completedFuture(false);
        }
    }
}
