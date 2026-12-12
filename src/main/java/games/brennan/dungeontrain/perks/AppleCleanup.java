package games.brennan.dungeontrain.perks;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.item.CosmicAppleItem;
import games.brennan.dungeontrain.train.SharedCarriageRegistry;
import games.brennan.dungeontrain.train.Trains;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.AABB;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Leftover cosmic apples on the train while nobody online has a use for one ({@link AppleNeed#needed}): the
 * apples in its chests, barrels, shulker boxes and pots are hidden, each container remembering them
 * ({@link #NBT_KEY}), and apples lying on its carriages are discarded. When someone needs apples again (a new
 * life, a new unlock, a player joining) the hidden ones go back where they were. Nothing changes while an online
 * player is dead: their next life will want what they spilled. Shared carriages are left alone (an edit there
 * reads as the author's), and so are containers the first-apple boost has marked (it manages its own).
 * Swept every {@link #SWEEP_TICKS} over the loaded groups; a container is also brought up to date as it is
 * opened or broken, so one that loads later never shows a stale state.
 */
public final class AppleCleanup {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** Container persistent-data key: the list of {@code {Slot, Item}} apples taken out of it. */
    static final String NBT_KEY = "dt_apple_hidden";
    private static final String TAG_SLOT = "Slot";
    private static final String TAG_ITEM = "Item";
    /** Ticks between sweeps. */
    public static final int SWEEP_TICKS = 100;

    /**
     * False once a restore sweep found nothing hidden in the loaded groups, so the common case (apples
     * needed) skips the scan. A hide sets it again; it starts true because hidden apples outlive a restart.
     */
    private static volatile boolean maybeHidden = true;

    private AppleCleanup() {}

    /** What the train's apples should be doing now. */
    enum Mode { HIDE, RESTORE, IDLE }

    // ---- pure rules ----

    /**
     * {@link Mode#RESTORE} when someone online needs an apple; {@link Mode#HIDE} when nobody does and everyone
     * online is alive; otherwise {@link Mode#IDLE} (perks off, nobody online, or someone between lives).
     */
    static Mode mode(boolean perksOn, int online, boolean anyDead, boolean needed) {
        if (!perksOn || online <= 0) return Mode.IDLE;
        if (needed) return Mode.RESTORE;
        return anyDead ? Mode.IDLE : Mode.HIDE;
    }

    /**
     * Where a hidden apple goes back: its own slot if empty, else the first empty slot, else -1 (it stays
     * hidden). {@code empty[s]} says whether slot {@code s} is free now.
     */
    static int restoreSlot(int ownSlot, boolean[] empty) {
        if (ownSlot >= 0 && ownSlot < empty.length && empty[ownSlot]) return ownSlot;
        for (int s = 0; s < empty.length; s++) if (empty[s]) return s;
        return -1;
    }

    // ---- server ----

    static Mode mode(MinecraftServer server) {
        if (server == null) return Mode.IDLE;
        List<ServerPlayer> players = server.getPlayerList().getPlayers();
        boolean anyDead = false;
        for (ServerPlayer p : players) anyDead |= !p.isAlive();
        boolean perksOn = PerksGate.isOn();
        boolean needed = perksOn && !players.isEmpty() && AppleNeed.needed(server);
        return mode(perksOn, players.size(), anyDead, needed);
    }

    /** Every {@link #SWEEP_TICKS}: hide or restore the apples in every loaded train group. */
    public static void tick(MinecraftServer server) {
        Mode mode = mode(server);
        if (mode == Mode.IDLE || (mode == Mode.RESTORE && !maybeHidden)) return;
        int changed = 0;
        int dropped = 0;
        boolean stillHidden = false;
        for (ServerLevel level : server.getAllLevels()) {
            for (Trains.Carriage group : Trains.allCarriages(level)) {
                UUID subLevel = group.ship().subLevelId();
                for (BlockEntity be : containersOf(level, TimedPotApple.groupBox(group))) {
                    BlockPos p = be.getBlockPos();
                    if (SharedCarriageRegistry.resolve(subLevel, p.getX(), p.getY(), p.getZ()) != null) continue;
                    if (apply(be, mode)) changed++;
                    stillHidden |= hasHidden(be);
                }
                if (mode == Mode.HIDE) dropped += discardDropped(level, group);
            }
        }
        if (mode == Mode.HIDE && changed > 0) maybeHidden = true;
        if (mode == Mode.RESTORE && !stillHidden) maybeHidden = false;
        if (changed > 0 || dropped > 0) {
            LOGGER.info("[DT-AppleCleanup] {}: {} containers, {} dropped apples discarded",
                mode == Mode.HIDE ? "nobody needs apples, hid them in" : "apples needed again, restored", changed, dropped);
        }
    }

    /** The container at {@code pos} is being opened or broken: bring it up to date first. */
    public static void sync(ServerLevel level, BlockPos pos) {
        BlockEntity be = level.getBlockEntity(pos);
        if (!(be instanceof Container)) return;
        Mode mode = mode(level.getServer());
        if (mode == Mode.IDLE) return;
        if (mode == Mode.RESTORE) {
            if (hasHidden(be)) apply(be, mode); // only ever marked on the train's own carriages
            return;
        }
        if (onTrainUnshared(level, pos) && apply(be, mode)) maybeHidden = true;
    }

    /** True when {@code pos} is inside a train group's carriages and not in a shared carriage. */
    private static boolean onTrainUnshared(ServerLevel level, BlockPos pos) {
        for (Trains.Carriage group : Trains.allCarriages(level)) {
            if (!TimedPotApple.groupBox(group).isInside(pos)) continue;
            return SharedCarriageRegistry.resolve(group.ship().subLevelId(), pos.getX(), pos.getY(), pos.getZ()) == null;
        }
        return false;
    }

    /** The chests, barrels, shulker boxes and pots in {@code box}. */
    private static List<BlockEntity> containersOf(ServerLevel level, BoundingBox box) {
        List<BlockEntity> out = new ArrayList<>();
        for (Container c : CosmicAppleDrops.containersIn(level, box)) out.add((BlockEntity) c);
        out.addAll(CosmicAppleDrops.potsIn(level, box));
        return out;
    }

    /** Hide or restore {@code be}'s apples. True when anything moved. */
    static boolean apply(BlockEntity be, Mode mode) {
        if (!(be instanceof Container c) || be.getLevel() == null) return false;
        if (FirstAppleBoost.marker(be) != null) return false; // the boost's container: it settles its own
        HolderLookup.Provider registries = be.getLevel().registryAccess();
        return switch (mode) {
            case HIDE -> hide(be, c, registries);
            case RESTORE -> restore(be, c, registries);
            case IDLE -> false;
        };
    }

    private static boolean hide(BlockEntity be, Container c, HolderLookup.Provider registries) {
        CompoundTag data = be.getPersistentData();
        ListTag hidden = data.getList(NBT_KEY, Tag.TAG_COMPOUND);
        int before = hidden.size();
        for (int s = 0; s < c.getContainerSize(); s++) {
            ItemStack stack = c.getItem(s);
            if (!CosmicAppleItem.isCosmicApple(stack)) continue;
            CompoundTag entry = new CompoundTag();
            entry.putInt(TAG_SLOT, s);
            entry.put(TAG_ITEM, stack.save(registries));
            hidden.add(entry);
            c.setItem(s, ItemStack.EMPTY);
        }
        if (hidden.size() == before) return false;
        data.put(NBT_KEY, hidden);
        c.setChanged();
        return true;
    }

    private static boolean restore(BlockEntity be, Container c, HolderLookup.Provider registries) {
        CompoundTag data = be.getPersistentData();
        if (!data.contains(NBT_KEY, Tag.TAG_LIST)) return false;
        ListTag hidden = data.getList(NBT_KEY, Tag.TAG_COMPOUND);
        ListTag left = new ListTag();
        boolean moved = false;
        for (int i = 0; i < hidden.size(); i++) {
            CompoundTag entry = hidden.getCompound(i);
            ItemStack stack = ItemStack.parseOptional(registries, entry.getCompound(TAG_ITEM));
            if (stack.isEmpty()) continue; // unreadable (item gone): nothing to give back
            int slot = restoreSlot(entry.getInt(TAG_SLOT), emptySlots(c));
            if (slot < 0) {
                left.add(entry);
                continue;
            }
            c.setItem(slot, stack);
            moved = true;
        }
        if (left.isEmpty()) data.remove(NBT_KEY);
        else data.put(NBT_KEY, left);
        c.setChanged();
        return moved;
    }

    private static boolean[] emptySlots(Container c) {
        boolean[] empty = new boolean[c.getContainerSize()];
        for (int s = 0; s < empty.length; s++) empty[s] = c.getItem(s).isEmpty();
        return empty;
    }

    private static boolean hasHidden(BlockEntity be) {
        return be.getPersistentData().contains(NBT_KEY, Tag.TAG_LIST);
    }

    /** Apples lying anywhere aboard {@code group} (the inflated box the carriage snapshots sweep). */
    private static int discardDropped(ServerLevel level, Trains.Carriage group) {
        var b = group.ship().worldAABB();
        AABB box = new AABB(b.minX() - 1, b.minY() - 1, b.minZ() - 1, b.maxX() + 1, b.maxY() + 2, b.maxZ() + 1);
        int n = 0;
        for (ItemEntity item : level.getEntitiesOfClass(ItemEntity.class, box,
                e -> e.isAlive() && CosmicAppleItem.isCosmicApple(e.getItem()))) {
            item.discard();
            n++;
        }
        return n;
    }
}
