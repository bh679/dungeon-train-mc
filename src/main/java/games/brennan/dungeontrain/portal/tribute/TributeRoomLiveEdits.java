package games.brennan.dungeontrain.portal.tribute;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.compat.photo.album.TributePhotos;
import games.brennan.dungeontrain.item.CosmicAppleNbtStrip;
import games.brennan.dungeontrain.market.MarketSave;
import games.brennan.dungeontrain.train.CarriageBlockSnapshot;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.IntArrayTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import org.slf4j.Logger;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * What an owner builds in their own tribute room while it stands on the train, and saving it to their
 * room ({@link TributeRoomStore}).
 *
 * <p>Per standing room (by pair key): the cells the owner placed since it stood, which are the only ones
 * they may take out again ({@code TributeRoomGuard}), and the cells changed since the last save. Both are
 * room-local offsets, so they hold across the room being re-stamped further down the line.</p>
 *
 * <p>A save is a delta: the changed cells are read from the level here, then folded onto the room as
 * it is stored <em>now</em>, on the store's IO thread. A death visit saved in between keeps everything
 * it built, and nothing the train dressed the room with (the tuned TV, the heads, the button) is ever
 * written back. Saved a few seconds after the last change, the tick after a block comes out, and at once
 * when the owner dies or leaves, the room goes, or the server stops.</p>
 *
 * <p><b>Nothing may be in the room and with the player at once</b>, whenever the game is killed: the room is a
 * file of its own. What goes in is written to the room only after the owner is saved without it, and what comes
 * out leaves the room file before the owner can hold it. A kill in between loses the item, never copies it.</p>
 */
public final class TributeRoomLiveEdits {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** Quiet time after the last change before the room is saved. */
    static final int SAVE_DELAY_TICKS = 100;
    private static final int CHECK_INTERVAL_TICKS = 20;

    /** One standing room's edits. Sets are concurrent: written on the server thread, never shared further. */
    static final class Edits {
        final String owner;
        final Set<BlockPos> placed = ConcurrentHashMap.newKeySet();
        /** Pedestals the owner put an item on since the room stood: only those items may be taken back. */
        final Set<BlockPos> items = ConcurrentHashMap.newKeySet();
        final Set<BlockPos> pending = ConcurrentHashMap.newKeySet();
        volatile String ownerName = "";
        volatile long lastChangeTick;
        /** A block came out: saved on the next tick, before its drop can be picked up. */
        volatile boolean urgent;
        /** A block came out and no save has landed since. Outlasts a failed save, unlike {@link #urgent}. */
        private volatile boolean cameOut;

        Edits(String owner) {
            this.owner = owner;
        }

        void blockCameOut() {
            urgent = true;
            cameOut = true;
        }

        /**
         * Something came out of the block at {@code offset}, or the block itself went: every cell the owner placed
         * is saved at once. Only when {@code offset} is one of them; whether it was.
         */
        boolean cameOutOf(BlockPos offset) {
            if (!queueEdit(placed, pending, offset)) return false;
            pending.addAll(placed);
            blockCameOut();
            return true;
        }

        /** Whether what is pending is to be saved on tick {@code now}; {@code check} is whether quiet rooms are looked at on it. */
        boolean isDue(long now, boolean check) {
            return !pending.isEmpty() && (urgent || check && now - lastChangeTick >= SAVE_DELAY_TICKS);
        }

        /** How long a save in play waits: the long time while a block that came out may still be in the stored room. */
        Duration playWait() {
            return cameOut ? TributeRoomStore.LAST_WAIT : TributeRoomStore.PLAY_WAIT;
        }

        /** Everything pending, now being saved. */
        Set<BlockPos> takePending() {
            urgent = false;
            Set<BlockPos> cells = Set.copyOf(pending);
            pending.removeAll(cells);
            return cells;
        }

        /** How the save of {@code cells} went; not surely on disk puts them back, tried again after a quiet time. */
        void saved(Set<BlockPos> cells, TributeRoomStore.Landed landed, long now) {
            if (landed == TributeRoomStore.Landed.YES) {
                cameOut = false;
                return;
            }
            pending.addAll(cells);
            lastChangeTick = now;
        }
    }

    private static final Map<Integer, Edits> EDITS = new ConcurrentHashMap<>();

    private TributeRoomLiveEdits() {}

    // ---- the rule's facts ------------------------------------------------------

    /** Whether {@code player} may build in {@code standing}: it is their room, stood from the key their run saves under. */
    public static boolean isOwner(ServerLevel level, ServerPlayer player, TributeRoomRegistry.Standing standing) {
        return standing != null && !standing.found() && !standing.owner().isEmpty()
            && standing.owner().equals(TributeRoomStore.dashless(player.getUUID()))
            && standing.key().equals(TributeRoomKeys.keyFor(level, player));
    }

    /** Whether the owner placed the block at {@code pos} in {@code standing} since it stood. */
    public static boolean placedByOwner(TributeRoomRegistry.Standing standing, BlockPos pos) {
        Edits edits = EDITS.get(standing.pairKey());
        return edits != null && edits.placed.contains(offsetOf(standing, pos));
    }

    /** Whether the item on the pedestal at {@code pos} is one the owner put there since the room stood. */
    public static boolean itemPutByOwner(TributeRoomRegistry.Standing standing, BlockPos pos) {
        Edits edits = EDITS.get(standing.pairKey());
        return edits != null && edits.items.contains(offsetOf(standing, pos));
    }

    // ---- recording -------------------------------------------------------------

    /** The item on the pedestal at {@code pos} is now one the owner put there, or no longer is. */
    static void markItem(ServerPlayer player, TributeRoomRegistry.Standing standing, BlockPos pos, boolean theirs) {
        Edits edits = editsFor(standing, player);
        if (edits == null) return;
        if (theirs) edits.items.add(offsetOf(standing, pos));
        else edits.items.remove(offsetOf(standing, pos));
    }

    /**
     * Write the one cell at {@code pos}, as it stands, to the owner's stored room and wait for it. Only that cell:
     * anything else waiting to be saved needs the owner saved first ({@link #flush}). When it can't be told whether
     * it landed, the cell is saved again later as it then stands.
     */
    static TributeRoomStore.Landed saveCell(ServerPlayer player, TributeRoomRegistry.Standing standing, BlockPos pos) {
        ServerLevel level = player.serverLevel();
        BlockPos offset = offsetOf(standing, pos);
        TributeRoomStore.Landed landed = write(level, standing, Set.of(offset), player.getGameProfile().getName(), TributeRoomStore.PLAY_WAIT);
        Edits edits = EDITS.get(standing.pairKey());
        if (landed == TributeRoomStore.Landed.UNKNOWN && edits != null) {
            edits.pending.add(offset);
            edits.lastChangeTick = level.getServer().getTickCount();
        }
        return landed;
    }

    /** The owner placed a block at {@code pos}: theirs to take out again, and saved. */
    public static void recordPlaced(ServerPlayer player, TributeRoomRegistry.Standing standing, BlockPos pos) {
        Edits edits = editsFor(standing, player);
        if (edits == null) return;
        BlockPos offset = offsetOf(standing, pos);
        edits.placed.add(offset);
        edits.pending.add(offset);
    }

    /**
     * The owner took out a block they placed: its removal is saved. So is every other cell they placed,
     * read again at the save: one break can take more than its own cell with it (a door's other half, a
     * torch that stood on the block), and those go without an event of their own.
     */
    public static void recordBroken(ServerPlayer player, TributeRoomRegistry.Standing standing, BlockPos pos) {
        Edits edits = editsFor(standing, player);
        if (edits == null) return;
        edits.pending.add(offsetOf(standing, pos));
        edits.pending.addAll(edits.placed);
        edits.blockCameOut();
    }

    /**
     * A block that was not the owner's left the room (a visitor's, taken out again): anything the owner stood
     * on it may have come loose with it, so every cell they placed is read again and saved at once.
     */
    public static void onNeighbourGone(ServerLevel level, TributeRoomRegistry.Standing standing) {
        Edits edits = EDITS.get(standing.pairKey());
        if (edits == null || edits.placed.isEmpty()) return;
        edits.pending.addAll(edits.placed);
        edits.lastChangeTick = level.getServer().getTickCount();
        edits.blockCameOut();
    }

    /**
     * What the block at {@code pos} holds changed, though the block did not: a photo hung in a frame or turned.
     * Saved when the owner placed that block; nothing else in the room may be changed at all. For one taken out,
     * {@link #recordCameOut} as well.
     */
    public static void recordEdited(ServerLevel level, BlockPos pos) {
        if (EDITS.isEmpty()) return;
        TributeRoomRegistry.Standing standing = TributeRoomRegistry.at(level.dimension(), pos);
        Edits edits = standing == null ? null : EDITS.get(standing.pairKey());
        if (edits == null || !queueEdit(edits.placed, edits.pending, offsetOf(standing, pos))) return;
        edits.lastChangeTick = level.getServer().getTickCount();
    }

    /**
     * An item came out of the block the owner placed at {@code pos}, or that block fell with nobody breaking it:
     * the room is saved without it before it can be picked up, as for {@link #recordBroken}.
     */
    public static void recordCameOut(ServerLevel level, BlockPos pos) {
        if (EDITS.isEmpty()) return;
        TributeRoomRegistry.Standing standing = TributeRoomRegistry.at(level.dimension(), pos);
        Edits edits = standing == null ? null : EDITS.get(standing.pairKey());
        if (edits == null || !edits.cameOutOf(offsetOf(standing, pos))) return;
        edits.lastChangeTick = level.getServer().getTickCount();
    }

    /** Queue {@code offset} to be saved when it is one of the owner's {@code placed} cells; whether it was. */
    static boolean queueEdit(Set<BlockPos> placed, Set<BlockPos> pending, BlockPos offset) {
        if (!placed.contains(offset)) return false;
        pending.add(offset);
        return true;
    }

    private static Edits editsFor(TributeRoomRegistry.Standing standing, ServerPlayer player) {
        if (standing.owner().isEmpty()) return null;
        Edits before = EDITS.get(standing.pairKey());
        Edits edits = EDITS.compute(standing.pairKey(),
            (k, e) -> e != null && e.owner.equals(standing.owner()) ? e : new Edits(standing.owner()));
        // Read ahead, so the save this leads to finds the room in memory.
        if (edits != before) TributeRoomStore.loadToEditAsync(standing.owner(), standing.key());
        edits.ownerName = player.getGameProfile().getName();
        edits.lastChangeTick = player.getServer() == null ? 0 : player.getServer().getTickCount();
        return edits;
    }

    private static BlockPos offsetOf(TributeRoomRegistry.Standing standing, BlockPos pos) {
        return pos.subtract(standing.origin());
    }

    // ---- structure hooks -------------------------------------------------------

    /** The pair was stamped again: the same owner's room keeps its edits, anything else starts afresh. */
    static void onRoomChanged(int pairKey, String owner) {
        Edits edits = EDITS.get(pairKey);
        if (edits != null && !edits.owner.equals(owner)) EDITS.remove(pairKey);
    }

    /** The pair's room is about to be erased: save what is unsaved while it can still be read, then forget it. */
    static void onRoomGone(int pairKey) {
        TributeRoomRegistry.Standing standing = TributeRoomRegistry.byPair(pairKey);
        MinecraftServer server = net.neoforged.neoforge.server.ServerLifecycleHooks.getCurrentServer();
        if (standing != null && server != null) flush(server, standing, TributeRoomStore.LAST_WAIT);
        EDITS.remove(pairKey);
        if (standing != null && !standing.owner().isEmpty()) TributeRoomStore.doneEditing(standing.owner(), standing.key());
    }

    // ---- saving ----------------------------------------------------------------

    /** Every second: save each room left alone for {@link #SAVE_DELAY_TICKS}. At once when a block came out. */
    public static void tick(MinecraftServer server) {
        if (EDITS.isEmpty()) return;
        boolean check = server.getTickCount() % CHECK_INTERVAL_TICKS == 0;
        for (Map.Entry<Integer, Edits> entry : EDITS.entrySet()) {
            Edits edits = entry.getValue();
            if (!edits.isDue(server.getTickCount(), check)) continue;
            TributeRoomRegistry.Standing standing = TributeRoomRegistry.byPair(entry.getKey());
            if (standing != null) flush(server, standing, edits.playWait());
        }
    }

    /**
     * The owner died or left: save every room they have unsaved edits in now, and forget what they
     * placed. A death visit may rebuild the room, so a block placed before it is no longer theirs to take
     * from a copy still standing on the train; that copy is as it was, and the save is the visit's.
     */
    public static void flushOwner(MinecraftServer server, UUID owner) {
        if (EDITS.isEmpty()) return;
        String id = TributeRoomStore.dashless(owner);
        for (Map.Entry<Integer, Edits> entry : EDITS.entrySet()) {
            if (!entry.getValue().owner.equals(id)) continue;
            TributeRoomRegistry.Standing standing = TributeRoomRegistry.byPair(entry.getKey());
            if (standing != null) {
                flush(server, standing, TributeRoomStore.LAST_WAIT);
                TributeRoomStore.doneEditing(standing.owner(), standing.key());
            }
            entry.getValue().placed.clear();
            entry.getValue().items.clear();
        }
    }

    /** Server stopping: queue every unsaved room. The caller waits on the store afterwards. */
    public static void flushAll(MinecraftServer server) {
        for (Integer pairKey : EDITS.keySet()) {
            TributeRoomRegistry.Standing standing = TributeRoomRegistry.byPair(pairKey);
            if (standing != null) flush(server, standing, TributeRoomStore.LAST_WAIT);
        }
    }

    public static void clear() {
        EDITS.clear();
        TributeRoomStore.doneEditing();
    }

    /**
     * Save {@code standing}'s changed cells: the owner first, so what they placed is out of their saved inventory,
     * then the room, waited for. Either failing puts the cells back, so a later pass tries again.
     */
    private static void flush(MinecraftServer server, TributeRoomRegistry.Standing standing, Duration wait) {
        Edits edits = EDITS.get(standing.pairKey());
        if (edits == null) return;
        if (edits.pending.isEmpty() || !edits.owner.equals(standing.owner())) return;
        ServerLevel level = server.getLevel(standing.dimension());
        if (level == null) return;
        Set<BlockPos> cells = edits.takePending();
        // A placed cell that is air again (its block broken, or taken with another) is theirs no longer.
        BlockPos origin = standing.origin();
        edits.placed.removeIf(off -> level.getBlockState(origin.offset(off)).isAir());
        edits.items.removeIf(off -> level.getBlockState(origin.offset(off)).isAir());
        ServerPlayer owner = ownerOf(server, edits.owner);
        TributeRoomStore.Landed landed = inOrder(() -> owner == null || MarketSave.now(owner),
            () -> write(level, standing, cells, edits.ownerName, wait));
        edits.saved(cells, landed, server.getTickCount());
        if (landed == TributeRoomStore.Landed.YES) return;
        LOGGER.warn("[DungeonTrain] tribute room: {}'s {} edit(s) on the train not saved yet ({})", edits.ownerName, cells.size(), landed);
    }

    /** The room only once the player is on disk. Pure ordering seam. */
    static TributeRoomStore.Landed inOrder(java.util.function.BooleanSupplier player,
                                           java.util.function.Supplier<TributeRoomStore.Landed> room) {
        return player.getAsBoolean() ? room.get() : TributeRoomStore.Landed.NO;
    }

    @org.jetbrains.annotations.Nullable
    private static ServerPlayer ownerOf(MinecraftServer server, String owner) {
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (TributeRoomStore.dashless(player.getUUID()).equals(owner)) return player;
        }
        return null;
    }

    /** Read {@code cells} (room-local) from the level, fold them onto the stored room and wait until that is on disk. */
    private static TributeRoomStore.Landed write(ServerLevel level, TributeRoomRegistry.Standing standing, Set<BlockPos> cells,
                                                 String name, Duration wait) {
        CompoundTag delta;
        try {
            delta = TributePhotos.settle(level.getServer(),
                CarriageBlockSnapshot.captureLevelCells(level, standing.origin(), standing.size(), cells, 0).tag());
        } catch (Throwable t) {
            LOGGER.warn("[DungeonTrain] tribute room: could not read {}'s edits on the train: {}", name, t.toString());
            return TributeRoomStore.Landed.NO;
        }
        String owner = standing.owner(), key = standing.key();
        int count = cells.size();
        return TributeRoomStore.await(() -> {
            Optional<TributeRoomBlob> stored = TributeRoomStore.loadToEdit(owner, key);
            if (stored.isEmpty()) {
                LOGGER.warn("[DungeonTrain] tribute room: {} built in their room on the train, but it has no save under '{}' to add to",
                    name, key);
                return false;
            }
            TributeRoomBlob base = stored.get();
            TributeRoomBlob next = base.saved(fold(base.snapshot(), delta),
                name.isBlank() ? base.ownerName() : name, System.currentTimeMillis(), key);
            if (!TributeRoomStore.saveOver(base, next)) return false;
            LOGGER.info("[DungeonTrain] tribute room: {}'s {} edit(s) on the train saved (rev {})", next.ownerName(), count, next.revision());
            return true;
        }, wait);
    }

    /**
     * {@code delta}'s cells folded onto {@code base}, the base's entities kept: a live room holds mobs,
     * drops and riders that are not the owner's build. Only the base's cells change; everything else in it
     * (entities, size, version) is kept exactly as stored. Pure; neither tag is changed. What did not change is
     * shared with {@code base}, not copied (a full room is slow to copy), so nothing may change either afterwards.
     *
     * @param base a {@link TributeRoomBlob}'s snapshot, so without Cosmic Apples; only {@code delta} is checked for them
     */
    static CompoundTag fold(CompoundTag base, CompoundTag delta) {
        Map<Long, Tag> byPos = new LinkedHashMap<>();
        putCells(byPos, base.getList("cells", Tag.TAG_COMPOUND));
        putCells(byPos, CosmicAppleNbtStrip.withoutApples(delta).getList("set", Tag.TAG_COMPOUND));
        for (Tag gone : delta.getList("del", Tag.TAG_INT_ARRAY)) {
            int[] p = ((IntArrayTag) gone).getAsIntArray();
            if (p.length == 3) byPos.remove(BlockPos.asLong(p[0], p[1], p[2]));
        }
        ListTag cells = new ListTag();
        cells.addAll(byPos.values());
        CompoundTag out = new TributeRoomBlob.AppleFree();
        for (String key : base.getAllKeys()) out.put(key, base.get(key));
        out.put("cells", cells);
        return out;
    }

    /** {@code cells} by where they are; a later one takes an earlier one's place. */
    private static void putCells(Map<Long, Tag> byPos, ListTag cells) {
        for (Tag cell : cells) {
            int[] p = ((CompoundTag) cell).getIntArray("p");
            if (p.length == 3) byPos.put(BlockPos.asLong(p[0], p[1], p[2]), cell);
        }
    }
}
