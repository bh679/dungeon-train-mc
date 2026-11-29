package games.brennan.dungeontrain.compat.photo.album;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.player.PlayerRunState;
import games.brennan.dungeontrain.registry.ModDataAttachments;
import games.brennan.ediblebackpacks.registry.ModAttachments;
import io.github.mortuusars.exposure.Exposure;
import io.github.mortuusars.exposure.world.camera.frame.Frame;
import io.github.mortuusars.exposure.world.item.component.StackedPhotographs;
import net.minecraft.core.component.DataComponents;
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
import net.neoforged.neoforge.items.ItemStackHandler;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * The photos a player carries through a nap keep their pictures.
 *
 * <p>A nap saves the player, deletes the world, and wakes them in a new one ({@code nap/NapWake}). An
 * Exposure photo only names its picture in the old world's store, so the woken life's photos showed
 * blank paper. Before the nap saves the player, {@link #keep} gives every photo they carry (inventory,
 * offhand, armour, the Edible Backpacks slots, boxes and bundles inside them) and the run's camera
 * shots on the death photo page the same cure as an Ender Chest photo ({@link StashPhotos}): the picture
 * is kept outside any world and the photo re-pointed at it. On login, pictures already kept are lent to
 * the world.</p>
 *
 * <p>Re-pointing happens only at the nap, never on a save or login, so the photos of a live run keep
 * their own Exposure ids while it is played.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class CarriedPhotos {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** How deep boxes and bundles are looked into, as {@link StashPhotos} does. */
    private static final int MAX_DEPTH = 4;

    private CarriedPhotos() {}

    /** A woken player (the nap wake restored their run state before this): their kept pictures, lent to this world. */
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
        guarded(player, "inventory", () -> keepInventory(server, player.getInventory()));
        guarded(player, "backpack", () -> keepBackpack(server, player));
        guarded(player, "run camera shots", () -> keepRunFrames(server, player));
    }

    /**
     * Before the inventory alone is carried to another world (Free Play's keep-inventory death,
     * {@code PendingInventory}; a difficulty's locker, {@code LoadoutStore}): its photos keep their
     * pictures outside the world. Pair with {@link #lend} once the inventory is back.
     */
    public static void keepInventory(ServerPlayer player) {
        MinecraftServer server = player.getServer();
        if (server == null) return;
        guarded(player, "inventory", () -> keepInventory(server, player.getInventory()));
    }

    // ---- keeping ----------------------------------------------------------------------

    private static void keepInventory(MinecraftServer server, Inventory inventory) {
        for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
            ItemStack stack = inventory.getItem(slot);
            if (stack.isEmpty()) continue;
            ItemStack kept = StashPhotos.settleStack(server, stack, 0);
            if (kept != stack) inventory.setItem(slot, kept);
        }
    }

    private static void keepBackpack(MinecraftServer server, ServerPlayer player) {
        ItemStackHandler items = player.getData(ModAttachments.BACKPACK).items();
        for (int slot = 0; slot < items.getSlots(); slot++) {
            ItemStack stack = items.getStackInSlot(slot);
            if (stack.isEmpty()) continue;
            ItemStack kept = StashPhotos.settleStack(server, stack, 0);
            if (kept != stack) items.setStackInSlot(slot, kept);
        }
    }

    private static void keepRunFrames(MinecraftServer server, ServerPlayer player) {
        PlayerRunState run = player.getData(ModDataAttachments.PLAYER_RUN_STATE.get());
        List<Frame> frames = run.cameraFrames();
        List<Frame> kept = new ArrayList<>(frames.size());
        boolean changed = false;
        for (Frame frame : frames) {
            Frame k = StashPhotos.settleFrame(server, frame);
            changed |= k != frame;
            kept.add(k);
        }
        if (changed) run.replaceCameraFrames(kept);
    }

    // ---- lending ----------------------------------------------------------------------

    /** Lend this world every carried picture that was kept at a nap; photos on their own id are left alone. */
    public static void lend(ServerPlayer player) {
        MinecraftServer server = player.getServer();
        if (server == null) return;
        Consumer<Frame> lendKept = frame -> AlbumPageImages.knownHash(frame).ifPresent(hash -> StashPhotos.lend(server, hash));
        guarded(player, "inventory", () -> {
            Inventory inventory = player.getInventory();
            for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
                forEachFrame(inventory.getItem(slot), 0, lendKept);
            }
        });
        guarded(player, "backpack", () -> {
            ItemStackHandler items = player.getData(ModAttachments.BACKPACK).items();
            for (int slot = 0; slot < items.getSlots(); slot++) forEachFrame(items.getStackInSlot(slot), 0, lendKept);
        });
        guarded(player, "run camera shots", () ->
                player.getData(ModDataAttachments.PLAYER_RUN_STATE.get()).cameraFrames().forEach(lendKept));
    }

    /** Every photograph frame in {@code stack}: its own, a stack's pages, a box's or bundle's contents. */
    static void forEachFrame(ItemStack stack, int depth, Consumer<Frame> action) {
        if (stack.isEmpty() || depth > MAX_DEPTH) return;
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
