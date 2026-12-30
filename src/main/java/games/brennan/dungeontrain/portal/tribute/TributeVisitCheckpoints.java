package games.brennan.dungeontrain.portal.tribute;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.block.dungeonchest.DungeonChestCommit;
import games.brennan.dungeontrain.chest.ChestGuard;
import games.brennan.dungeontrain.compat.EnderChestLockBridge;
import games.brennan.dungeontrain.compat.photo.album.CarriedPhotos;
import games.brennan.dungeontrain.market.MarketSave;
import games.brennan.dungeontrain.player.DungeonChestStore;
import games.brennan.dungeontrain.player.LoseAllOnDeath;
import games.brennan.dungeontrain.tribute.TributeChestStore;
import games.brennan.dungeontrain.tribute.TributeChests;
import games.brennan.dungeontrain.util.WorldIds;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerContainerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import org.slf4j.Logger;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Writes a visitor's {@link TributeVisitRecord}: once as they arrive, then only when something in it has
 * changed, as a menu closes and as the game saves the player.
 *
 * <p>The player save is the one that matters most: it is when the Ender Chest reaches disk, and the room
 * does not. The record is written ahead of it and of the Dungeon Chest (HIGH, EnderChestPersistence and
 * DungeonChestSaveEvents are at NORMAL), so neither chest's file is ever in a state no record knows. It also covers a server that crashes, which still saves its
 * players but skips the event the room is saved on.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class TributeVisitCheckpoints {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** The last record written for each visitor, and the kit they were handed. Server thread only. */
    private static final Map<UUID, TributeVisitRecord> LAST = new ConcurrentHashMap<>();
    private static final Map<UUID, ListTag> KITS = new ConcurrentHashMap<>();

    private TributeVisitCheckpoints() {}

    /**
     * {@code player} was just stood in the room with {@code kit} in hand. The player is saved with it, so a
     * crash never finds them still dead, or back on the train they died on.
     */
    static void entered(ServerPlayer player, ListTag kit) {
        KITS.put(player.getUUID(), kit.copy());
        LAST.remove(player.getUUID());
        TributeVisitChest.checkpoint(player);
        if (write(player, "arrived")) MarketSave.now(player);
    }

    /** True when the record on disk is how things stand now. */
    public static boolean write(ServerPlayer player, String why) {
        // Whatever becomes of the record. Failing that it still holds the chest as it stands, hoppers' items included.
        TributeChests.flush(player.getUUID());
        TributeRoomVisitSessions.Session session = TributeRoomVisitSessions.get(player.getUUID());
        if (session == null || player.getServer() == null) return false;
        long t0 = System.nanoTime();
        try {
            ChestGuard.verify(player, "tribute record");
            // First: it re-points photos in the chest and the inventory at pictures kept outside the world.
            CarriedPhotos.keep(player);
            // A Dungeon Chest they have open counts as it stands now.
            DungeonChestCommit.stageOpen(player);
            TributeVisitRecord last = LAST.get(player.getUUID());
            TributeVisitRecord next = capture(player, session, last);
            if (next.sameState(last)) return true;
            long t1 = System.nanoTime();
            if (!record(TributeVisitRecordStore.DEFAULT, last, next)) return false;
            LAST.put(player.getUUID(), next);
            LOGGER.debug("[DungeonTrain] tribute visit: wrote {}'s record ({}) — captured in {} us, written in {} us",
                player.getName().getString(), why, (t1 - t0) / 1000L, (System.nanoTime() - t1) / 1000L);
            return true;
        } catch (RuntimeException e) {
            LOGGER.warn("[DungeonTrain] tribute visit: could not record {}'s visit ({})", player.getName().getString(), why, e);
            return false;
        }
    }

    /**
     * Put {@code next} on disk in place of {@code last}, the visit's record before it (null for its first). Under
     * a key this visit was not recorded under yet, an earlier visit's record may be waiting: it is moved out of the
     * way, never written over. False when {@code next} could not be written; the next checkpoint tries again.
     */
    static boolean record(TributeVisitRecordStore store, @org.jetbrains.annotations.Nullable TributeVisitRecord last,
                          TributeVisitRecord next) {
        boolean sameKey = last != null && last.key().equals(next.key());
        if (!sameKey && !store.makeWay(next)) return false;
        if (!store.write(next)) return false;
        // Turned Free Play mid-visit: their chest was swapped with it, so the old record is of another life.
        if (last != null && !sameKey) store.delete(last.player(), last.key());
        return true;
    }

    private static TributeVisitRecord capture(ServerPlayer player, TributeRoomVisitSessions.Session session,
                                              TributeVisitRecord last) {
        MinecraftServer server = player.getServer();
        ServerLevel overworld = server.overworld();
        String key = TributeRoomKeys.keyFor(overworld, player);
        // With its TV gone the room is not saved (TributeRoomVisitService), so the last one recorded stands.
        CompoundTag room = TributeRoomVisitService.captureRoom(overworld, player, session)
            .map(now -> TributeVisitRoom.encode(session.blob(), now))
            .orElseGet(() -> last != null ? last.room() : TributeVisitRoom.encode(session.blob(),
                session.blob().withKey(TributeVisitRoom.keyOf(session.blob(), () -> key))));
        ListTag chest = TributeVisitChest.live(player);
        String profile = DungeonChestStore.profileKey(player);
        TributeVisitRecord.Visit visit = new TributeVisitRecord.Visit(WorldIds.of(server), throwawayLevel(server, player),
            session.deathDim().location().toString(), session.deathPos().x, session.deathPos().y, session.deathPos().z,
            session.previousMode().getId());
        return TributeVisitRecord.of(player.getUUID(), key, EnderChestLockBridge.effectiveSlotKey(player), visit,
            TributeVisitCarried.capture(player), KITS.getOrDefault(player.getUUID(), new ListTag()), chest,
            last != null ? last.chest() : chest, new ListTag(), room)
            // Null when its file can't be read right now: the record must not call that an empty chest.
            .withTributeChest(TributeChestStore.DEFAULT.tryItems(player.getUUID(), key))
            .withDungeonChest(profile, DungeonChestStore.DEFAULT.tag(player.getUUID(), profile, false),
                DungeonChestStore.DEFAULT.tag(player.getUUID(), profile, true))
            .withLoseAll(LoseAllOnDeath.applies(player));
    }

    /**
     * {@code player}'s Tribute Chest was just read, and nothing in it has been moved yet. A record that could not
     * read the chest earlier is written anew, so no change to the chest reaches disk ahead of a record that knows
     * what the chest held.
     */
    public static void tributeChestRead(ServerPlayer player) {
        TributeVisitRecord last = LAST.get(player.getUUID());
        if (last != null && last.tributeUnknown()) write(player, "tribute chest read");
    }

    /** The save folder that ends with this run: a singleplayer owner's. Empty on a server, whose world goes on. */
    private static String throwawayLevel(MinecraftServer server, ServerPlayer player) {
        if (!games.brennan.dungeontrain.player.SharedRun.endsWorld(server, player)) return "";
        return server.getWorldPath(LevelResource.ROOT).toAbsolutePath().normalize().getFileName().toString();
    }

    /**
     * The visit ended by the player's own doing: whatever they did with their items is how it stays. The
     * record goes once the room's save has landed ({@code saving}); completes as that does. A room that did
     * not land is kept in a record of the room alone, for their next login to write.
     */
    static CompletableFuture<TributeVisitSave> finished(ServerPlayer player, CompletableFuture<TributeVisitSave> saving) {
        UUID id = player.getUUID();
        TributeVisitRecord last = LAST.get(id);
        forget(id);
        return saving.whenComplete((save, error) -> settle(TributeVisitRecordStore.DEFAULT, id, last, save));
    }

    /**
     * What is left on disk of a visit that ended: nothing, or (the room's save failed) a record of the room alone.
     * Never the visit's own record: it holds what they carried, which they have gone on with. A room its record
     * was in the way of waits in its place again.
     */
    static void settle(TributeVisitRecordStore store, UUID player, @org.jetbrains.annotations.Nullable TributeVisitRecord last,
                       @org.jetbrains.annotations.Nullable TributeVisitSave save) {
        leaveOnlyRoom(store, player, last, save);
        store.bringBack(player);
    }

    private static void leaveOnlyRoom(TributeVisitRecordStore store, UUID player, @org.jetbrains.annotations.Nullable TributeVisitRecord last,
                                      @org.jetbrains.annotations.Nullable TributeVisitSave save) {
        try {
            if (save != null && save.failed()) {
                String key = save.room().difficulty();
                TributeVisitRecord room = TributeVisitRecord.roomOnly(player, key, TributeVisitRoom.encode(save.base(), save.room()));
                boolean kept = clear(store, last, room) && store.write(room);
                LOGGER.warn("[DungeonTrain] tribute visit: {}'s room did not save; {}", save.room().ownerName(),
                    kept ? "it is kept in a record for their next login" : "and no record of it could be written either");
                if (kept && last != null && last.key().equals(key)) return;
            }
        } catch (RuntimeException e) {
            LOGGER.warn("[DungeonTrain] tribute visit: could not keep a room that did not save", e);
        }
        if (last != null) store.delete(last.player(), last.key());
    }

    /** Room for {@code room}'s record: only the ended visit's own ({@code last}) is written over. False when there is none. */
    private static boolean clear(TributeVisitRecordStore store, @org.jetbrains.annotations.Nullable TributeVisitRecord last,
                                 TributeVisitRecord room) {
        TributeVisitRecordStore.Look there = store.look(room.player(), room.key());
        boolean whole = there.found().filter(r -> !r.roomOnly()).isPresent();
        if (whole) return last != null && there.record().sameVisit(last) || store.makeWay(room);
        // An earlier visit's room that still does not save either, or a record that can't be read to tell.
        if (store.has(room.player(), room.key())) store.setAside(room.player(), room.key(), "another visit's room is to wait in its place");
        return !store.has(room.player(), room.key());
    }

    /** Stop watching {@code player}; their record stays on disk. */
    static void forget(UUID player) {
        LAST.remove(player);
        KITS.remove(player);
    }

    /** Ahead of EnderChestPersistence's own write. Nothing for anyone not on a visit. */
    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onPlayerSave(PlayerEvent.SaveToFile event) {
        if (event.getEntity() instanceof ServerPlayer player) write(player, "player save");
    }

    @SubscribeEvent
    public static void onMenuClosed(PlayerContainerEvent.Close event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        if (!TributeRoomVisitSessions.isVisiting(player.getUUID())) return;
        if (write(player, "menu closed")) TributeVisitChest.checkpoint(player);
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        LAST.clear();
        KITS.clear();
    }
}
