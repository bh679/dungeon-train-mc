package games.brennan.dungeontrain.compat.photo.album;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.compat.photo.PhotoPngCodec;
import games.brennan.dungeontrain.player.PlayerRunState;
import games.brennan.dungeontrain.registry.ModDataAttachments;
import games.brennan.ediblebackpacks.registry.ModAttachments;
import io.github.mortuusars.exposure.Exposure;
import io.github.mortuusars.exposure.ExposureServer;
import io.github.mortuusars.exposure.data.ColorPalettes;
import io.github.mortuusars.exposure.world.camera.frame.Frame;
import io.github.mortuusars.exposure.world.item.component.StackedPhotographs;
import io.github.mortuusars.exposure.world.level.storage.ExposureData;
import io.github.mortuusars.exposure.world.level.storage.ExposureIdentifier;
import net.minecraft.core.component.DataComponents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.BundleContents;
import net.minecraft.world.item.component.ItemContainerContents;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.items.ItemStackHandler;
import org.slf4j.Logger;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.function.UnaryOperator;

/**
 * The photos a player carries into another world keep their pictures.
 *
 * <p>A nap saves the player, deletes the world and wakes them in a new one ({@code nap/NapWake}); a
 * keep-inventory death and a difficulty's locker carry the inventory across too. An Exposure photo only
 * names its picture in its world's store, so in the next world it showed blank paper. Before the carry,
 * {@link #keep} saves the picture of every photo carried (inventory, offhand, armour, the Edible
 * Backpacks slots, boxes and bundles inside them) and the run's camera shots on the death photo page,
 * outside any world ({@link StashPhotoStore#carried}), and notes its hash on the photo
 * ({@link KeptPicture}). The photo keeps its own Exposure id. Once the player is in the next world,
 * {@link #lend} writes each noted picture back into that world under the photo's own id, wherever the
 * world does not hold it already.</p>
 *
 * <p>The Ender Chest is kept by {@link StashPhotos}, as before.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class CarriedPhotos {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** Exposure's SavedData name for a picture: {@code ExposureRepository} keeps id {@code x} as {@code "exposures/x"}. */
    private static final String STORAGE_PREFIX = "exposures/";

    /**
     * Photo ids whose picture in a running world was found to be the kept one, with that hash, so a
     * login does not hash the same picture again. Keyed by server, cleared when one stops.
     */
    private static final Map<String, String> VERIFIED = new ConcurrentHashMap<>();

    private CarriedPhotos() {}

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        VERIFIED.clear();
    }

    /** After the nap wake and the keep-inventory carry have put things back: their pictures, lent to this world. */
    @SubscribeEvent(priority = EventPriority.LOW)
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) lend(player);
    }

    /**
     * Before a nap saves {@code player} into a world about to be deleted: the Ender Chest, everything
     * carried and the run's camera shots keep their pictures outside the world.
     */
    public static void keep(ServerPlayer player) {
        MinecraftServer server = player.getServer();
        if (server == null) return;
        StashPhotos.settle(player);
        UnaryOperator<Frame> keep = frame -> keepFrame(server, frame);
        guarded(player, "inventory", () -> mapInventory(player.getInventory(), keep));
        guarded(player, "backpack", () -> mapBackpack(player, keep));
        guarded(player, "run camera shots", () -> mapRunFrames(player, keep));
    }

    /**
     * Before the inventory alone is carried to another world (Free Play's keep-inventory death,
     * {@code PendingInventory}; a difficulty's locker, {@code LoadoutStore}): its photos keep their
     * pictures outside the world. Pair with {@link #lend} once the inventory is back.
     */
    public static void keepInventory(ServerPlayer player) {
        MinecraftServer server = player.getServer();
        if (server == null) return;
        guarded(player, "inventory", () -> mapInventory(player.getInventory(), frame -> keepFrame(server, frame)));
    }

    // ---- keeping ----------------------------------------------------------------------

    /**
     * {@code frame} noting where its picture is kept, or itself when it already does (the kept file is
     * refreshed), when its picture came from an album or the Ender Chest (the stash store keeps it), or when
     * this world does not hold the picture.
     */
    private static Frame keepFrame(MinecraftServer server, Frame frame) {
        Optional<String> album = AlbumPageImages.knownHash(frame);
        if (album.isPresent()) {
            StashPhotos.keepAndLend(server, album.get());
            return frame;
        }
        String id = AlbumPageImages.exposureId(frame);
        if (id.isEmpty()) return frame;
        Optional<String> noted = KeptPicture.hash(frame);
        if (noted.isPresent() && StashPhotoStore.carried().touch(noted.get())) return frame;
        ExposureData data = stored(server, id);
        if (data == null) return frame;
        int[] palette = ColorPalettes.get(server.registryAccess(), data.getPaletteId()).value().colors();
        String hash = AlbumImageHash.of(data.getWidth(), data.getHeight(), data.getPixels());
        try {
            byte[] png = PhotoPngCodec.encode(data.getWidth(), data.getHeight(), data.getPixels(), palette);
            if (!StashPhotoStore.carried().put(hash, png)) return frame;
        } catch (IOException e) {
            LOGGER.warn("[DungeonTrain] Carried photo {} not kept: {}", id, e.toString());
            return frame;
        }
        return KeptPicture.mark(frame, hash, data.getPaletteId(), ColorPalettes.DEFAULT.location());
    }

    private static void mapInventory(Inventory inventory, UnaryOperator<Frame> settle) {
        for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
            ItemStack stack = inventory.getItem(slot);
            if (stack.isEmpty()) continue;
            ItemStack kept = StashPhotos.mapStack(stack, 0, settle);
            if (kept != stack) inventory.setItem(slot, kept);
        }
    }

    private static void mapBackpack(ServerPlayer player, UnaryOperator<Frame> settle) {
        ItemStackHandler items = player.getData(ModAttachments.BACKPACK).items();
        for (int slot = 0; slot < items.getSlots(); slot++) {
            ItemStack stack = items.getStackInSlot(slot);
            if (stack.isEmpty()) continue;
            ItemStack kept = StashPhotos.mapStack(stack, 0, settle);
            if (kept != stack) items.setStackInSlot(slot, kept);
        }
    }

    private static void mapRunFrames(ServerPlayer player, UnaryOperator<Frame> settle) {
        PlayerRunState run = player.getData(ModDataAttachments.PLAYER_RUN_STATE.get());
        List<Frame> frames = run.cameraFrames();
        List<Frame> kept = new ArrayList<>(frames.size());
        boolean changed = false;
        for (Frame frame : frames) {
            Frame k = settle.apply(frame);
            changed |= k != frame;
            kept.add(k);
        }
        if (changed) run.replaceCameraFrames(kept);
    }

    // ---- lending ----------------------------------------------------------------------

    /** Lend this world the picture of every carried photo that notes one and that the world lacks. */
    public static void lend(ServerPlayer player) {
        MinecraftServer server = player.getServer();
        if (server == null) return;
        UnaryOperator<Frame> lend = frame -> lendFrame(server, frame);
        guarded(player, "inventory", () -> mapInventory(player.getInventory(), lend));
        guarded(player, "backpack", () -> mapBackpack(player, lend));
        guarded(player, "run camera shots", () -> mapRunFrames(player, lend));
    }

    /**
     * A nap just woke {@code player}: after lending, drop the run's camera shots whose picture this
     * world still lacks (a nap saved before photos were carried), so the death photo page shows no
     * "photo lost" tiles. Returns how many went.
     */
    public static int dropLostRunFrames(ServerPlayer player) {
        MinecraftServer server = player.getServer();
        if (server == null) return 0;
        lend(player);
        try {
            return player.getData(ModDataAttachments.PLAYER_RUN_STATE.get())
                    .retainCameraFrames(frame -> isPictured(server, frame));
        } catch (RuntimeException e) {
            LOGGER.warn("[DungeonTrain] Lost camera shots of {} not checked: {}", player.getGameProfile().getName(), e.toString());
            return 0;
        }
    }

    /** True unless {@code frame} names a picture this world does not hold. */
    private static boolean isPictured(MinecraftServer server, Frame frame) {
        String id = AlbumPageImages.exposureId(frame);
        return id.isEmpty() || stored(server, id) != null;
    }

    /**
     * {@code frame} with its picture in this world: written under the photo's own id when the world
     * lacks it, or, when the world holds another picture under that id (a shot taken before
     * {@link ExposureIdGuard} could steer it, or one carried in from elsewhere), a copy re-pointed at
     * the kept picture's own id ({@link AlbumImageHash#exposureId}).
     */
    private static Frame lendFrame(MinecraftServer server, Frame frame) {
        Optional<String> album = AlbumPageImages.knownHash(frame);
        if (album.isPresent()) {
            StashPhotos.keepAndLend(server, album.get());
            return frame;
        }
        Optional<String> noted = KeptPicture.hash(frame);
        String id = AlbumPageImages.exposureId(frame);
        if (noted.isEmpty() || id.isEmpty()) return frame;
        String hash = noted.get();
        ExposureData held = stored(server, id);
        if (held != null) {
            return holdsSame(server, id, hash, held) ? frame : repoint(server, frame, id, hash);
        }
        Optional<PhotoPngCodec.Decoded> picture = kept(id, hash);
        if (picture.isEmpty()) return frame;
        try {
            PhotoPngCodec.Decoded decoded = picture.get();
            ExposureServer.exposureRepository().save(id, new ExposureData(decoded.width(), decoded.height(),
                    decoded.pixels(), palette(server, frame), ExposureData.Tag.EMPTY));
            VERIFIED.put(verifiedKey(server, id), hash);
            // The sweep's 7 days run from here: the world may stop before it saves what it was lent.
            StashPhotoStore.carried().touch(hash);
        } catch (RuntimeException e) {
            LOGGER.warn("[DungeonTrain] Carried photo {} could not be lent to this world: {}", id, e.toString());
        }
        return frame;
    }

    /** True when this world's picture under {@code id} is the kept one (remembered, so a login hashes it once). */
    private static boolean holdsSame(MinecraftServer server, String id, String hash, ExposureData held) {
        String key = verifiedKey(server, id);
        if (hash.equals(VERIFIED.get(key))) return true;
        boolean same = hash.equals(AlbumImageHash.of(held.getWidth(), held.getHeight(), held.getPixels()));
        if (same) VERIFIED.put(key, hash);
        return same;
    }

    /** The world holds another picture under {@code id}: the photo moves to its kept picture's own id. */
    private static Frame repoint(MinecraftServer server, Frame frame, String id, String hash) {
        Optional<byte[]> png = keptPng(hash);
        if (png.isEmpty()) {
            LOGGER.warn("[DungeonTrain] Carried photo {} shares its id with another picture and has none kept", id);
            return frame;
        }
        try {
            PhotoPngCodec.Decoded decoded = PhotoPngCodec.decode(png.get());
            // The Ender Chest's store keeps it from here on, as for any photo on a kept picture's id.
            if (!StashPhotoStore.get().has(hash) && !StashPhotoStore.get().put(hash, png.get())) return frame;
            AlbumPictureCache.get().put(hash, decoded);
            StashPhotos.lend(server, hash);
            LOGGER.info("[DungeonTrain] Carried photo {} shares its id with another picture in this world, moved to {}",
                    id, AlbumImageHash.exposureId(hash));
            return frame.toMutable().setIdentifier(ExposureIdentifier.id(AlbumImageHash.exposureId(hash))).toImmutable();
        } catch (IOException | RuntimeException e) {
            LOGGER.warn("[DungeonTrain] Carried photo {} not moved off a shared id: {}", id, e.toString());
            return frame;
        }
    }

    private static Optional<byte[]> keptPng(String hash) {
        return StashPhotoStore.carried().image(hash).or(() -> StashPhotoStore.get().image(hash));
    }

    private static Optional<PhotoPngCodec.Decoded> kept(String id, String hash) {
        Optional<byte[]> png = keptPng(hash);
        if (png.isEmpty()) {
            LOGGER.warn("[DungeonTrain] Carried photo {} has no kept picture", id);
            return Optional.empty();
        }
        try {
            return Optional.of(PhotoPngCodec.decode(png.get()));
        } catch (IOException | RuntimeException e) {
            LOGGER.warn("[DungeonTrain] Carried photo {} kept picture unreadable: {}", id, e.toString());
            return Optional.empty();
        }
    }

    private static String verifiedKey(MinecraftServer server, String id) {
        return System.identityHashCode(server) + "/" + id;
    }

    /** The photo's own palette when this world has it, else Exposure's default. */
    private static ResourceLocation palette(MinecraftServer server, Frame frame) {
        ResourceLocation fallback = ColorPalettes.DEFAULT.location();
        Optional<ResourceLocation> noted = KeptPicture.palette(frame);
        if (noted.isEmpty()) return fallback;
        try {
            return ColorPalettes.get(server.registryAccess(), noted.get()).unwrapKey()
                    .filter(key -> key.location().equals(noted.get()))
                    .map(key -> noted.get())
                    .orElse(fallback);
        } catch (RuntimeException e) {
            return fallback;
        }
    }

    /** This world's picture for {@code id}, unsaved ones included; null when it has none. Logs nothing when absent. */
    static ExposureData stored(MinecraftServer server, String id) {
        return server.overworld().getDataStorage().get(ExposureData.factory(), STORAGE_PREFIX + id);
    }

    /** Every photograph frame in {@code stack}: its own, a stack's pages, a box's or bundle's contents. */
    static void forEachFrame(ItemStack stack, int depth, Consumer<Frame> action) {
        if (stack.isEmpty() || depth > 4) return;
        ItemContainerContents box = stack.get(DataComponents.CONTAINER);
        if (box != null) box.stream().forEach(inner -> forEachFrame(inner, depth + 1, action));
        BundleContents bundle = stack.get(DataComponents.BUNDLE_CONTENTS);
        if (bundle != null) bundle.items().forEach(inner -> forEachFrame(inner, depth + 1, action));
        StackedPhotographs stacked = stack.get(Exposure.DataComponents.STACKED_PHOTOGRAPHS);
        if (stacked != null) stacked.photographs().forEach(inner -> forEachFrame(inner, depth + 1, action));
        Frame frame = stack.get(Exposure.DataComponents.PHOTOGRAPH_FRAME);
        if (frame != null) action.accept(frame);
    }

    /** Runs one part, so a failure in it costs only that part's pictures. */
    private static void guarded(ServerPlayer player, String part, Runnable work) {
        try {
            work.run();
        } catch (RuntimeException e) {
            LOGGER.warn("[DungeonTrain] Photos in {} of {} not handled: {}", part, player.getGameProfile().getName(), e.toString());
        }
    }
}
