package games.brennan.dungeontrain.compat.photo.album;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.compat.photo.PhotoPngCodec;
import io.github.mortuusars.exposure.Exposure;
import io.github.mortuusars.exposure.ExposureServer;
import io.github.mortuusars.exposure.world.camera.frame.Frame;
import io.github.mortuusars.exposure.world.item.component.StackedPhotographs;
import io.github.mortuusars.exposure.world.level.storage.ExposureData;
import io.github.mortuusars.exposure.world.level.storage.ExposureIdentifier;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.PlayerEnderChestContainer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.BundleContents;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerContainerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import org.slf4j.Logger;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.stream.Stream;

/**
 * Photographs in an Ender Chest keep their pictures from one run to the next.
 *
 * <p>EnderChestPersistence carries the chest into every new world, but an Exposure photograph only
 * names a picture in its <em>old</em> world's store ({@code data/exposures/<id>.dat}), so in the new
 * world it showed blank paper. Same cure as albums ({@link AlbumWorldBridge}): before ECP writes the
 * chest, each photo's picture is kept outside any world ({@link StashPhotoStore}) and the photo is
 * re-pointed at {@link AlbumImageHash#exposureId}; after ECP restores the chest, those pictures are
 * lent to the new world. Photographer and capture details on the stack are kept — only the picture's
 * name changes.</p>
 *
 * <p>Photos stashed before this existed are recovered from any other world in {@code saves/} that
 * still holds their picture (singleplayer only). A photo whose picture is nowhere stays as it is.</p>
 *
 * <p>A nap carries the player's inventory into a new world the same way, and deletes the old one, so
 * {@code NapService} has the carried photos kept too ({@link #keepCarried}) before it saves the player,
 * and login lends their pictures to the woken world. Inventory photos are re-pointed only then, not on
 * every save, so photos in use keep their own id during play.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class StashPhotos {

    private static final Logger LOGGER = LogUtils.getLogger();

    /**
     * Exposure ids already looked for in other worlds — {@code saves/} is listed once per id per
     * world. Not a "missing" list: a fresh photo's picture can still be on its way up from the
     * client, so reading this world's store is always tried again.
     */
    private static final Set<String> searched = ConcurrentHashMap.newKeySet();

    /** How deep boxes and bundles are looked into (a bundle in a box in a bundle, …). */
    private static final int MAX_DEPTH = 4;

    private StashPhotos() {}

    // ---- lifecycle ------------------------------------------------------------------

    /**
     * After ECP restores the chest (it runs at NORMAL): lend its pictures to this world. The inventory
     * too, for a player woken from a nap: its photos were kept and re-pointed when they napped.
     */
    @SubscribeEvent(priority = EventPriority.LOW)
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        settle(player);
        lendCarried(player);
    }

    /**
     * Before a nap saves the player into a world that is about to be deleted: every photo they carry
     * (Ender Chest and inventory) keeps its picture outside the world and is re-pointed at it, so the
     * woken life still shows it.
     */
    public static void keepCarried(ServerPlayer player) {
        settle(player);
        settleInventory(player);
    }

    /** Covers ECP swapping in another slot's chest mid-session (game mode, Free Play, difficulty). */
    @SubscribeEvent
    public static void onOpen(PlayerContainerEvent.Open event) {
        if (event.getEntity() instanceof ServerPlayer player && isEnderChest(player, event.getContainer())) settle(player);
    }

    @SubscribeEvent
    public static void onClose(PlayerContainerEvent.Close event) {
        if (event.getEntity() instanceof ServerPlayer player && isEnderChest(player, event.getContainer())) settle(player);
    }

    /** Before ECP checkpoints the chest (autosave, /save-all, logout save). */
    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onSave(PlayerEvent.SaveToFile event) {
        if (event.getEntity() instanceof ServerPlayer player) settle(player);
    }

    /** Before ECP's logout save. */
    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) settle(player);
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        searched.clear();
    }

    private static boolean isEnderChest(ServerPlayer player, Object menu) {
        return menu instanceof ChestMenu chest && chest.getContainer() == player.getEnderChestInventory();
    }

    // ---- the chest ------------------------------------------------------------------

    /** Every photo in the player's Ender Chest, boxes and bundles included: kept outside the world, and shown in this one. */
    static void settle(ServerPlayer player) {
        MinecraftServer server = player.getServer();
        if (server == null) return;
        PlayerEnderChestContainer chest = player.getEnderChestInventory();
        try {
            for (int slot = 0; slot < chest.getContainerSize(); slot++) {
                ItemStack stack = chest.getItem(slot);
                if (stack.isEmpty()) continue;
                ItemStack settled = settleStack(server, stack, 0);
                if (settled != stack) chest.setItem(slot, settled);
            }
        } catch (RuntimeException e) {
            LOGGER.warn("[DungeonTrain] Ender Chest photos of {} not kept: {}", player.getGameProfile().getName(), e.toString());
        }
    }

    // ---- the inventory --------------------------------------------------------------

    /** Every photo the player carries (main, armour, offhand; boxes and bundles included), kept and re-pointed. */
    static void settleInventory(ServerPlayer player) {
        MinecraftServer server = player.getServer();
        if (server == null) return;
        Inventory inventory = player.getInventory();
        try {
            for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
                ItemStack stack = inventory.getItem(slot);
                if (stack.isEmpty()) continue;
                ItemStack settled = settleStack(server, stack, 0);
                if (settled != stack) inventory.setItem(slot, settled);
            }
        } catch (RuntimeException e) {
            LOGGER.warn("[DungeonTrain] Carried photos of {} not kept: {}", player.getGameProfile().getName(), e.toString());
        }
    }

    /**
     * Lend this world the pictures of the carried photos that were already kept (re-pointed at a hash);
     * photos still on their own id are left alone, so a live run's photos are not re-pointed on login.
     */
    private static void lendCarried(ServerPlayer player) {
        MinecraftServer server = player.getServer();
        if (server == null) return;
        Inventory inventory = player.getInventory();
        try {
            for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
                forEachPhoto(inventory.getItem(slot), 0, photo ->
                        AlbumPageImages.knownHash(photo).ifPresent(hash -> lend(server, hash)));
            }
        } catch (RuntimeException e) {
            LOGGER.warn("[DungeonTrain] Carried photos of {} not shown: {}", player.getGameProfile().getName(), e.toString());
        }
    }

    /** Every photograph in {@code stack}: itself, a stack's pages, a box's or bundle's contents. */
    private static void forEachPhoto(ItemStack stack, int depth, Consumer<ItemStack> action) {
        if (stack.isEmpty() || depth > MAX_DEPTH) return;
        ItemContainerContents box = stack.get(DataComponents.CONTAINER);
        if (box != null) box.stream().forEach(inner -> forEachPhoto(inner, depth + 1, action));
        BundleContents bundle = stack.get(DataComponents.BUNDLE_CONTENTS);
        if (bundle != null) bundle.items().forEach(inner -> forEachPhoto(inner, depth + 1, action));
        StackedPhotographs stacked = stack.get(Exposure.DataComponents.STACKED_PHOTOGRAPHS);
        if (stacked != null) stacked.photographs().forEach(action);
        if (stack.has(Exposure.DataComponents.PHOTOGRAPH_FRAME)) action.accept(stack);
    }

    /**
     * {@code stack} itself when nothing changed, else a re-pointed copy. Looks inside shulker boxes
     * and bundles too — a photo stashed in a box in the chest crosses worlds just the same.
     */
    private static ItemStack settleStack(MinecraftServer server, ItemStack stack, int depth) {
        if (stack.isEmpty() || depth > MAX_DEPTH) return stack;
        ItemStack out = settleBox(server, settleBundle(server, stack, depth), depth);
        if (out != stack) return out;
        StackedPhotographs stacked = stack.get(Exposure.DataComponents.STACKED_PHOTOGRAPHS);
        if (stacked != null && !stacked.isEmpty()) {
            List<ItemStack> photos = stacked.photographs();
            List<ItemStack> settled = new ArrayList<>(photos.size());
            boolean changed = false;
            for (ItemStack photo : photos) {
                ItemStack s = settlePhoto(server, photo);
                changed |= s != photo;
                settled.add(s);
            }
            if (!changed) return stack;
            ItemStack copy = stack.copy();
            copy.set(Exposure.DataComponents.STACKED_PHOTOGRAPHS, new StackedPhotographs(settled));
            return copy;
        }
        return stack.has(Exposure.DataComponents.PHOTOGRAPH_FRAME) ? settlePhoto(server, stack) : stack;
    }

    /** A shulker box's contents settled, slot order kept. */
    private static ItemStack settleBox(MinecraftServer server, ItemStack stack, int depth) {
        ItemContainerContents box = stack.get(DataComponents.CONTAINER);
        if (box == null) return stack;
        List<ItemStack> items = new ArrayList<>();
        boolean changed = false;
        for (ItemStack inner : box.stream().toList()) {
            ItemStack next = settleStack(server, inner, depth + 1);
            changed |= next != inner;
            items.add(next == inner ? inner.copy() : next);
        }
        if (!changed) return stack;
        ItemStack copy = stack.copy();
        copy.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(items));
        return copy;
    }

    /** A bundle's contents settled, order kept. */
    private static ItemStack settleBundle(MinecraftServer server, ItemStack stack, int depth) {
        BundleContents bundle = stack.get(DataComponents.BUNDLE_CONTENTS);
        if (bundle == null) return stack;
        List<ItemStack> items = new ArrayList<>();
        boolean changed = false;
        for (ItemStack inner : bundle.items()) {
            ItemStack next = settleStack(server, inner, depth + 1);
            changed |= next != inner;
            items.add(next == inner ? inner.copy() : next);
        }
        if (!changed) return stack;
        ItemStack copy = stack.copy();
        copy.set(DataComponents.BUNDLE_CONTENTS, new BundleContents(items));
        return copy;
    }

    private static ItemStack settlePhoto(MinecraftServer server, ItemStack photo) {
        Optional<String> known = AlbumPageImages.knownHash(photo);
        if (known.isPresent()) {
            lend(server, known.get());
            return photo;
        }
        String id = AlbumPageImages.exposureId(photo);
        if (id.isEmpty()) return photo;
        if (searched.add(id)) recover(server, id);
        Optional<AlbumPageImages.Picture> read = AlbumPageImages.read(server, photo);
        if (read.isEmpty()) return photo;
        AlbumPageImages.Picture picture = read.get();
        String hash = picture.hash();
        if (!keep(hash, picture)) return photo;
        PhotoPngCodec.Decoded decoded = new PhotoPngCodec.Decoded(picture.width(), picture.height(), picture.pixels());
        AlbumPictureCache.get().put(hash, decoded);
        if (!AlbumWorldBridge.lend(server, hash, () -> Optional.of(decoded))) return photo;
        return repointed(photo, hash);
    }

    private static boolean keep(String hash, AlbumPageImages.Picture picture) {
        StashPhotoStore store = StashPhotoStore.get();
        if (store.has(hash)) return true;
        try {
            return store.put(hash, picture.png());
        } catch (IOException e) {
            LOGGER.warn("[DungeonTrain] Stashed photo {} not encoded: {}", hash, e.toString());
            return false;
        }
    }

    private static ItemStack repointed(ItemStack photo, String hash) {
        ItemStack copy = photo.copy();
        Frame frame = copy.getOrDefault(Exposure.DataComponents.PHOTOGRAPH_FRAME, Frame.EMPTY);
        Frame pointed = frame.toMutable().setIdentifier(ExposureIdentifier.id(AlbumImageHash.exposureId(hash))).toImmutable();
        copy.set(Exposure.DataComponents.PHOTOGRAPH_FRAME, pointed);
        copy.set(Exposure.DataComponents.PHOTOGRAPH_TYPE, pointed.type());
        return copy;
    }

    // ---- pictures in and out of worlds ---------------------------------------------

    /** Lend a kept picture to this world: from memory, the stash store, or an album. */
    private static void lend(MinecraftServer server, String hash) {
        AlbumWorldBridge.lend(server, hash, () -> AlbumPictureCache.get().picture(hash).or(() ->
                StashPhotoStore.get().image(hash).or(() -> AlbumStore.get().image(hash)).flatMap(png -> {
                    try {
                        PhotoPngCodec.Decoded decoded = PhotoPngCodec.decode(png);
                        AlbumPictureCache.get().put(hash, decoded);
                        return Optional.of(decoded);
                    } catch (IOException e) {
                        LOGGER.warn("[DungeonTrain] Stashed photo {} unreadable: {}", hash, e.toString());
                        return Optional.empty();
                    }
                })));
    }

    /**
     * A photo stashed before pictures were kept: if this world lacks its picture, copy it in from
     * any other world on this computer that still has it. Singleplayer only — a dedicated server's
     * other worlds are not the player's.
     */
    private static void recover(MinecraftServer server, String id) {
        if (server.isDedicatedServer()) return;
        Path world = server.getWorldPath(LevelResource.ROOT).toAbsolutePath().normalize();
        if (Files.exists(exposureFile(world, id))) return;
        Path saves = world.getParent();
        if (saves == null || !Files.isDirectory(saves)) return;
        try (Stream<Path> worlds = Files.list(saves)) {
            Optional<Path> found = worlds.filter(Files::isDirectory)
                    .filter(dir -> !dir.toAbsolutePath().normalize().equals(world))
                    .map(dir -> exposureFile(dir, id))
                    .filter(Files::isRegularFile)
                    .findFirst();
            if (found.isEmpty()) return;
            CompoundTag root = NbtIo.readCompressed(found.get(), NbtAccounter.unlimitedHeap());
            ExposureData data = ExposureData.load(root.getCompound("data"), server.registryAccess());
            ExposureServer.exposureRepository().save(id, data);
            LOGGER.info("[DungeonTrain] Recovered stashed photo {} from {}", id, found.get().getParent().getParent().getParent());
        } catch (IOException | RuntimeException e) {
            LOGGER.warn("[DungeonTrain] Stashed photo {} not recovered: {}", id, e.toString());
        }
    }

    private static Path exposureFile(Path world, String id) {
        return world.resolve("data").resolve("exposures").resolve(id + ".dat");
    }
}
