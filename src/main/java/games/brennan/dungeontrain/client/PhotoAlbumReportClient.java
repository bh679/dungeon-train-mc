package games.brennan.dungeontrain.client;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.advancement.EnchiridionAdvancements;
import games.brennan.dungeontrain.net.DungeonTrainNet;
import games.brennan.dungeontrain.net.EarlierPhotosPacket;
import games.brennan.dungeontrain.net.PhotoAlbumReportPacket;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Tells the server, at login, which mobs this client keeps photos of in each shared mob collection, so
 * ticks copied between them need a photo behind them. See {@code compat/photo/SharedPhotoCriteria}. Also which
 * advancements it keeps photos of from before a reset.
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID, value = Dist.CLIENT)
public final class PhotoAlbumReportClient {

    private static final Logger LOGGER = LogUtils.getLogger();

    private PhotoAlbumReportClient() {}

    @SubscribeEvent
    public static void onLoggingIn(ClientPlayerNetworkEvent.LoggingIn event) {
        try {
            if (Minecraft.getInstance().getConnection() == null) return;
            DungeonTrainNet.sendToServer(new PhotoAlbumReportPacket(report()));
        } catch (Throwable t) {
            LOGGER.debug("[DungeonTrain] photo album report to server failed: {}", t.toString());
        }
        sendEarlier();
    }

    /**
     * Tell the server which advancements have photos from before a reset, so their tiles stay on the screen.
     * Sent at login and whenever an earlier set gains photos.
     */
    static void sendEarlier() {
        try {
            if (Minecraft.getInstance().getConnection() == null) return;
            Set<ResourceLocation> ids = EarnedPhotoPages.withEarlier();
            if (ids.size() > EarlierPhotosPacket.MAX_IDS) {
                LOGGER.warn("[DungeonTrain] {} advancements have earlier photos, more than can be sent", ids.size());
                return;
            }
            DungeonTrainNet.sendToServer(new EarlierPhotosPacket(ids));
        } catch (RuntimeException e) {
            LOGGER.warn("[DungeonTrain] earlier photo report to server failed: {}", e.toString());
        }
    }

    private static Map<String, Set<String>> report() {
        Map<String, Set<String>> out = new LinkedHashMap<>();
        for (String path : EnchiridionAdvancements.SHARED_PHOTO_LISTS) {
            Set<String> ids = new LinkedHashSet<>();
            ResourceLocation album = ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, path);
            // Earlier sets too: a reset on one difficulty put the photos away, but another may still hold the
            // finished collection they earned, and a collection with no photos behind it loses its ticks.
            List<Integer> sets = new ArrayList<>(EarnedPhotos.earlierSets());
            sets.add(EarnedPhotoSets.NOW);
            for (int set : sets) {
                for (EarnedPhotos.Entry e : EarnedPhotos.entries(album, set)) {
                    if (e.id() != null && e.file() != null) ids.add(e.id().toString());
                }
            }
            out.put(path, Set.copyOf(ids));
        }
        return out;
    }
}
