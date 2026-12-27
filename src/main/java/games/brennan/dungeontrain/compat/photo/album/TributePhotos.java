package games.brennan.dungeontrain.compat.photo.album;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.compat.photo.CarriagePhotos;
import io.github.mortuusars.exposure.world.camera.frame.Frame;
import io.github.mortuusars.exposure.world.level.storage.ExposureIdentifier;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import org.slf4j.Logger;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Photos left in a tribute room or a Tribute Chest keep their pictures.
 *
 * <p>Both outlive the world, and an Exposure photo only names a picture its world holds, so in the next
 * world they showed blank paper. <em>Settling</em> a photo keeps its picture outside any world, shows it in
 * this one, and points the photo at the kept picture, exactly as {@link StashPhotos} does for the Ender
 * Chest. It is done as a room or chest is stored, and again as it is brought back.</p>
 *
 * <p>Settling the same photo always gives the same photo, so items compared with one another (what a run may
 * take back out of its Tribute Chest) still match as long as all of them are settled. Server thread only.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class TributePhotos {

    private static final Logger LOGGER = LogUtils.getLogger();

    /**
     * The kept picture of each photo id this world has settled, so a room saved again and again reads and
     * hashes each picture once. Cleared when the world stops: another world may use the id for another picture.
     */
    private static final Map<String, String> KEPT = new ConcurrentHashMap<>();

    private TributePhotos() {}

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        KEPT.clear();
    }

    /** {@code blocks} (a captured room, or the changed part of one) with every photo in it settled. Not changed itself. */
    public static CompoundTag settle(MinecraftServer server, CompoundTag blocks) {
        if (server == null) return blocks;
        try {
            return CarriagePhotos.mapPhotos(blocks, server.registryAccess(), photo -> settle(server, photo));
        } catch (RuntimeException e) {
            LOGGER.warn("[DungeonTrain] Tribute room photos not kept: {}", e.toString());
            return blocks;
        }
    }

    /**
     * A saved room's {@code blocks} about to be stood in this world: its photos settled, and the pictures of
     * found photos that are on this computer no more sent for from the relay.
     */
    public static CompoundTag show(MinecraftServer server, CompoundTag blocks) {
        if (server == null || !CarriagePhotos.holdsPhotos(blocks)) return blocks;
        CompoundTag settled = settle(server, blocks);
        try {
            return CarriagePhotos.adopt(settled, List.of(), server, server.registryAccess());
        } catch (RuntimeException e) {
            LOGGER.warn("[DungeonTrain] Tribute room photos not asked of the relay: {}", e.toString());
            return settled;
        }
    }

    /** {@code stack} with every photo it is or holds settled; itself when none changed. */
    public static ItemStack settle(MinecraftServer server, ItemStack stack) {
        if (server == null || stack.isEmpty()) return stack;
        try {
            return StashPhotos.mapStack(stack, 0, frame -> settle(server, frame));
        } catch (RuntimeException e) {
            LOGGER.warn("[DungeonTrain] Tribute Chest photo not kept: {}", e.toString());
            return stack;
        }
    }

    /** Every photo {@code player} carries, settled: what they are about to put in matches what is stored. */
    public static void settleInventory(ServerPlayer player) {
        MinecraftServer server = player.getServer();
        if (server == null) return;
        try {
            CarriedPhotos.mapInventory(player.getInventory(), frame -> settle(server, frame));
        } catch (RuntimeException e) {
            LOGGER.warn("[DungeonTrain] Photos carried by {} not kept: {}", player.getGameProfile().getName(), e.toString());
        }
    }

    private static Frame settle(MinecraftServer server, Frame frame) {
        // One carried here through a nap or a visit may note a picture this world was never lent.
        Frame lent = CarriedPhotos.lendFrame(server, frame);
        if (AlbumPageImages.knownHash(lent).isPresent()) return StashPhotos.settleFrame(server, lent);
        String id = AlbumPageImages.exposureId(lent);
        String kept = id.isEmpty() ? null : KEPT.get(id);
        if (kept != null && StashPhotos.lend(server, kept)) return pointedAt(lent, kept);
        Frame settled = StashPhotos.settleFrame(server, lent);
        Optional<String> hash = AlbumPageImages.knownHash(settled);
        if (!id.isEmpty() && hash.isPresent()) KEPT.put(id, hash.get());
        return settled;
    }

    private static Frame pointedAt(Frame frame, String hash) {
        return frame.toMutable().setIdentifier(ExposureIdentifier.id(AlbumImageHash.exposureId(hash))).toImmutable();
    }
}
