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

    /** Luck I claims this many candidates (inclusive range). */
    public static final int LUCK_I_MIN_BONUS = 3;
    public static final int LUCK_I_MAX_BONUS = 7;
    /** Luck II and up claims this many candidates (inclusive range). */
    public static final int LUCK_II_MIN_BONUS = 5;
    public static final int LUCK_II_MAX_BONUS = 10;
    /** How many candidate stacks are baked per chest — the most Luck can ever add. */
    public static final int MAX_LUCKY_BONUS = LUCK_II_MAX_BONUS;
    /** Luck attribute value at which the Luck II range applies. */
    private static final float LUCK_II_THRESHOLD = 2.0f;
    /** Extra rolls of a vault's Best tier Luck I adds (Best twice in all). */
    public static final int LUCK_I_VAULT_BEST_EXTRA = 1;
    /** Extra rolls of a vault's Best tier Luck II and up adds (Best three times in all). */
    public static final int LUCK_II_VAULT_BEST_EXTRA = 2;
    /** A vase bakes (and a lucky breaker can claim) exactly this many bonus stacks. */
    public static final int VASE_BONUS = 1;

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
     * How many of the candidates a lucky opener claims: Luck I rolls 3–7, Luck II and up
     * rolls 5–10. Zero for no or negative luck (Bad Luck never removes items).
     */
    public static int bonusCountFor(float luck, RandomSource random) {
        if (luck <= 0f) return 0;
        int min = luck >= LUCK_II_THRESHOLD ? LUCK_II_MIN_BONUS : LUCK_I_MIN_BONUS;
        int max = luck >= LUCK_II_THRESHOLD ? LUCK_II_MAX_BONUS : LUCK_I_MAX_BONUS;
        return min + random.nextInt(max - min + 1);
    }

    /**
     * How many of a vault's extra Basic roll ({@code extraRolled} items) a player unlocking it keeps, for a
     * vault with no Best tier (one with a Best tier repeats that instead, {@link #vaultBestExtraRolls}):
     * all of it with Luck II and up (double the drops), half with Luck I (1.5x; an odd count rounds
     * up on a coin flip so the average stays exact), none otherwise (Bad Luck never removes items).
     */
    public static int vaultExtraCount(float luck, int extraRolled, RandomSource random) {
        if (luck <= 0f || extraRolled <= 0) return 0;
        if (luck >= LUCK_II_THRESHOLD) return extraRolled;
        int half = extraRolled / 2;
        return extraRolled % 2 == 1 && random.nextBoolean() ? half + 1 : half;
    }

    /**
     * How many extra times a vault's Best tier rolls for a player unlocking it: once more with Luck I
     * (Best twice), twice more with Luck II and up (Best three times), never otherwise (Bad Luck never
     * removes items). Fixed, not random, so a lucky player always gets the same reward.
     */
    public static int vaultBestExtraRolls(float luck) {
        if (luck <= 0f) return 0;
        return luck >= LUCK_II_THRESHOLD ? LUCK_II_VAULT_BEST_EXTRA : LUCK_I_VAULT_BEST_EXTRA;
    }

    /**
     * How many of a vase's candidates a lucky breaker claims: with any Luck at all, the single
     * baked stack half the time; zero otherwise (Bad Luck never removes items). A coin flip
     * rather than a tiered range because a vase only ever holds one item to begin with.
     */
    public static int vaseBonusFor(float luck, RandomSource random) {
        if (luck <= 0f) return 0;
        return random.nextBoolean() ? VASE_BONUS : 0;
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
