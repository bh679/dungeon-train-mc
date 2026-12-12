package games.brennan.dungeontrain.editor;

import games.brennan.dungeontrain.registry.ModItems;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.BarrelBlock;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.List;

/**
 * The Luck-potion bonus for train loot: a handful of extra stacks pre-rolled from the
 * chest's own pool at placement and spent the first time a player opens the chest.
 *
 * <p>Why pre-roll rather than roll at open time: the pool a chest was rolled from can
 * come from the contents store, a variant-linked loot prefab or
 * {@link BlockLootDefaults}, and none of that is recoverable from a block position
 * once the carriage is on the rails. Baking the candidates up front keeps the open-time
 * hook ({@code LuckyLootEvents}) trivial and keeps the bonus deterministic per seed —
 * only <em>whether</em> it is claimed depends on who opens the chest.</p>
 *
 * <p>Storage: the BE's NeoForge persistent data ({@code NeoForgeData.dt_lucky_bonus}),
 * which every vanilla container BE round-trips through
 * {@code loadAdditional}/{@code saveAdditional}, so the bonus survives placement,
 * Sable block moves, carriage snapshots and save/load with no extra plumbing.</p>
 */
public final class LuckyBonusRoller {

    /** NBT key under {@code NeoForgeData} holding the pre-rolled bonus stacks. */
    public static final String NBT_KEY = "dt_lucky_bonus";
    /** NeoForge's per-BE persistent-data compound (see {@code BlockEntity#getPersistentData}). */
    static final String NBT_NEOFORGE_DATA = "NeoForgeData";

    /**
     * Bonus items a lucky opener claims per Luck level (inclusive ranges): row 0 is Luck I, the last row
     * Luck V and up. Luck I and II keep their original 3-7 and 5-10; each level past that adds 3 to both ends.
     */
    private static final int[][] CHEST_BONUS = {{3, 7}, {5, 10}, {8, 13}, {11, 16}, {14, 20}};
    /** The highest Luck level with its own row; stronger Luck rolls as this one. */
    public static final int MAX_LUCK_LEVEL = CHEST_BONUS.length;
    /**
     * How many candidate stacks are baked per chest: the most Luck can ever add. Each candidate is
     * seeded by its own slot key, so raising this only appends candidates: the first ones are unchanged.
     */
    public static final int MAX_LUCKY_BONUS = CHEST_BONUS[CHEST_BONUS.length - 1][1];
    /** A vase's bonus: a quarter of an item per Luck level, on top of a quarter (Luck I = half an item). */
    private static final int VASE_QUARTERS_BASE = 1;
    /**
     * Bad Luck I and II-and-up: how many of a chest's rolled items crumble (inclusive ranges). A chest
     * always keeps at least one ({@link #crumbleCountFor}).
     */
    private static final int[][] CHEST_CRUMBLE = {{1, 3}, {3, 6}};
    /** A vase bakes (and a lucky breaker can claim) at most this many bonus stacks. */
    public static final int VASE_BONUS = 2;

    /**
     * Slot key base for the bonus rolls. Real container slots top out at 54, so bonus
     * keys can never collide with — and therefore never correlate with — a real slot's roll.
     */
    private static final int BONUS_SLOT_BASE = 0x1000;

    private LuckyBonusRoller() {}

    /** Only chests and barrels carry an open-time bonus — the same set the achievement counter calls "loot". */
    public static boolean isBonusContainer(BlockState state) {
        return state.getBlock() instanceof ChestBlock || state.getBlock() instanceof BarrelBlock;
    }

    /** Vases (decorated pots) carry a single break-time bonus instead — see {@link #vaseBonusFor}. */
    public static boolean isVase(BlockState state) {
        return ContainerContentsRoller.isDecoratedPot(state);
    }

    /**
     * Roll {@code candidates} candidate stacks for one container from {@code pool}, using the same
     * seed frame as the base roll — {@link #MAX_LUCKY_BONUS} for chests, {@link #VASE_BONUS}
     * for vases. Book placeholders are excluded so no pending community-book placeholder is
     * baked into a bonus that may never be handed out.
     *
     * @return the saved stacks, possibly empty if the pool held nothing eligible
     */
    static ListTag preRoll(ContainerContentsPool pool, BlockPos localPos, long worldSeed,
                           int carriageIndex, int diffIndex, int candidates, HolderLookup.Provider registries) {
        ContainerContentsPool eligible = withoutBookPlaceholders(pool);
        ListTag out = new ListTag();
        int totalWeight = eligible.totalWeight();
        if (eligible.isEmpty() || totalWeight <= 0) return out;
        for (int i = 0; i < candidates; i++) {
            int slotKey = BONUS_SLOT_BASE + i;
            ContainerContentsEntry picked =
                ContainerContentsRoller.pickEntry(eligible, totalWeight, localPos, worldSeed, carriageIndex, slotKey);
            if (picked == null || picked.isAir()) continue;
            int count = ContainerContentsRoller.rollItemCount(picked.minCount(), picked.count(), localPos, worldSeed, carriageIndex, slotKey);
            ItemStack stack = ContainerContentsRoller.rollItemStack(
                picked, count, localPos, worldSeed, carriageIndex, diffIndex, slotKey, registries);
            if (stack.isEmpty()) continue;
            out.add(stack.save(registries, new CompoundTag()));
        }
        return out;
    }

    /**
     * Return a copy of {@code beNbt} with the bonus list merged into its {@code NeoForgeData}
     * compound. An empty {@code bonus} leaves the tag untouched.
     */
    static CompoundTag withBonus(CompoundTag beNbt, ListTag bonus) {
        if (bonus.isEmpty()) return beNbt;
        CompoundTag out = beNbt.copy();
        CompoundTag data = out.contains(NBT_NEOFORGE_DATA, Tag.TAG_COMPOUND)
            ? out.getCompound(NBT_NEOFORGE_DATA).copy()
            : new CompoundTag();
        data.put(NBT_KEY, bonus);
        out.put(NBT_NEOFORGE_DATA, data);
        return out;
    }

    /** True if this BE still carries an unspent bonus. */
    public static boolean hasBonus(BlockEntity be) {
        return be.getPersistentData().contains(NBT_KEY, Tag.TAG_LIST);
    }

    /**
     * Read and <b>remove</b> the pre-rolled bonus from {@code be} — one shot, so a chest
     * opened without Luck can't be farmed later with a potion. Returns an empty list when
     * nothing was stored.
     */
    public static List<ItemStack> takeBonus(BlockEntity be, HolderLookup.Provider registries) {
        CompoundTag data = be.getPersistentData();
        if (!data.contains(NBT_KEY, Tag.TAG_LIST)) return List.of();
        ListTag list = data.getList(NBT_KEY, Tag.TAG_COMPOUND);
        data.remove(NBT_KEY);
        be.setChanged();
        List<ItemStack> stacks = new ArrayList<>(list.size());
        for (int i = 0; i < list.size(); i++) {
            ItemStack stack = ItemStack.parseOptional(registries, list.getCompound(i));
            if (!stack.isEmpty()) stacks.add(stack);
        }
        return List.copyOf(stacks);
    }

    /**
     * The Luck level {@code luck} rolls as: 0 for none, 1 for Luck I up to {@link #MAX_LUCK_LEVEL}; Bad Luck
     * is the matching negative level (-1 for Bad Luck I, -2 for Bad Luck II and worse).
     */
    public static int levelOf(float luck) {
        if (luck >= 1f) return Math.min(MAX_LUCK_LEVEL, (int) Math.floor(luck));
        if (luck <= -1f) return -Math.min(CHEST_CRUMBLE.length, (int) Math.floor(-luck));
        return 0;
    }

    /**
     * How many of the candidates a lucky opener claims: Luck I rolls 3-7, Luck II 5-10, Luck III 8-13,
     * Luck IV 11-16, Luck V and up 14-20. Zero for no Luck or Bad Luck ({@link #crumbleCountFor} covers that).
     */
    public static int bonusCountFor(float luck, RandomSource random) {
        int level = levelOf(luck);
        if (level <= 0) return 0;
        int[] range = CHEST_BONUS[level - 1];
        return range[0] + random.nextInt(range[1] - range[0] + 1);
    }

    /**
     * How many of a chest's {@code rolledItems} crumble for a Bad Luck opener: Bad Luck I loses 1-3, Bad
     * Luck II and worse 3-6, but at least one item always stays. Zero without Bad Luck.
     */
    public static int crumbleCountFor(float luck, int rolledItems, RandomSource random) {
        int level = levelOf(luck);
        if (level >= 0 || rolledItems <= 1) return 0;
        int[] range = CHEST_CRUMBLE[-level - 1];
        int wanted = range[0] + random.nextInt(range[1] - range[0] + 1);
        return Math.min(wanted, rolledItems - 1);
    }

    /**
     * How many of a vase's candidates a lucky breaker claims. Each Luck level is worth a quarter of an item
     * on top of a quarter: Luck I half an item (a 50% chance of one), II 75%, III one for sure, IV one plus a
     * 25% chance of a second, V and up one plus 50%. Zero without Luck.
     */
    public static int vaseBonusFor(float luck, RandomSource random) {
        int level = levelOf(luck);
        if (level <= 0) return 0;
        int quarters = VASE_QUARTERS_BASE + level;
        int whole = quarters / 4;
        int rest = quarters % 4;
        int count = whole + (rest > 0 && random.nextInt(4) < rest ? 1 : 0);
        return Math.min(count, VASE_BONUS);
    }

    /**
     * Whether a Bad Luck breaker's vase loses its own item: half the time with Bad Luck I, always with Bad
     * Luck II and worse. Never without Bad Luck.
     */
    public static boolean vaseCrumbles(float luck, RandomSource random) {
        int level = levelOf(luck);
        if (level >= 0) return false;
        return level <= -2 || random.nextBoolean();
    }

    private static ContainerContentsPool withoutBookPlaceholders(ContainerContentsPool pool) {
        List<ContainerContentsEntry> kept = new ArrayList<>(pool.size());
        for (ContainerContentsEntry e : pool.entries()) {
            if (!isBookPlaceholder(e)) kept.add(e);
        }
        if (kept.size() == pool.size()) return pool;
        return new ContainerContentsPool(List.copyOf(kept), pool.fillMin(), pool.fillMax(), pool.vaultKey(), pool.best());
    }

    static boolean isBookPlaceholder(ContainerContentsEntry entry) {
        Item item = ContainerContentsRoller.resolveItem(entry.itemId());
        return item != null && (item == ModItems.RANDOM_BOOK.get()
            || item == ModItems.RANDOM_PLAYERBOOK.get()
            || item == ModItems.RANDOM_LEADERBOARD_BOOK.get()
            || item == ModItems.RANDOM_STAT_BOOK.get()
            || item == ModItems.STATS_BOOK.get());
    }
}
