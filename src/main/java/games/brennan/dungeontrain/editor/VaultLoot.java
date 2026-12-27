package games.brennan.dungeontrain.editor;

import games.brennan.dungeontrain.provenance.ItemProvenance;
import games.brennan.dungeontrain.provenance.ProvenanceScope;
import games.brennan.dungeontrain.block.VaultGreen;
import games.brennan.dungeontrain.block.VaultTribute;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.VaultBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.vault.VaultBlockEntity;
import net.minecraft.world.level.block.state.BlockState;

import javax.annotation.Nullable;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.OptionalInt;
import java.util.Optional;
import java.util.UUID;

/**
 * Vaults as loot containers. A vanilla vault rewards each player once, from a loot table, when
 * they use its key. Here the reward comes from a pool authored in the loot (C) menu instead, and
 * the pool's {@link ContainerContentsPool#vaultKey()} picks the key, which also picks the vault's
 * type: the ominous trial key makes an ominous vault, and DT's Dungeon Trial Key a green one
 * ({@link VaultGreen}).
 *
 * <p><b>Rolled per player, not at placement.</b> Placement ({@link #writeVault}) stores the pool
 * and its roll frame in the block entity's NeoForge data; {@code VaultServerMixin} rolls it when a
 * player unlocks the vault, salted with that player's UUID, so two players get two rewards while
 * one player gets the same reward from the same vault every time. Vanilla keeps doing the rest:
 * checking and taking the key, and remembering who has been rewarded.</p>
 *
 * <p><b>The item on show counts.</b> Whatever the vault is showing when the key goes in has its
 * weight multiplied by {@link #SHOWN_ITEM_WEIGHT_MULTIPLIER} in that player's Basic rolls
 * ({@link #withShownItemBoosted}). The Best tier is left as it is: the item on show comes from the
 * Basic entries ({@link #displayItem}).</p>
 *
 * <p>A vault with no authored pool takes the bundled {@link #DEFAULT_PREFAB} (or
 * {@link #OMINOUS_PREFAB}), hand-copied from vanilla's trial-chamber reward tables, every time.
 * {@link #GREEN_PREFAB} starts as a copy of the ominous one.
 * A vault is never empty the way a 20%-default chest can be.</p>
 */
public final class VaultLoot {

    /** Most items one player gets from one unlock: the pool's fill range is clamped to this. */
    public static final int VAULT_SLOTS = 9;

    /** How much heavier the item on show when the key goes in weighs in that player's Basic rolls. */
    static final int SHOWN_ITEM_WEIGHT_MULTIPLIER = 10;

    public static final String OMINOUS_KEY = "minecraft:ominous_trial_key";
    public static final String GREEN_KEY = "dungeontrain:dungeon_trial_key";
    /**
     * The tribute vault's type ({@code block.VaultTribute}), written as a pool's vault key. No item has this
     * id any more (saved Tribute Keys load as Trial Keys): the vault's real key is a Trial Key
     * ({@link #keyItem}), which doubles its cap. The id stays as the marker, so saved pools and templates keep
     * their tribute vaults.
     */
    public static final String TRIBUTE_KEY = "dungeontrain:tribute_key";

    /** Keys the menu's Key row cycles through, in order. Append to offer another. */
    static final List<String> KEY_CYCLE = List.of(ContainerContentsPool.DEFAULT_VAULT_KEY, OMINOUS_KEY, GREEN_KEY,
        TRIBUTE_KEY);

    public static final String DEFAULT_PREFAB = "trial_vault";
    public static final String OMINOUS_PREFAB = "ominous_trial_vault";
    public static final String GREEN_PREFAB = "green_trial_vault";
    public static final String TRIBUTE_PREFAB = "tribute_vault";

    /**
     * How many carriages further along the train a Dungeon Trial (green) vault's reward is rolled: its
     * stats, enchantment cap and potion strength come out as if found that much deeper. Its
     * {@code VaultStatBoost} multiplier then applies on top.
     */
    public static final int GREEN_CARRIAGE_BONUS = 2000;

    /** The most Dungeon Trial (green) keys one opening of a green vault gives, Luck's extra rolls included. */
    public static final int GREEN_KEY_LIMIT = 2;

    /** Sub-compound of the block entity's {@code NeoForgeData} holding the pool and its roll frame. */
    static final String TAG_VAULT = "dungeontrain_vault";
    private static final String NBT_NEOFORGE_DATA = "NeoForgeData";
    private static final String TAG_POOL = "pool";
    private static final String TAG_SEED = "seed";
    private static final String TAG_CARRIAGE = "carriage";
    /** The train carriage the vault stands in, when it was stamped in one ({@link ProvenanceScope}). */
    private static final String TAG_TRAIN_CARRIAGE = "train_carriage";
    private static final String TAG_DIFF = "diff";
    private static final String TAG_POS = "pos";

    private static final String NBT_CONFIG = "config";
    private static final String NBT_KEY_ITEM = "key_item";
    private static final String NBT_SERVER_DATA = "server_data";
    /** Game time before which a vault does not look for players: the clock of the world it was saved in. */
    private static final String NBT_RESUMES_AT = "state_updating_resumes_at";
    private static final String NBT_LOOT_TABLE = "loot_table";
    private static final String REWARD_TABLE = "minecraft:chests/trial_chambers/reward";
    private static final String REWARD_TABLE_OMINOUS = "minecraft:chests/trial_chambers/reward_ominous";

    private static final long PLAYER_MIX_HI = 0x9E3779B97F4A7C15L;
    private static final long PLAYER_MIX_LO = 0xC2B2AE3D27D4EB4FL;
    /** Seed salt per extra roll, so a lucky player's second roll ({@code pass} 1) differs from the first. */
    private static final long PASS_MIX = 0xD6E8FEB86659FD93L;
    /** Seed salt for a player's Luck coin at a vault, independent of every roll's picks. */
    private static final long COIN_MIX = 0x5851F42D4C957F2DL;
    /** Seed salt for the Best tier's roll, so its picks are independent of the Basic ones. */
    private static final long BEST_MIX = 0x8BB84B93962EACC9L;

    /** Parsed pools by their text: the display item re-reads the pool every couple of seconds. */
    private static final int POOL_CACHE_SIZE = 64;
    private static final Map<String, ContainerContentsPool> POOL_CACHE =
        new LinkedHashMap<>(POOL_CACHE_SIZE, 0.75f, true) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<String, ContainerContentsPool> eldest) {
                return size() > POOL_CACHE_SIZE;
            }
        };

    private VaultLoot() {}

    public static boolean isVault(BlockState state) {
        return state.is(Blocks.VAULT);
    }

    public static boolean isOminousKey(String key) {
        return OMINOUS_KEY.equals(key);
    }

    public static boolean isGreenKey(String key) {
        return GREEN_KEY.equals(key);
    }

    public static boolean isTributeKey(String key) {
        return TRIBUTE_KEY.equals(key);
    }

    /**
     * {@code diff} moved {@link #GREEN_CARRIAGE_BONUS} carriages further from spawn. The difficulty
     * tier reads the distance either side of spawn, so a negative index moves down, not up. Pure.
     */
    static int greenDiff(int diff) {
        return diff >= 0 ? diff + GREEN_CARRIAGE_BONUS : diff - GREEN_CARRIAGE_BONUS;
    }

    /** The key after {@code key} in {@link #KEY_CYCLE}; an unknown key starts the cycle over. */
    public static String nextKey(String key) {
        int i = KEY_CYCLE.indexOf(key);
        return KEY_CYCLE.get((i + 1) % KEY_CYCLE.size());
    }

    public static String defaultPrefabFor(String key) {
        if (isOminousKey(key)) return OMINOUS_PREFAB;
        if (isGreenKey(key)) return GREEN_PREFAB;
        if (isTributeKey(key)) return TRIBUTE_PREFAB;
        return DEFAULT_PREFAB;
    }

    /**
     * The default vault prefab for the key after the one {@code prefabId} defaults, following
     * {@link #KEY_CYCLE}; null for any prefab that is not one of the defaults.
     */
    @Nullable
    public static String otherDefaultPrefab(String prefabId) {
        for (String key : KEY_CYCLE) {
            if (defaultPrefabFor(key).equals(prefabId)) return defaultPrefabFor(nextKey(key));
        }
        return null;
    }

    /** The bundled vanilla-loot pool for a vault taking {@code key}. */
    public static ContainerContentsPool defaultPool(String key) {
        return LootPrefabStore.load(defaultPrefabFor(key))
            .map(LootPrefabStore.Data::pool)
            .orElse(ContainerContentsPool.empty())
            .withVaultKey(key);
    }

    /**
     * {@code pool} switched to {@code key}. A pool that is still exactly its key's default loot
     * follows the vault type to the other default; one the author has edited keeps its items.
     */
    public static ContainerContentsPool withKey(ContainerContentsPool pool, String key) {
        if (sameLoot(pool, defaultPool(pool.vaultKey()))) return defaultPool(key);
        return pool.withVaultKey(key);
    }

    static boolean sameLoot(ContainerContentsPool a, ContainerContentsPool b) {
        return a.fillMin() == b.fillMin() && a.fillMax() == b.fillMax() && a.entries().equals(b.entries())
            && java.util.Objects.equals(a.best(), b.best());
    }

    /** {@code state} as the vault type {@code pool}'s key makes: ominous or green for those keys. */
    public static BlockState stateFor(BlockState state, ContainerContentsPool pool) {
        if (!isVault(state)) return state;
        return typed(state, pool.vaultKey());
    }

    /** A vault state typed for {@code key}: at most one of ominous, green and tribute is set. */
    private static BlockState typed(BlockState state, String key) {
        BlockState green = VaultGreen.withGreen(state.setValue(VaultBlock.OMINOUS, isOminousKey(key)), isGreenKey(key));
        return VaultTribute.withTribute(green, isTributeKey(key));
    }

    /**
     * {@code state} as the vault type its rolled NBT says: ominous or green when {@link #writeVault}
     * gave it that key. Anything else, or a vault NBT this class never wrote, comes back unchanged.
     */
    public static BlockState stateForNbt(BlockState state, @Nullable CompoundTag nbt) {
        if (!isVault(state) || nbt == null) return state;
        if (!nbt.getCompound(NBT_NEOFORGE_DATA).contains(TAG_VAULT, Tag.TAG_COMPOUND)) return state;
        return typed(state, keyOfNbt(nbt));
    }

    /**
     * Re-type the placed vault at {@code worldPos} to match the key its block entity now carries.
     * Same block, so the block entity (and the pool just loaded into it) stays put.
     */
    public static void syncState(ServerLevel level, BlockPos worldPos) {
        BlockState state = level.getBlockState(worldPos);
        if (!isVault(state)) return;
        BlockEntity be = level.getBlockEntity(worldPos);
        if (be == null) return;
        BlockState typed = stateForNbt(state, be.saveWithFullMetadata(level.registryAccess()));
        if (typed != state) level.setBlock(worldPos, typed, Block.UPDATE_CLIENTS);
    }

    /**
     * The vault key {@link #writeVault} gave {@code nbt}: its stored pool's, which tells a tribute vault from a
     * trial vault (both take a Trial Key), else the config's key item for NBT whose pool does not parse.
     */
    static String keyOfNbt(CompoundTag nbt) {
        CompoundTag vault = nbt.getCompound(NBT_NEOFORGE_DATA).getCompound(TAG_VAULT);
        ContainerContentsPool pool = poolOf(vault);
        if (pool != null) return pool.vaultKey();
        return nbt.getCompound(NBT_CONFIG).getCompound(NBT_KEY_ITEM).getString("id");
    }

    /**
     * The vault's block entity NBT with {@code pool} installed: vanilla's config takes the pool's
     * key (and the matching vanilla table, which only shows if the pool goes missing), and the
     * pool plus its roll frame go under {@link #TAG_VAULT} for {@link #rollForPlayer}. The saved
     * clock is dropped: it is the editor world's, and would keep the vault dark until this world
     * had run as long.
     */
    public static CompoundTag writeVault(ContainerContentsPool pool, BlockPos localPos, long worldSeed,
                                         int carriageIndex, int diffIndex, @Nullable CompoundTag baseNbt,
                                         HolderLookup.Provider registries) {
        CompoundTag out = baseNbt == null ? new CompoundTag() : baseNbt.copy();
        CompoundTag config = out.getCompound(NBT_CONFIG).copy();
        config.put(NBT_KEY_ITEM, new ItemStack(keyItem(pool.vaultKey())).save(registries));
        // The green vault's default loot is the ominous loot, so it falls back to the same table.
        boolean ominousTable = isOminousKey(pool.vaultKey()) || isGreenKey(pool.vaultKey());
        config.putString(NBT_LOOT_TABLE, ominousTable ? REWARD_TABLE_OMINOUS : REWARD_TABLE);
        out.put(NBT_CONFIG, config);
        if (out.contains(NBT_SERVER_DATA, Tag.TAG_COMPOUND)) {
            CompoundTag serverData = out.getCompound(NBT_SERVER_DATA).copy();
            serverData.remove(NBT_RESUMES_AT);
            out.put(NBT_SERVER_DATA, serverData);
        }

        CompoundTag vault = new CompoundTag();
        vault.putString(TAG_POOL, LootPrefabStore.poolText(pool, BuiltInRegistries.BLOCK.getKey(Blocks.VAULT)));
        vault.putLong(TAG_SEED, worldSeed);
        vault.putInt(TAG_CARRIAGE, carriageIndex);
        vault.putInt(TAG_DIFF, diffIndex);
        // Only a train carriage's stamp names a carriage; tunnels and dimensional carriages pass other
        // indices in carriageIndex. Rewards are marked with it at unlock (ItemProvenance).
        ProvenanceScope.current().ifPresent(pIdx -> vault.putInt(TAG_TRAIN_CARRIAGE, pIdx));
        vault.putIntArray(TAG_POS, new int[] {localPos.getX(), localPos.getY(), localPos.getZ()});
        CompoundTag neo = out.getCompound(NBT_NEOFORGE_DATA).copy();
        neo.put(TAG_VAULT, vault);
        out.put(NBT_NEOFORGE_DATA, neo);
        return out;
    }

    /** The key item for {@code key}; an id that names no item falls back to the trial key. */
    static Item keyItem(String key) {
        if (isTributeKey(key)) return Items.TRIAL_KEY;
        ResourceLocation id = ResourceLocation.tryParse(key);
        Item item = id == null ? Items.AIR : BuiltInRegistries.ITEM.get(id);
        return item == Items.AIR ? Items.TRIAL_KEY : item;
    }

    /**
     * {@code player}'s reward from a DT vault, or empty when the vault carries no pool (a vanilla
     * vault, which keeps its loot table).
     */
    public static Optional<List<ItemStack>> rollForPlayer(BlockEntity be, UUID player,
                                                          HolderLookup.Provider registries) {
        return rollForPlayer(be, player, registries, 0);
    }

    /**
     * Roll number {@code pass} of {@code player}'s reward: pass 0 is the reward itself, a later pass
     * is one of Luck's extra Basic rolls ({@link VaultLuck#planFor}). Each
     * pass is its own fixed roll.
     */
    public static Optional<List<ItemStack>> rollForPlayer(BlockEntity be, UUID player,
                                                          HolderLookup.Provider registries, int pass) {
        CompoundTag vault = vaultTag(be);
        if (vault == null) return Optional.empty();
        ContainerContentsPool pool = poolOf(vault);
        if (pool == null) return Optional.empty();
        int[] p = vault.getIntArray(TAG_POS);
        BlockPos localPos = p.length == 3 ? new BlockPos(p[0], p[1], p[2]) : BlockPos.ZERO;
        long seed = rollSeed(vault.getLong(TAG_SEED), player, pass);
        int carriage = vault.getInt(TAG_CARRIAGE);
        int stored = vault.getInt(TAG_DIFF);
        int diff = isGreenKey(pool.vaultKey()) ? greenDiff(stored) : stored;
        ContainerContentsPool boosted = withShownItemBoosted(pool, shownItem(be));
        List<ItemStack> rolled = rollTiers(boosted, localPos, seed, carriage, diff, pass, registries);
        if (vault.contains(TAG_TRAIN_CARRIAGE)) {
            OptionalInt pIdx = OptionalInt.of(vault.getInt(TAG_TRAIN_CARRIAGE));
            for (ItemStack stack : rolled) ItemProvenance.markFresh(stack, pIdx);
        }
        return Optional.of(rolled);
    }

    /** What {@code be} is showing right now. Vanilla rolls the reward before unlocking, so this is still it. */
    private static ItemStack shownItem(BlockEntity be) {
        return be instanceof VaultBlockEntity vault ? vault.getSharedData().getDisplayItem() : ItemStack.EMPTY;
    }

    /**
     * {@code pool} with every Basic entry of {@code shown}'s item {@link #SHOWN_ITEM_WEIGHT_MULTIPLIER}
     * times as heavy. By item, not entry: the player sees "a diamond", whichever entry showed it. The
     * fill range, key and Best tier are kept. Nothing on show leaves the pool as it is.
     */
    static ContainerContentsPool withShownItemBoosted(ContainerContentsPool pool, ItemStack shown) {
        if (shown.isEmpty()) return pool;
        List<ContainerContentsEntry> entries = pool.entries().stream()
            .map(e -> ContainerContentsRoller.resolveItem(e.itemId()) == shown.getItem()
                ? e.withWeight(e.weight() * SHOWN_ITEM_WEIGHT_MULTIPLIER)
                : e)
            .toList();
        return new ContainerContentsPool(entries, pool.fillMin(), pool.fillMax(), pool.vaultKey(), pool.best());
    }

    /**
     * {@code reward} (in the order the player should see it: Basic, then Best, then Luck's Best rolls) as the
     * list to hand vanilla's vault, which ejects from the END of its list
     * ({@code VaultServerData#popNextItemToEject}): the same items, reversed.
     */
    public static List<ItemStack> ejectOrder(List<ItemStack> reward) {
        List<ItemStack> out = new java.util.ArrayList<>(reward);
        java.util.Collections.reverse(out);
        return List.copyOf(out);
    }

    /** A green vault's whole {@code reward} with at most {@link #GREEN_KEY_LIMIT} green keys in it. */
    public static List<ItemStack> limitGreenKeys(List<ItemStack> reward) {
        Item key = ContainerContentsRoller.resolveItem(ResourceLocation.parse(GREEN_KEY));
        return key == null || key == Items.AIR ? reward : limitItem(reward, key, GREEN_KEY_LIMIT);
    }

    /** {@code reward} with at most {@code limit} of {@code item}: the first ones stay, the rest are left out. */
    static List<ItemStack> limitItem(List<ItemStack> reward, Item item, int limit) {
        List<ItemStack> out = new java.util.ArrayList<>(reward.size());
        int left = limit;
        for (ItemStack stack : reward) {
            if (!stack.is(item)) {
                out.add(stack);
                continue;
            }
            int kept = Math.min(left, stack.getCount());
            if (kept > 0) out.add(stack.copyWithCount(kept));
            left -= kept;
        }
        return List.copyOf(out);
    }

    /**
     * One reward from {@code pool}: its Basic picks, then on {@code pass} 0 its Best tier's picks, so the
     * Best items always come out last. Falls back to the key's default loot rather than come up empty.
     */
    public static List<ItemStack> rollTiers(ContainerContentsPool pool, BlockPos localPos, long seed, int carriage,
                                     int diff, int pass, HolderLookup.Provider registries) {
        // At least one item: vanilla refuses the key on an empty reward, and the roll is the same
        // for this player every time, so an empty one would lock them out of this vault for good.
        ContainerContentsPool atLeastOne = pool.withFillMin(Math.max(1, pool.fillMin()));
        // Split: a reward rolled above the item's stack size ("totem 3-7") pays out as several items.
        List<ItemStack> rolled = ContainerContentsRoller.rollStacks(atLeastOne, VAULT_SLOTS, localPos, seed,
            carriage, diff, true, registries);
        // The Best tier rolls last, on the reward itself only: a Basic Luck extra (pass > 0) is Basic alone.
        if (pass == 0 && pool.hasBest()) {
            List<ItemStack> best = rollBest(pool, localPos, seed, carriage, diff, registries);
            if (!best.isEmpty()) {
                List<ItemStack> both = new java.util.ArrayList<>(rolled.size() + best.size());
                both.addAll(rolled);
                both.addAll(best);
                rolled = both;
            }
        }
        if (rolled.isEmpty()) {
            rolled = ContainerContentsRoller.rollStacks(defaultPool(pool.vaultKey()), VAULT_SLOTS, localPos, seed,
                carriage, diff, true, registries);
        }
        return rolled;
    }

    /** {@code pool}'s Best tier rolled alone on {@code seed} (a pass's roll seed); empty with no Best tier. */
    private static List<ItemStack> rollBest(ContainerContentsPool pool, BlockPos localPos, long seed, int carriage,
                                            int diff, HolderLookup.Provider registries) {
        if (!pool.hasBest()) return List.of();
        return ContainerContentsRoller.rollStacks(pool.best(), VAULT_SLOTS, localPos, seed ^ BEST_MIX, carriage,
            diff, true, registries);
    }

    /**
     * Roll number {@code pass} of {@code player}'s Best tier alone: pass 0 is the reward's own Best roll,
     * a later pass one of Luck's extra Best rolls ({@link VaultLuck#planFor}). Each pass
     * is its own fixed roll. Empty for a vault with no DT pool, no Best tier, or a Best tier that rolls
     * nothing (0-0), so the caller can fall back to a Basic extra.
     */
    public static Optional<List<ItemStack>> rollBestForPlayer(BlockEntity be, UUID player,
                                                              HolderLookup.Provider registries, int pass) {
        CompoundTag vault = vaultTag(be);
        if (vault == null) return Optional.empty();
        ContainerContentsPool pool = poolOf(vault);
        if (pool == null || !pool.hasBest()) return Optional.empty();
        int[] p = vault.getIntArray(TAG_POS);
        BlockPos localPos = p.length == 3 ? new BlockPos(p[0], p[1], p[2]) : BlockPos.ZERO;
        long seed = rollSeed(vault.getLong(TAG_SEED), player, pass);
        int stored = vault.getInt(TAG_DIFF);
        int diff = isGreenKey(pool.vaultKey()) ? greenDiff(stored) : stored;
        List<ItemStack> best = rollBest(pool, localPos, seed, vault.getInt(TAG_CARRIAGE), diff, registries);
        if (best.isEmpty()) return Optional.empty();
        if (vault.contains(TAG_TRAIN_CARRIAGE)) {
            OptionalInt pIdx = OptionalInt.of(vault.getInt(TAG_TRAIN_CARRIAGE));
            for (ItemStack stack : best) ItemProvenance.markFresh(stack, pIdx);
        }
        return Optional.of(best);
    }

    /**
     * The coin that settles {@code player}'s Luck chance at this vault ({@link VaultLuck#planFor}): fixed per
     * vault and player, like the rolls themselves, so a lucky player always gets the same reward. A vault
     * with no DT data (a vanilla one) seeds it from its position.
     */
    public static boolean luckCoin(BlockEntity be, UUID player) {
        CompoundTag vault = vaultTag(be);
        long base = vault != null ? vault.getLong(TAG_SEED) : be.getBlockPos().asLong();
        return RandomSource.create(rollSeed(base, player, 0) ^ COIN_MIX).nextBoolean();
    }

    /**
     * How deep the vault stands, in carriages from spawn: its difficulty frame's distance either side
     * ({@link #TAG_DIFF}). 0 for a vault with no DT data. Sizes a tribute vault's payout.
     */
    public static int depthOf(BlockEntity be) {
        CompoundTag vault = vaultTag(be);
        return vault == null ? 0 : Math.abs(vault.getInt(TAG_DIFF));
    }

    /** Does {@code be} carry a DT pool? False for a vanilla vault, which keeps its loot table. */
    public static boolean hasPool(BlockEntity be) {
        CompoundTag vault = vaultTag(be);
        return vault != null && poolOf(vault) != null;
    }

    /** The roll seed for {@code player}'s pass {@code pass}; pass 0 keeps the original per-player seed. */
    static long rollSeed(long worldSeed, UUID player, int pass) {
        return worldSeed ^ playerSalt(player) ^ (pass * PASS_MIX);
    }

    /** Seed salt for one player: distinct per UUID, stable across sessions. */
    static long playerSalt(UUID player) {
        return player.getMostSignificantBits() * PLAYER_MIX_HI ^ player.getLeastSignificantBits() * PLAYER_MIX_LO;
    }

    /** An item to show spinning inside the vault, weighted like the pool; empty for a vanilla vault. */
    public static Optional<ItemStack> displayItem(BlockEntity be, RandomSource random) {
        CompoundTag vault = vaultTag(be);
        if (vault == null) return Optional.empty();
        ContainerContentsPool pool = poolOf(vault);
        if (pool == null) return Optional.empty();
        int total = pool.totalWeight();
        if (total <= 0) return Optional.of(ItemStack.EMPTY);
        int pick = random.nextInt(total);
        for (ContainerContentsEntry e : pool.entries()) {
            pick -= e.weight();
            if (pick < 0) {
                if (e.isAir()) return Optional.of(ItemStack.EMPTY);
                Item item = ContainerContentsRoller.resolveItem(e.itemId());
                return Optional.of(item == null ? ItemStack.EMPTY : new ItemStack(item));
            }
        }
        return Optional.of(ItemStack.EMPTY);
    }

    /**
     * Each item's chance in percent of being the one this vault shows (and rolls per slot), as
     * {@link #displayItem} weights it: an id in several entries sums their weights. Empty for a vanilla
     * vault, whose rewards are a loot table the server alone can roll.
     */
    public static Map<ResourceLocation, Double> chanceByItem(BlockEntity be) {
        CompoundTag vault = vaultTag(be);
        ContainerContentsPool pool = vault == null ? null : poolOf(vault);
        if (pool == null) return Map.of();
        int total = pool.totalWeight();
        if (total <= 0) return Map.of();
        Map<ResourceLocation, Integer> weights = new LinkedHashMap<>();
        for (ContainerContentsEntry e : pool.entries()) {
            if (e.isAir() || e.weight() <= 0) continue;
            Item item = ContainerContentsRoller.resolveItem(e.itemId());
            if (item == null || item == Items.AIR) continue;
            weights.merge(BuiltInRegistries.ITEM.getKey(item), e.weight(), Integer::sum);
        }
        Map<ResourceLocation, Double> out = new LinkedHashMap<>();
        weights.forEach((id, w) -> out.put(id, 100.0 * w / total));
        return out;
    }

    @Nullable
    private static CompoundTag vaultTag(BlockEntity be) {
        if (be == null) return null;
        CompoundTag neo = be.getPersistentData();
        return neo.contains(TAG_VAULT, Tag.TAG_COMPOUND) ? neo.getCompound(TAG_VAULT) : null;
    }

    @Nullable
    private static ContainerContentsPool poolOf(CompoundTag vault) {
        String text = vault.getString(TAG_POOL);
        if (text.isEmpty()) return null;
        synchronized (POOL_CACHE) {
            ContainerContentsPool cached = POOL_CACHE.get(text);
            if (cached != null) return cached;
        }
        ContainerContentsPool parsed = LootPrefabStore.poolFromText(text).orElse(null);
        if (parsed == null) return null;
        synchronized (POOL_CACHE) {
            POOL_CACHE.put(text, parsed);
        }
        return parsed;
    }
}
