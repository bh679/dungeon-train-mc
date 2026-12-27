package games.brennan.dungeontrain.compat.photo;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.compat.photo.album.AlbumImageHash;
import io.github.mortuusars.exposure.ExposureServer;
import io.github.mortuusars.exposure.data.ColorPalettes;
import io.github.mortuusars.exposure.world.level.storage.ExposureData;
import net.minecraft.server.MinecraftServer;
import org.slf4j.Logger;

import java.net.URI;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Map;

/**
 * The pictures in a stranger's tribute room, sent for as the room stands. A picture is named by the hash of its own
 * pixels, so one that isn't what the room asked for is thrown away. They are kept in this world only, never among the
 * player's own photos.
 */
public final class FoundRoomPhotos {

    private static final Logger LOGGER = LogUtils.getLogger();

    private FoundRoomPhotos() {}

    /** Fetch each of {@code photos} (hash to the relay's name for it) this world hasn't got. Server thread; returns at once. */
    public static void fetch(MinecraftServer server, Map<String, String> photos) {
        String base = DungeonTrain.relayBaseUrl();
        if (base == null || base.isBlank()) return;
        photos.forEach((hash, sha) -> {
            if (!AlbumImageHash.isHash(hash) || !AlbumImageHash.isHash(sha)) return;
            String id = AlbumImageHash.exposureId(hash);
            if (SharedPhotos.peekExposure(server, id).isPresent()) return;
            HttpRequest request = HttpRequest.newBuilder(URI.create(base + "/tribute-rooms/photo/" + sha))
                .timeout(SharedPhotos.REQUEST_TIMEOUT).GET().build();
            SharedPhotos.HTTP.sendAsync(request, HttpResponse.BodyHandlers.ofByteArray()).thenApply(resp -> read(hash, resp))
                .thenAccept(image -> server.execute(() -> save(server, id, image)))
                .exceptionally(e -> {
                    LOGGER.info("[DungeonTrain] tribute room photo not fetched, its frame stays blank: {}", e.toString());
                    return null;
                });
        });
    }

    private static PhotoPngCodec.Decoded read(String hash, HttpResponse<byte[]> resp) {
        if (resp.statusCode() != 200) throw new IllegalStateException("HTTP " + resp.statusCode());
        try {
            PhotoPngCodec.Decoded image = PhotoPngCodec.decode(resp.body());
            if (!hash.equals(AlbumImageHash.of(image.width(), image.height(), image.pixels()))) throw new IllegalStateException("another picture");
            return image;
        } catch (java.io.IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void save(MinecraftServer server, String id, PhotoPngCodec.Decoded image) {
        if (SharedPhotos.peekExposure(server, id).isPresent()) return;
        // Exposure tells every client, so a frame already in view fills in.
        ExposureServer.exposureRepository().save(id, new ExposureData(image.width(), image.height(), image.pixels(),
            ColorPalettes.DEFAULT.location(), ExposureData.Tag.EMPTY));
    }
}
