package games.brennan.dungeontrain.compat.photo.album;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.compat.photo.PhotoCdn;
import games.brennan.dungeontrain.compat.photo.PhotoPngCodec;
import games.brennan.dungeontrain.event.SharedBookGate;
import games.brennan.dungeontrain.net.relay.RelayConnection;
import net.minecraft.server.MinecraftServer;
import org.slf4j.Logger;

import java.io.IOException;
import java.net.http.HttpClient;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Brings back an album picture this computer holds nowhere: asked of the relay by its hash, kept in
 * {@link StashPhotoStore} and lent to the world, where Exposure tells every client to draw it again.
 *
 * <p>For albums stashed before their pictures were kept outside the world, and for ones that reached
 * this world some other way. The relay serves a picture while an album still names it, so one whose
 * owner has since swapped it out stays blank.</p>
 */
final class AlbumPictureRescue {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** How long after a failed request (not a "no such picture") the same picture may be asked for again. */
    static final long RETRY_MS = 60_000;

    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(10);
    private static final RelayConnection RELAY = new RelayConnection("album pictures", REQUEST_TIMEOUT);

    /** One at a time: a chest of old albums is dozens of pictures, and none of them is urgent. */
    private static final ExecutorService WORKER = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "DungeonTrain-AlbumRescue");
        thread.setDaemon(true);
        return thread;
    });

    private static final Asks ASKS = new Asks();

    private AlbumPictureRescue() {}

    /** Which pictures may be asked for now. Cleared when the world stops. */
    static final class Asks {

        /** Hash to when it may be asked for again; {@link Long#MAX_VALUE} while on its way or known gone. */
        private final Map<String, Long> notBefore = new HashMap<>();

        /** True when {@code hash} may be asked for at {@code nowMs}; it then counts as on its way. */
        synchronized boolean begin(String hash, long nowMs) {
            if (!AlbumImageHash.isHash(hash) || nowMs < notBefore.getOrDefault(hash, Long.MIN_VALUE)) return false;
            notBefore.put(hash, Long.MAX_VALUE);
            return true;
        }

        /** The request failed without an answer about the picture: it may be asked for again later. */
        synchronized void failed(String hash, long nowMs) {
            notBefore.put(hash, nowMs + RETRY_MS);
        }

        synchronized void clear() {
            notBefore.clear();
        }
    }

    static void clear() {
        ASKS.clear();
    }

    /** Server thread: fetch {@code hash} in the background, unless it was already asked for. */
    static void request(MinecraftServer server, String hash) {
        if (!SharedBookGate.canDiscover() || !ASKS.begin(hash, System.currentTimeMillis())) return;
        WORKER.execute(() -> fetch(server, hash));
    }

    private static void fetch(MinecraftServer server, String hash) {
        if (!server.isRunning()) return;
        try {
            HttpResponse<byte[]> answer = download(hash);
            if (answer.statusCode() == 404) {
                LOGGER.info("[DungeonTrain] Album picture {} is no longer on the relay", hash);
                return;
            }
            if (answer.statusCode() != 200) throw new IOException("relay answered " + answer.statusCode());
            PhotoPngCodec.Decoded picture = verified(hash, answer.body())
                    .orElseThrow(() -> new IOException("not the picture asked for"));
            if (!StashPhotoStore.get().put(hash, answer.body())) throw new IOException("not written");
            AlbumPictureCache.get().put(hash, picture);
            if (server.isRunning()) server.execute(() -> StashPhotos.lend(server, hash));
            LOGGER.info("[DungeonTrain] Album picture {} fetched again from the relay", hash);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (IOException | RuntimeException e) {
            ASKS.failed(hash, System.currentTimeMillis());
            LOGGER.debug("[DungeonTrain] Album picture {} not fetched again: {}", hash, e.toString());
        }
    }

    private static HttpResponse<byte[]> download(String hash) throws IOException, InterruptedException {
        String url = DungeonTrain.relayBaseUrl() + PlayerAlbums.IMAGE_PATH + "/" + hash;
        HttpClient http = RELAY.acquire();
        try {
            return PhotoCdn.send(http, null, url, REQUEST_TIMEOUT);
        } finally {
            RELAY.release();
        }
    }

    /** The picture in {@code png}, when it really is the one {@code hash} names. */
    static Optional<PhotoPngCodec.Decoded> verified(String hash, byte[] png) throws IOException {
        PhotoPngCodec.Decoded picture = PhotoPngCodec.decode(png);
        return hash.equals(AlbumImageHash.of(picture.width(), picture.height(), picture.pixels()))
                ? Optional.of(picture) : Optional.empty();
    }
}
