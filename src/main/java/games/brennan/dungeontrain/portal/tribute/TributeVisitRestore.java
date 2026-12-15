package games.brennan.dungeontrain.portal.tribute;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.compat.EnderChestLockBridge;
import games.brennan.dungeontrain.compat.photo.album.CarriedPhotos;
import games.brennan.dungeontrain.event.RespawnDimensionEvents;
import games.brennan.dungeontrain.market.MarketSave;
import games.brennan.dungeontrain.tribute.TributeChestContents;
import games.brennan.dungeontrain.tribute.TributeChests;
import games.brennan.dungeontrain.util.WorldIds;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.slf4j.Logger;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Puts a {@link TributeVisitRecord} back at its owner's next login.
 *
 * <ul>
 *   <li><b>Another world</b> (singleplayer, whose run ended with the crash): the room, the Tribute Chest
 *       and the Ender Chest go back to how the record has them, and what was carried goes into the Ender
 *       Chest, then the inventory. The run it happened in is over; nobody is put on its train.</li>
 *   <li><b>The same world</b> (a server): the player is stood in the room again with what they carried
 *       ({@link TributeRoomVisitService#resume}), and leaves it by Board anew as ever.</li>
 * </ul>
 *
 * <p>Nothing is touched unless the Ender Chest's file is one this visit left
 * ({@link TributeVisitRecord#knowsChest}): that file is shared between game installs, and one changed
 * since would mean the items have already moved on. Every step is safe to run twice, so a crash during a
 * restore is finished by the next login.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class TributeVisitRestore {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** On the player, in their own save: the last record whose overflow they were handed. */
    private static final String HANDED = "dungeontrain:tribute_visit_restored";

    /** The Ender Chest file as each player logged in to it, before anything could write it. */
    private static final Map<UUID, Optional<CompoundTag>> WAITING = new ConcurrentHashMap<>();

    private TributeVisitRestore() {}

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        if (TributeVisitRecordStore.DEFAULT.hasAny(player.getUUID()) || strandedAtSite(player)) {
            WAITING.put(player.getUUID(), TributeVisitChest.file(player.getUUID()));
        }
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        WAITING.remove(event.getEntity().getUUID());
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        WAITING.clear();
    }

    /** The tick after login: every login handler has run, so the Ender Chest is restored and settled. */
    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        if (WAITING.isEmpty()) return;
        for (UUID id : List.copyOf(WAITING.keySet())) {
            ServerPlayer player = event.getServer().getPlayerList().getPlayer(id);
            if (player == null) continue;
            Optional<CompoundTag> chestFile = WAITING.remove(id);
            try {
                if (!restore(event.getServer(), player, chestFile)) putOnTrainIfStranded(player);
            } catch (RuntimeException e) {
                LOGGER.error("[DungeonTrain] tribute visit: restoring {} failed; the record is kept", player.getName().getString(), e);
                putOnTrainIfStranded(player);
            }
        }
    }

    /** True when the player is (or is about to be) back in their room. */
    private static boolean restore(MinecraftServer server, ServerPlayer player, Optional<CompoundTag> chestFile) {
        String who = player.getName().getString();
        String key = TributeRoomKeys.keyFor(server.overworld(), player);
        TributeVisitRecord record = TributeVisitRecordStore.DEFAULT.read(player.getUUID(), key).orElse(null);
        if (record == null) return false;
        String slot = EnderChestLockBridge.effectiveSlotKey(player);
        if (!record.slot().equals(slot)) {
            LOGGER.info("[DungeonTrain] tribute visit: {}'s record waits for Ender Chest slot '{}', this is '{}'", who, record.slot(), slot);
            return false;
        }
        if (chestFile.isEmpty()) return false;
        ListTag onDisk = TributeVisitChest.slotOf(chestFile.get(), slot);
        if (!record.knowsChest(onDisk)) {
            TributeVisitRecordStore.DEFAULT.setAside(player.getUUID(), key, "their Ender Chest has changed since");
            return false;
        }
        if (!restoreRoom(player, record)) return false;
        boolean sameWorld = record.visit().world().equals(WorldIds.of(server));
        if (sameWorld) {
            restoreTributeChest(player, record);
            setChest(player, record.chest());
            TributeVisitCarried.putBack(player, record.carried());
            CarriedPhotos.lend(player);
            LOGGER.info("[DungeonTrain] tribute visit: {} is back after a visit that was cut short; standing their room again", who);
            TributeRoomVisitService.resume(player, record);
            return true;
        }
        intoNextRun(player, record);
        return false;
    }

    /** False when the room could not be written: then nothing else is put back either, and the next login tries again. */
    private static boolean restoreRoom(ServerPlayer player, TributeVisitRecord record) {
        Optional<TributeRoomBlob> room = TributeVisitRoom.restored(record.room(),
            TributeRoomStore.load(player.getUUID(), record.key()), System.currentTimeMillis());
        return room.isEmpty() || TributeRoomStore.saveAsync(room.get()).join();
    }

    private static void restoreTributeChest(ServerPlayer player, TributeVisitRecord record) {
        TributeChests.save(player.getUUID(), record.key(),
            TributeChestContents.parse(record.tributeChest(), player.registryAccess()), player.registryAccess());
    }

    private static void setChest(ServerPlayer player, ListTag chest) {
        player.getEnderChestInventory().fromTag(chest, player.registryAccess());
        TributeVisitChest.checkpoint(player);
    }

    private static void intoNextRun(ServerPlayer player, TributeVisitRecord record) {
        List<ItemStack> owned = TributeVisitCarried.owned(record.carried(), record.kit(), player.registryAccess());
        TributeVisitChest.Filled filled = TributeVisitChest.add(record.chest(),
            player.getEnderChestInventory().getContainerSize(), owned, player.registryAccess());
        // Noted first: cut short after the chest is written, the next login still knows its contents.
        if (!TributeVisitRecordStore.DEFAULT.write(record.withTarget(filled.chest()))) return;
        restoreTributeChest(player, record);
        setChest(player, filled.chest());
        if (!record.id().equals(player.getPersistentData().getString(HANDED))) {
            for (ItemStack stack : filled.overflow()) player.getInventory().placeItemBackInInventory(stack.copy());
            player.getPersistentData().putString(HANDED, record.id());
        }
        CarriedPhotos.lend(player);
        MarketSave.now(player);
        TributeVisitRecordStore.DEFAULT.markRestored(record);
        LOGGER.info("[DungeonTrain] tribute visit: {}'s last visit was cut short; put back its room, {} carried stack(s) ({} past the Ender Chest) and both chests",
            player.getName().getString(), owned.size(), filled.overflow().size());
    }

    /** Saved inside a visit site, which is swept: with no visit to stand there is nothing under them. */
    private static boolean strandedAtSite(ServerPlayer player) {
        return player.level().dimension() == Level.OVERWORLD
            && Math.abs(player.getZ() - TributeRoomVisitSite.Z_BAND) <= TributeRoomVisitSite.Z_REACH;
    }

    private static void putOnTrainIfStranded(ServerPlayer player) {
        if (!strandedAtSite(player) || player.isDeadOrDying()) return;
        LOGGER.info("[DungeonTrain] tribute visit: {} joined at a visit site with no visit to go back to", player.getName().getString());
        RespawnDimensionEvents.placeAfterTributeRoom(player);
    }
}
