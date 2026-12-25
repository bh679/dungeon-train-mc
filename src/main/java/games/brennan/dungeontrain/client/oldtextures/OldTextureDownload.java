package games.brennan.dungeontrain.client.oldtextures;

import com.mojang.logging.LogUtils;
import games.brennan.discordpresence.config.DiscordPresenceClientConfig;
import net.neoforged.fml.loading.FMLPaths;
import org.slf4j.Logger;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.HexFormat;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Fetches the old Minecraft builds from Mojang, once, and keeps the block textures cut out of them.
 *
 * <p><b>Only with the player's internet consent</b> (the same answer every other download asks for).
 * Without it nothing is requested and the old-version bands keep their modern look.</p>
 *
 * <p>Each build is held in memory, checked against the SHA-1 Mojang publishes for it, read as a zip for
 * its pictures and dropped: the build itself never touches the disk. A failure of any kind leaves that
 * era for the next launch. Textures cut during this session join the game at its next resource load, so
 * nothing reloads under a player mid-ride.</p>
 */
public final class OldTextureDownload {

    private static final Logger LOGGER = LogUtils.getLogger();

    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(20);
    private static final Duration REQUEST_TIMEOUT = Duration.ofMinutes(3);

    /** One run at a time; a second ask while one is going is dropped. */
    private static final AtomicBoolean RUNNING = new AtomicBoolean(false);

    private OldTextureDownload() {}

    /** The store every part of the feature shares: {@code <game dir>/dungeontrain/old_textures}. */
    public static OldTextureStore store() {
        return new OldTextureStore(FMLPaths.GAMEDIR.get().resolve("dungeontrain").resolve("old_textures"));
    }

    /**
     * Fetch whatever is still missing, on a background thread. Safe to call often: it does nothing
     * without consent, while a run is going, or once every era is done.
     */
    public static void checkAsync() {
        if (!hasConsent() || !RUNNING.compareAndSet(false, true)) return;
        Thread thread = new Thread(() -> {
            try {
                fetchMissing(store());
            } finally {
                RUNNING.set(false);
            }
        }, "DungeonTrain-OldTextures");
        thread.setDaemon(true);
        thread.setPriority(Thread.MIN_PRIORITY);
        thread.start();
    }

    private static boolean hasConsent() {
        try {
            return DiscordPresenceClientConfig.isGranted();
        } catch (RuntimeException | LinkageError e) {
            // No answer we can read is not a yes.
            return false;
        }
    }

    static void fetchMissing(OldTextureStore store) {
        HttpClient client = null;
        for (OldTextureEra era : OldTextureEra.values()) {
            try {
                OldTextureTable table = OldTextureTable.load(era);
                if (store.isDone(era, table)) continue;
                if (client == null) {
                    client = HttpClient.newBuilder().connectTimeout(CONNECT_TIMEOUT)
                            .followRedirects(HttpClient.Redirect.NORMAL).build();
                }
                byte[] build = fetch(client, era);
                Map<String, byte[]> pictures = OldTextureCutter.cut(build, table);
                store.save(era, table, pictures);
                LOGGER.info("[DungeonTrain] Old textures ready for {}: {} blocks (shown from the next resource load)",
                        era.token(), pictures.size());
            } catch (IOException | RuntimeException e) {
                LOGGER.warn("[DungeonTrain] Old textures for {} not fetched, will retry next launch: {}",
                        era.token(), e.toString());
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
        }
    }

    /** The build's bytes, verified against the pinned SHA-1. */
    private static byte[] fetch(HttpClient client, OldTextureEra era) throws IOException, InterruptedException {
        HttpRequest request = HttpRequest.newBuilder(URI.create(era.url()))
                .timeout(REQUEST_TIMEOUT).GET().build();
        HttpResponse<InputStream> response = client.send(request, HttpResponse.BodyHandlers.ofInputStream());
        byte[] bytes;
        try (InputStream body = response.body()) {
            if (response.statusCode() != 200) throw new IOException("HTTP " + response.statusCode());
            bytes = body.readNBytes(OldTextureEra.MAX_DOWNLOAD_BYTES + 1);
        }
        if (bytes.length > OldTextureEra.MAX_DOWNLOAD_BYTES) throw new IOException("Download larger than expected");
        if (!sha1(bytes).equals(era.sha1())) throw new IOException("Download does not match Mojang's published hash");
        return bytes;
    }

    static String sha1(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-1").digest(bytes));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-1 is required of every Java runtime", e);
        }
    }
}
