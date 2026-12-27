package games.brennan.dungeontrain.portal.tribute;

import com.mojang.logging.LogUtils;
import games.brennan.dungeonperks.perks.PerksGate;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.backup.RoomBackups;
import games.brennan.dungeontrain.compat.photo.album.TributePhotos;
import games.brennan.dungeontrain.net.relay.RoomRestoreClient;
import games.brennan.dungeontrain.player.DungeonChestStore;
import games.brennan.dungeontrain.train.CarriageDims;
import games.brennan.dungeontrain.tribute.TributeChestStore;
import games.brennan.dungeontrain.world.DungeonTrainWorldData;
import net.minecraft.core.Vec3i;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * When a tribute room an admin chose to put back goes back ({@link TributeRoomRestore}).
 *
 * <p>Asked once per join, a few seconds in, when everything a join restores is settled, and only while nobody is
 * using the room ({@link #isClear}); until then it waits, for as long as the player stays. The relay's one-time
 * go-ahead is asked for right before the room is written, and given back if the room is in use by the time it comes. What the player has is read on the same tick, so what
 * they took out of the room is not put into it again.</p>
 *
 * <p>Only the room of the difficulty being played: that is the one whose chests are open to compare with.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class TributeRestoreEvents {

    private static final Logger LOGGER = LogUtils.getLogger();

    private static final int CHECK_TICKS = 40;
    /** After the join: a nap waking, a visit cut short and any inventory restore have all been put back by then. */
    private static final int SETTLE_TICKS = 200;
    /** Between tries at a relay that couldn't be reached. */
    private static final int RETRY_TICKS = 5 * 60 * 20;
    /** Between looks at a kept chest whose file can't be read. */
    private static final int CHEST_RETRY_TICKS = 30 * 20;
    /** The relay's answer is good for 10 minutes; one older than this is asked for again. */
    private static final long OFFER_GOOD_MS = 8 * 60_000L;

    private enum Step { ASK, CLAIM, WRITE, WAITING }

    /** One player's restore. Server thread only. {@link Step#WAITING}: on the relay or the disk. */
    private static final class Task {
        final boolean hosted;
        Step step = Step.ASK;
        long dueTick;
        RoomRestoreClient.Asker who;
        RoomRestoreClient.Offer offer;
        TributeRoomBlob room;
        long offeredAtMs;

        Task(boolean hosted, long dueTick) {
            this.hosted = hosted;
            this.dueTick = dueTick;
        }

        /** Claimed: the relay gives this restore to nobody else, so it needs an answer. */
        boolean claimed() {
            return step == Step.WRITE;
        }

        TributeRoomRestore.Files files() {
            return new TributeRoomRestore.Files(offer.room(), offer.sha256(), offer.pictures(), offer.pictureShas());
        }
    }

    private static final Map<UUID, Task> TASKS = new HashMap<>();

    private TributeRestoreEvents() {}

    /** {@code player}'s answer on internet features, a moment after they joined or as they changed it. */
    public static void onConsent(ServerPlayer player, boolean hosted, boolean granted) {
        Task task = TASKS.get(player.getUUID());
        if (!granted) {
            if (task != null && !task.claimed()) TASKS.remove(player.getUUID());
        } else if (task == null && player.getServer() != null) {
            TASKS.put(player.getUUID(), new Task(hosted, player.getServer().getTickCount() + SETTLE_TICKS));
        }
    }

    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        MinecraftServer server = event.getServer();
        if (TASKS.isEmpty() || server.getTickCount() % CHECK_TICKS != 0) return;
        for (Map.Entry<UUID, Task> e : List.copyOf(TASKS.entrySet())) {
            ServerPlayer player = server.getPlayerList().getPlayer(e.getKey());
            Task task = e.getValue();
            if (player == null || task.step == Step.WAITING || server.getTickCount() < task.dueTick) continue;
            try {
                step(server, player, task);
            } catch (RuntimeException ex) {
                LOGGER.error("[DungeonTrain] tribute room restore for {} failed", player.getName().getString(), ex);
                if (task.claimed()) RoomRestoreClient.refused(e.getKey(), task.offer.id(), TributeRoomRestore.Refusal.WRITE_FAILED.code());
                TASKS.remove(e.getKey());
            }
        }
    }

    private static void step(MinecraftServer server, ServerPlayer player, Task task) {
        String key = TributeRoomKeys.keyFor(server.overworld(), player);
        boolean sameRun = task.who == null || task.who.key().equals(key);
        if (task.claimed() && (!sameRun || !isClear(player, key))) {
            // Never held on to: an admin who cancels a claimed restore must be able to count on it.
            TASKS.remove(player.getUUID());
            RoomRestoreClient.refused(player.getUUID(), task.offer.id(), "busy");
            return;
        }
        // Their run changed difficulty or turned Free Play, so its chests are not this room's.
        if (!sameRun) task.step = Step.ASK;
        if (key.equals(PerksGate.TEST_PROFILE) || !isClear(player, key)) return;
        // A lost room is put back without what they still have: not while a chest of theirs can't be looked into.
        if (!task.claimed() && (task.offer == null || task.offer.base() == null) && holdings(player, key) == null) {
            task.dueTick = server.getTickCount() + CHEST_RETRY_TICKS;
            return;
        }
        switch (task.step) {
            case ASK -> ask(server, player, task, key);
            case CLAIM -> {
                if (System.currentTimeMillis() - task.offeredAtMs > OFFER_GOOD_MS) ask(server, player, task, key);
                else claim(server, player, task);
            }
            case WRITE -> write(server, player, task);
            case WAITING -> { }
        }
    }

    /** Whether {@code player}'s room can be replaced now: they are alive, and it is not standing, being visited or waiting to be put back after a crash. */
    private static boolean isClear(ServerPlayer player, String key) {
        return !player.isDeadOrDying()
            && !TributeRoomVisitService.isInUse(player.getUUID())
            && !TributeRoomRegistry.isStanding(TributeRoomStore.dashless(player.getUUID()))
            && !TributeVisitRecordStore.DEFAULT.has(player.getUUID(), key);
    }

    private static void ask(MinecraftServer server, ServerPlayer player, Task task, String key) {
        task.step = Step.WAITING;
        task.who = new RoomRestoreClient.Asker(player.getUUID(), key, RoomBackups.get().place(), task.hosted);
        RoomRestoreClient.fetch(task.who, reply -> server.execute(() -> onReply(server, task, reply)));
    }

    private static void onReply(MinecraftServer server, Task task, RoomRestoreClient.Reply reply) {
        if (gone(task)) return;
        if (!reply.answered()) {
            task.step = Step.ASK;
            task.dueTick = server.getTickCount() + RETRY_TICKS;
            return;
        }
        if (reply.offer() == null) {
            TASKS.remove(task.who.player());
            return;
        }
        task.offer = reply.offer();
        task.offeredAtMs = System.currentTimeMillis();
        ServerLevel overworld = server.overworld();
        CarriageDims dims = DungeonTrainWorldData.get(overworld).dims();
        Vec3i size = TributeRooms.size(overworld, dims);
        TributeRoomStore.supplyIo(() -> TributeRoomRestore.check(task.files(), task.who.player(), task.who.key(), size))
            .whenComplete((checked, error) -> server.execute(() -> {
                if (gone(task)) return;
                TributeRoomRestore.Refusal refusal = error != null ? TributeRoomRestore.Refusal.BAD_FILE : checked.refusal();
                if (refusal != null) {
                    TASKS.remove(task.who.player());
                    finish(task, new TributeRoomRestore.Outcome(refusal, 0));
                    return;
                }
                task.room = checked.room();
                task.step = Step.CLAIM;
            }));
    }

    private static void claim(MinecraftServer server, ServerPlayer player, Task task) {
        task.step = Step.WAITING;
        RoomRestoreClient.claim(task.who, task.offer.id(), yes -> server.execute(() -> {
            if (gone(task)) {
                // They left while it was being asked for. Nothing was written, and the relay should know.
                if (yes) RoomRestoreClient.refused(task.who.player(), task.offer.id(), "left");
                return;
            }
            if (!yes) {
                TASKS.remove(task.who.player());
                return;
            }
            task.step = Step.WRITE;
            ServerPlayer now = server.getPlayerList().getPlayer(task.who.player());
            if (now != null) step(server, now, task);
        }));
    }

    private static void write(MinecraftServer server, ServerPlayer player, Task task) {
        List<Tag> known = holdings(player, task.who.key());
        TASKS.remove(player.getUUID());
        if (known == null && task.offer.base() == null) {
            // Claimed, so never held on to: the relay hears it could not be done now.
            LOGGER.warn("[DungeonTrain] tribute room restore {}: a kept chest of {} can't be read right now; not put back",
                task.offer.id(), player.getName().getString());
            RoomRestoreClient.refused(player.getUUID(), task.offer.id(), "busy");
            return;
        }
        // An edit of a saved room compares nothing.
        List<Tag> holdings = known != null ? known : List.of();
        TributeRoomStore.supplyIo(() -> TributeRoomRestore.apply(TributeRoomRestore.Disk.LIVE, task.files(), task.room, task.who.key(),
                task.offer.base(), holdings, System.currentTimeMillis()))
            .whenComplete((outcome, error) -> finish(task, outcome != null ? outcome : failed(error)));
    }

    private static TributeRoomRestore.Outcome failed(@Nullable Throwable error) {
        LOGGER.error("[DungeonTrain] tribute room restore failed", error);
        return new TributeRoomRestore.Outcome(TributeRoomRestore.Refusal.WRITE_FAILED, 0);
    }

    /**
     * Everything {@code player} has under {@code key}: carried, and in their Ender, Tribute and Dungeon Chests.
     * Null when a chest's file can't be read right now: what it holds is not known, so nothing may be judged by it.
     */
    @Nullable
    private static List<Tag> holdings(ServerPlayer player, String key) {
        // So a photo they carry names its picture as the room's copy of it does.
        TributePhotos.settleInventory(player);
        return holdings(TributeVisitCarried.capture(player), TributeVisitChest.live(player),
            TributeChestStore.DEFAULT.tryItems(player.getUUID(), key),
            DungeonChestStore.DEFAULT.tryTag(player.getUUID(), DungeonChestStore.profileKey(player)));
    }

    /** The four as one list, or null when either kept chest is not known. Pure. */
    @Nullable
    static List<Tag> holdings(Tag carried, Tag ender, @Nullable Tag tribute, @Nullable Tag dungeon) {
        return tribute == null || dungeon == null ? null : List.of(carried, ender, tribute, dungeon);
    }

    /** Tell the relay, and the log. Any thread. */
    private static void finish(Task task, TributeRoomRestore.Outcome outcome) {
        UUID id = task.who.player();
        if (outcome.refusal() != null) {
            RoomRestoreClient.refused(id, task.offer.id(), outcome.refusal().code());
            LOGGER.warn("[DungeonTrain] tribute room restore {} refused: {}", task.offer.id(), outcome.refusal().code());
            return;
        }
        RoomRestoreClient.applied(id, task.offer.id(), outcome.leftOut());
        if (task.offer.base() != null) {
            LOGGER.info("[DungeonTrain] tribute room restore {}: the {} room has the edit of save {}, nothing left out",
                task.offer.id(), task.who.key(), task.offer.base().revision());
            return;
        }
        LOGGER.info("[DungeonTrain] tribute room restore {}: the {} room is back, {} item(s) they already had left out",
            task.offer.id(), task.who.key(), outcome.leftOut());
    }

    private static boolean gone(Task task) {
        return TASKS.get(task.who.player()) != task;
    }

    /** Whatever is waiting is asked for again at the next join; a claimed one is answered, so an admin can queue it again. */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        Task task = TASKS.remove(event.getEntity().getUUID());
        if (task != null && task.claimed()) RoomRestoreClient.refused(event.getEntity().getUUID(), task.offer.id(), "left");
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        TASKS.clear();
    }
}
