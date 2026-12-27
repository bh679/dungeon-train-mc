package games.brennan.dungeontrain.portal.tribute;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.backup.PlayerBackupEvents;
import games.brennan.dungeontrain.chest.ChestWrites;
import games.brennan.dungeontrain.compat.EnderChestLockBridge;
import games.brennan.dungeontrain.compat.photo.album.CarriedPhotos;
import games.brennan.dungeontrain.event.PlayerJoinEvents;
import games.brennan.dungeontrain.event.RespawnDimensionEvents;
import games.brennan.dungeontrain.market.MarketSave;
import games.brennan.dungeontrain.player.DungeonChestStore;
import games.brennan.dungeontrain.tribute.TributeChestContents;
import games.brennan.dungeontrain.tribute.TributeChestStore;
import games.brennan.dungeontrain.tribute.TributeChests;
import games.brennan.dungeontrain.util.WorldIds;
import net.minecraft.core.HolderLookup;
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
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

/**
 * Puts a {@link TributeVisitRecord} back at its owner's next login.
 *
 * <ul>
 *   <li><b>Another world</b> (singleplayer, whose run ended with the crash): the room, the Tribute Chest
 *       the Dungeon Chest and the Ender Chest go back to how the record has them, and what was carried goes
 *       into the Ender Chest, then the inventory. Where leaving the room takes everything
 *       ({@link TributeVisitRecord#loseAll}), what was carried and what the Ender Chest held go into the
 *       Tribute Chest instead, and only what does not fit there goes on as above. The run it happened in is
 *       over; nobody is put on its train.</li>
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
    static final String ROOM_NOT_SAVED = "chat.dungeontrain.tribute_room.not_saved";

    /** Each player as they logged in, before any login handler moved them or wrote to their chest. */
    private static final Map<UUID, Arrival> WAITING = new ConcurrentHashMap<>();

    /**
     * @param chestFile their Ender Chest's file
     * @param inVisit   whether they were last saved standing in a visit. Joining puts everyone on the train,
     *                  so this cannot be asked later.
     */
    private record Arrival(Optional<CompoundTag> chestFile, boolean inVisit) {}

    private TributeVisitRestore() {}

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        boolean inVisit = strandedAtSite(player);
        // Moved out of the way of a visit the game did not see end.
        TributeVisitRecordStore.DEFAULT.bringBack(player.getUUID());
        if (inVisit || TributeVisitRecordStore.DEFAULT.hasAny(player.getUUID())) {
            WAITING.put(player.getUUID(), new Arrival(TributeVisitChest.file(player.getUUID()), inVisit));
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
            Arrival arrival = WAITING.remove(id);
            try {
                if (restore(event.getServer(), player, arrival)) continue;
                if (arrival.inVisit()) takeSecondCopy(event.getServer(), player);
                putOnTrainIfStranded(player);
            } catch (RuntimeException e) {
                LOGGER.error("[DungeonTrain] tribute visit: restoring {} failed; the record is kept", player.getName().getString(), e);
                putOnTrainIfStranded(player);
            }
        }
    }

    /** True when the player is (or is about to be) back in their room. */
    private static boolean restore(MinecraftServer server, ServerPlayer player, Arrival arrival) {
        String who = player.getName().getString();
        String key = TributeRoomKeys.keyFor(server.overworld(), player);
        TributeVisitRecordStore records = TributeVisitRecordStore.DEFAULT;
        // Visits that ended as they should, but whose room did not reach disk. Under every key, not only today's: a
        // room waits under the key its visit began with, which a run that turned Free Play since no longer has.
        List<String> waiting = records.roomOnlyKeys(player.getUUID());
        // Read ahead of that: the waiting rooms' records go as they are written, on another thread.
        TributeVisitRecordStore.Look there = records.look(player.getUUID(), key);
        // Still in that visit, they go on with what they carry: put back later as well, they would have it twice.
        if (there.outOfReach() && arrival.inVisit()) {
            records.setAside(player.getUUID(), key, "it can't be read, and they go on with what they carry");
        }
        TributeVisitRecord record = there.found().filter(r -> !r.roomOnly()).orElse(null);
        CompletableFuture<Boolean> writing = TributeVisitWaitingRoom.writeAll(records, player.getUUID(), who, waiting, TributeVisitWaitingRoom.ON_IO);
        writing.thenAcceptAsync(still -> {
            ServerPlayer now = still ? server.getPlayerList().getPlayer(player.getUUID()) : null;
            if (now != null) tellNotSaved(now);
        }, server);
        if (record == null) return false;
        // The visit cut short was the later one: what it left goes on top of them.
        writing.join();
        String slot = EnderChestLockBridge.effectiveSlotKey(player);
        if (!record.slot().equals(slot)) {
            LOGGER.info("[DungeonTrain] tribute visit: {}'s record waits for Ender Chest slot '{}', this is '{}'", who, record.slot(), slot);
            return false;
        }
        if (arrival.chestFile().isEmpty()) return false;
        ListTag onDisk = TributeVisitChest.slotOf(arrival.chestFile().get(), slot);
        if (!record.knowsChest(onDisk)) {
            TributeVisitRecordStore.DEFAULT.setAside(player.getUUID(), key, "their Ender Chest has changed since");
            return false;
        }
        if (!restoreRoom(record)) return false;
        // In the same world but no longer in the visit: they have lived on, so it must not replace what they carry.
        // Nor when a later visit was recorded since: that is the one they are in.
        if (arrival.inVisit() && !record.waited() && record.visit().world().equals(WorldIds.of(server))) {
            PlayerJoinEvents.cancelPlacement(player.getUUID());
            restoreTributeChest(player, record);
            restoreDungeonChest(player, record);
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
    private static boolean restoreRoom(TributeVisitRecord record) {
        return TributeRoomStore.supplyIo(() -> TributeRoomWrites.LIVE.putBack(record)).join();
    }

    /** Their room is not on disk yet, and the game goes on trying. */
    static void tellNotSaved(ServerPlayer player) {
        player.sendSystemMessage(net.minecraft.network.chat.Component.translatable(ROOM_NOT_SAVED)
            .withStyle(net.minecraft.ChatFormatting.RED));
    }

    private static void restoreTributeChest(ServerPlayer player, TributeVisitRecord record) {
        if (record.tributeUnknown()) {
            LOGGER.info("[DungeonTrain] tribute visit: {}'s Tribute Chest could not be read during the visit; left as it is",
                player.getName().getString());
            return;
        }
        TributeChests.save(player.getUUID(), record.key(),
            TributeChestContents.parse(record.tributeChest(), player.registryAccess()), player.registryAccess());
    }

    /** A Dungeon Chest used since is left alone: its file is ahead of the record. False when it could not be written. */
    private static boolean restoreDungeonChest(ServerPlayer player, TributeVisitRecord record) {
        String profile = record.dungeonProfile();
        if (profile.isEmpty()) return true;
        DungeonChestStore store = DungeonChestStore.DEFAULT;
        CompoundTag onDisk = store.tag(player.getUUID(), profile, true);
        if (onDisk.equals(record.dungeonChest())) return true;
        if (!record.knowsDungeonChest(onDisk, player.registryAccess())) {
            LOGGER.info("[DungeonTrain] tribute visit: {}'s Dungeon Chest has changed since; left as it is", player.getName().getString());
            return true;
        }
        boolean written = store.replace(player.getUUID(), profile, record.dungeonChest());
        if (written) PlayerBackupEvents.keptChestChanged(player.getUUID());
        return written;
    }

    /** What a restore puts where: the two chests' contents, and what fits in neither. */
    record Placed(TributeChestContents tribute, TributeVisitChest.Filled ender) {}

    /**
     * Where {@code owned}, what the player carried, goes in their next run. Pure: the same record always gives
     * the same answer, so a restore cut short can run again.
     */
    static Placed place(TributeVisitRecord record, List<ItemStack> owned, int enderSize, HolderLookup.Provider registries) {
        TributeChestContents tribute = TributeChestContents.parse(record.tributeChest(), registries);
        if (!record.loseAll()) return new Placed(tribute, TributeVisitChest.add(record.chest(), enderSize, owned, registries));
        List<ItemStack> all = new ArrayList<>(owned);
        all.addAll(TributeVisitChest.stacks(record.chest(), registries));
        List<ItemStack> rest = tribute.addAll(all);
        return new Placed(tribute, TributeVisitChest.add(new ListTag(), enderSize, rest, registries));
    }

    private static void setChest(ServerPlayer player, ListTag chest) {
        ChestWrites.write(player, "tribute restore", () -> player.getEnderChestInventory().fromTag(chest, player.registryAccess()));
        TributeVisitChest.checkpoint(player);
    }

    /**
     * {@code record}, knowing the Tribute Chest. One that could not read the chest during the visit takes what the
     * file holds now ({@code onDisk}); the visit never wrote it. So does one that waited while a later visit was
     * recorded ({@link TributeVisitRecord#waited}): that visit may have used the chest. From here on the record goes
     * for the chest again. Null when the file still can't be read: nothing may be put back yet. Pure.
     */
    @Nullable
    static TributeVisitRecord withKnownTribute(TributeVisitRecord record, Supplier<ListTag> onDisk) {
        if (!record.tributeUnknown() && !record.waited()) return record;
        ListTag now = onDisk.get();
        return now == null ? null : record.withTributeChest(now).withWaited(false);
    }

    private static void intoNextRun(ServerPlayer player, TributeVisitRecord visit) {
        // Kept in the record written below, so a restore cut short goes on from the record, not from a file it has added to.
        TributeVisitRecord record = withKnownTribute(visit, () -> TributeChestStore.DEFAULT.tryItems(player.getUUID(), visit.key()));
        if (record == null) {
            LOGGER.warn("[DungeonTrain] tribute visit: {}'s Tribute Chest can't be read right now; their last visit is put back at a later login",
                player.getName().getString());
            return;
        }
        List<ItemStack> owned = TributeVisitCarried.owned(record.carried(), record.kit(), player.registryAccess());
        Placed placed = place(record, owned, player.getEnderChestInventory().getContainerSize(), player.registryAccess());
        TributeVisitChest.Filled filled = placed.ender();
        // Noted first: cut short after the chest is written, the next login still knows its contents.
        if (!TributeVisitRecordStore.DEFAULT.write(record.withTarget(filled.chest()))) return;
        // Not written: the Ender Chest still holds what it did, and the next login tries again.
        if (!TributeChests.save(player.getUUID(), record.key(), placed.tribute(), player.registryAccess())) return;
        if (!restoreDungeonChest(player, record)) return;
        setChest(player, filled.chest());
        if (!record.id().equals(player.getPersistentData().getString(HANDED))) {
            for (ItemStack stack : filled.overflow()) player.getInventory().placeItemBackInInventory(stack.copy());
            player.getPersistentData().putString(HANDED, record.id());
        }
        CarriedPhotos.lend(player);
        MarketSave.now(player);
        TributeVisitRecordStore.DEFAULT.markRestored(record);
        TributeVisitRecordStore.DEFAULT.bringBack(player.getUUID());
        LOGGER.info("[DungeonTrain] tribute visit: {}'s last visit was cut short; put back its room, {} carried stack(s) ({} past the chests) and the chests",
            player.getName().getString(), owned.size(), filled.overflow().size());
    }

    /**
     * A world reopened after its crashed visit's items went into another run, or with its record still
     * waiting for one: what they carry here is the record's, so it stays only there.
     */
    private static void takeSecondCopy(MinecraftServer server, ServerPlayer player) {
        if (!TributeVisitRecordStore.DEFAULT.holdsItemsFrom(player.getUUID(), WorldIds.of(server))) return;
        TributeVisitCarried.takeAway(player);
        LOGGER.info("[DungeonTrain] tribute visit: {} reopened a world whose last visit was put back elsewhere; what they carried went with it",
            player.getName().getString());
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
