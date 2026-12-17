package games.brennan.dungeontrain.perks.tier1;

import com.mojang.logging.LogUtils;
import games.brennan.adventureitemstats.api.StatsModifier;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.difficulty.DifficultyProgression;
import games.brennan.dungeontrain.difficulty.ItemStatLevelScaling;
import games.brennan.dungeontrain.perks.net.CraftLevelTierPacket;
import games.brennan.dungeontrain.perks.Perks;
import games.brennan.dungeontrain.perks.TierOnePerks;
import games.brennan.dungeontrain.registry.ModDataAttachments;
import games.brennan.dungeontrain.train.TrainCarriageAppender;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.Container;
import net.minecraft.world.inventory.CraftingContainer;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.MaceItem;
import net.minecraft.world.item.TieredItem;
import net.minecraft.world.item.component.ItemAttributeModifiers;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Craft Level Stats (Crafter): gear you craft gets stats measured against the chest loot of the
 * level you are in. The loot roller stamps chest gear at the full level tier with
 * {@code StatsModifier.applyStats(stack, rng, primaryStatBonus(stack, levelTier))}, whatever its
 * material; this does the same on {@code ItemCraftedEvent}, at a lower <em>rolled</em> tier:
 * <pre>rolledTier = floor(levelTier * q * ceiling(rank)),  q = best of (1 + rank) uniforms
 * ceiling(rank) = 1 - 0.5 * 0.9^(rank - 1)</pre>
 * The ceiling starts at half the chest tier and each rank closes a tenth of the remaining gap, so
 * a crafted item never reaches the level's chest-loot tier but every rank gets closer.
 *
 * <p>Never worse than vanilla: every stat AIS rolls is floored at the item's own vanilla value
 * ({@link #floored}), so a bad roll just leaves that stat as crafted. The crafting result slot
 * previews the range ({@link #statRanges}, drawn by {@code client.CraftLevelStatsTooltip}); the
 * server sends the level tier it would use ({@link CraftLevelTierPacket}).</p>
 *
 * <p>Combining two of the same item in the grid (vanilla's repair recipe) is not a fresh craft: AIS
 * already carries the primary item's stats over (primary = left-most, then higher). With the perk,
 * each stat the secondary item has higher is rerolled between the two; the rest keep the primary's
 * ({@link #mergeCombined}). No level-tier stamp on a combine.</p>
 *
 * <p>Max durability rolls at the same tier, on everything craftable that wears ({@link #rollMaxDurability}),
 * the way found gear does: between vanilla and {@code ItemStatLevelScaling.maxDurabilityFactor}. A
 * combine needs nothing here, as vanilla already gives it the higher max of the two.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class CraftLevelStats {

    private static final Logger LOGGER = LogUtils.getLogger();
    /** Ceiling at rank 1, as a share of the chest-loot tier. */
    public static final double CEILING_AT_RANK_ONE = 0.5;
    /** Share of the remaining gap to chest loot each further rank leaves open. */
    public static final double CEILING_GAP_KEPT_PER_RANK = 0.9;
    /** AIS's best stat roll (its {@code StatsRoller.MAX_FACTOR}); the range preview's top end. */
    public static final double BEST_ROLL_FACTOR = 1.5;
    /** The player base AIS adds before scaling attack damage / attack speed (its own constants). */
    static final double PLAYER_BASE_ATTACK_DAMAGE = 1.0;
    static final double PLAYER_BASE_ATTACK_SPEED = 4.0;
    /** How often (ticks) the level tier is re-checked for the client preview. */
    private static final int TIER_SYNC_INTERVAL = 20;
    private static final Map<UUID, Integer> LAST_SENT_TIER = new ConcurrentHashMap<>();

    private CraftLevelStats() {}

    // ---------------- pure maths ----------------

    /** Best of {@code 1 + rank} uniform draws: rises toward 1 with rank. */
    public static double qualityRoll(int rank, RandomSource rng) {
        double best = 0;
        for (int i = 0; i <= Math.max(0, rank); i++) best = Math.max(best, rng.nextDouble());
        return best;
    }

    /** Highest share of the chest-loot tier reachable at {@code rank}; 0 at rank 0, always below 1. */
    public static double ceiling(int rank) {
        if (rank <= 0) return 0;
        return 1.0 - (1.0 - CEILING_AT_RANK_ONE) * Math.pow(CEILING_GAP_KEPT_PER_RANK, rank - 1);
    }

    /**
     * Average share of the chest-loot tier at {@code rank}, before the tier is floored: the best of
     * {@code 1 + rank} uniform draws averages {@code (r + 1) / (r + 2)}, times the {@link #ceiling}.
     */
    public static double averageShare(int rank) {
        if (rank <= 0) return 0;
        return ceiling(rank) * (rank + 1) / (rank + 2.0);
    }

    /** The tier the crafted item is stamped at; always below {@code levelTier}. */
    public static int rolledTier(int levelTier, double quality, int rank) {
        if (levelTier <= 0) return 0;
        double q = Math.max(0, Math.min(1, quality)) * ceiling(rank);
        return Math.min(levelTier - 1, (int) Math.floor(levelTier * q));
    }

    /** The best tier a craft can be stamped at: {@link #rolledTier} with a perfect quality roll. */
    public static int maxTier(int levelTier, int rank) {
        return rolledTier(levelTier, 1.0, rank);
    }

    /** A rolled modifier amount floored at its vanilla amount: never worse than an unperked craft. */
    public static double floorAmount(double rolled, double vanilla) {
        return Math.max(rolled, vanilla);
    }

    /**
     * Highest modifier amount the stamp can give: AIS's best roll on the effective value
     * ({@code (base + amount) * factor - base}) plus the flat bonus on the primary stat, floored at vanilla.
     */
    public static double maxAmount(double playerBase, double vanillaAmount, boolean primaryStat, double primaryStatBonus) {
        double rolled = (playerBase + vanillaAmount) * BEST_ROLL_FACTOR - playerBase;
        return floorAmount(primaryStat ? rolled + primaryStatBonus : rolled, vanillaAmount);
    }

    /**
     * A combined stat: the primary's amount, or, when the secondary's is higher, a roll between the
     * two ({@code u} in [0, 1)). Higher amount is better for every rolled stat (attack speed's
     * modifier is negative; less negative is faster), the same convention as {@link #floorAmount}.
     */
    public static double mergedAmount(double primary, double secondary, double u) {
        if (!(secondary > primary)) return primary;
        double clamped = Math.max(0, Math.min(1, u));
        return primary + clamped * (secondary - primary);
    }

    /**
     * The primary of two occupied grid cells: left-most column, then the higher row (row-major
     * indices over a grid {@code width} wide), the same pick AIS makes when it copies stats on repair.
     */
    public static boolean firstIsPrimary(int firstIndex, int secondIndex, int width) {
        int w = Math.max(1, width);
        int c1 = firstIndex % w, c2 = secondIndex % w;
        if (c1 != c2) return c1 < c2;
        return firstIndex / w <= secondIndex / w;
    }

    /**
     * Gear the perk stamps: tools, weapons (spears are VanillaBackport {@code TieredItem}s), the mace
     * (not a {@code TieredItem}) and armour.
     */
    public static boolean isGear(ItemStack stack) {
        if (stack.isEmpty()) return false;
        var item = stack.getItem();
        return item instanceof TieredItem || item instanceof ArmorItem || item instanceof MaceItem;
    }

    /** Whether the perk does anything to a craft of {@code stack}: its stats, its max durability or both. */
    public static boolean isAffected(ItemStack stack) {
        return isGear(stack) || (!stack.isEmpty() && stack.isDamageableItem());
    }

    /** Highest max durability a roll can give: AIS's own rounding of {@code vanilla * factor}. */
    public static int maxDurabilityTop(int vanilla, double factor) {
        return factor <= 1.0 ? vanilla : (int) Math.min(Integer.MAX_VALUE - 1L, Math.round(vanilla * factor));
    }

    // ---------------- seams ----------------

    /** The difficulty tier of the carriage the player stands in, falling back to their travelled tier. */
    public static int levelTierFor(ServerPlayer player) {
        Integer pIdx = TrainCarriageAppender.lastCarriageIndex(player.getUUID());
        if (pIdx != null) return DifficultyProgression.positionTier(pIdx);
        int travelled = player.getData(ModDataAttachments.PLAYER_RUN_STATE.get()).travelledCarriageIndex();
        return DifficultyProgression.tierForTravelled(DifficultyProgression.effectiveTravelled(travelled));
    }

    /** Stamp {@code stack} as if looted at {@code tier}, never below vanilla. Returns the tier applied (0 = untouched). */
    public static int stamp(ItemStack stack, int tier, RandomSource rng) {
        if (tier <= 0 || !isGear(stack)) return 0;
        ItemAttributeModifiers vanilla = vanillaModifiers(stack);
        if (vanilla.modifiers().isEmpty()) return 0;
        // Start from the item's own vanilla stats (a repeat stamp must start clean, the way
        // BakedItemStats rerolls). Setting them rather than removing the component matters: a
        // sword keeps its stats only in that component, and AIS reads nothing once it is gone.
        stack.set(DataComponents.ATTRIBUTE_MODIFIERS, vanilla);
        StatsModifier.applyStats(stack, rng, ItemStatLevelScaling.primaryStatBonus(stack, tier));
        ItemAttributeModifiers rolled = stack.getOrDefault(DataComponents.ATTRIBUTE_MODIFIERS, vanilla);
        stack.set(DataComponents.ATTRIBUTE_MODIFIERS, floored(vanilla, rolled));
        return tier;
    }

    /**
     * Roll {@code stack}'s max durability as if looted at {@code tier}; never below vanilla. An item
     * whose max already differs from vanilla is left alone, so a repeated shift-click that can't move
     * the result into a full inventory keeps its first roll.
     */
    public static void rollMaxDurability(ItemStack stack, int tier, RandomSource rng) {
        if (tier <= 0) return;
        StatsModifier.applyMaxDurability(stack, rng, ItemStatLevelScaling.maxDurabilityFactor(stack, tier));
    }

    /** Whether the craft only changes an item already in the grid (dyeing, a banner on a shield, a combine). */
    public static boolean reworksInput(Container grid, ItemStack result) {
        if (grid == null || result.isEmpty()) return false;
        for (int i = 0; i < grid.getContainerSize(); i++) {
            if (grid.getItem(i).is(result.getItem())) return true;
        }
        return false;
    }

    /** The item's unperked modifiers: its default component, else the item's own defaults (armour). */
    public static ItemAttributeModifiers vanillaModifiers(ItemStack stack) {
        ItemAttributeModifiers proto = stack.getItem().components()
            .getOrDefault(DataComponents.ATTRIBUTE_MODIFIERS, ItemAttributeModifiers.EMPTY);
        return proto.modifiers().isEmpty() ? stack.getItem().getDefaultAttributeModifiers(stack) : proto;
    }

    /** {@code rolled} with every modifier raised to at least its vanilla amount (same attribute + id). */
    public static ItemAttributeModifiers floored(ItemAttributeModifiers vanilla, ItemAttributeModifiers rolled) {
        List<ItemAttributeModifiers.Entry> out = new ArrayList<>(rolled.modifiers().size());
        for (ItemAttributeModifiers.Entry entry : rolled.modifiers()) {
            AttributeModifier mod = entry.modifier();
            double floor = vanillaAmount(vanilla, entry.attribute(), mod).orElse(Double.NEGATIVE_INFINITY);
            double amount = floorAmount(mod.amount(), floor);
            out.add(amount == mod.amount() ? entry : new ItemAttributeModifiers.Entry(entry.attribute(),
                new AttributeModifier(mod.id(), amount, mod.operation()), entry.slot()));
        }
        return new ItemAttributeModifiers(out, rolled.showInTooltip());
    }

    private static java.util.OptionalDouble vanillaAmount(ItemAttributeModifiers vanilla, Holder<Attribute> attr, AttributeModifier mod) {
        for (ItemAttributeModifiers.Entry e : vanilla.modifiers()) {
            if (same(e.attribute(), attr) && e.modifier().id().equals(mod.id())) {
                return java.util.OptionalDouble.of(e.modifier().amount());
            }
        }
        return java.util.OptionalDouble.empty();
    }

    /** The two items being combined, primary first. */
    public record CombineInputs(ItemStack primary, ItemStack secondary) {}

    /**
     * When the grid holds exactly two stacks of the result's damageable item (vanilla's repair
     * combine), those two, primary first; otherwise null. {@code grid} is row-major, {@code width} wide.
     */
    public static CombineInputs combineInputs(List<ItemStack> grid, int width, ItemStack result) {
        if (grid == null || result.isEmpty() || !result.isDamageableItem()) return null;
        int a = -1, b = -1;
        for (int i = 0; i < grid.size(); i++) {
            ItemStack s = grid.get(i);
            if (s.isEmpty()) continue;
            if (!s.is(result.getItem())) return null;
            if (a < 0) a = i;
            else if (b < 0) b = i;
            else return null;
        }
        if (b < 0) return null;
        return firstIsPrimary(a, b, width)
            ? new CombineInputs(grid.get(a), grid.get(b))
            : new CombineInputs(grid.get(b), grid.get(a));
    }

    /** A crafting container's cells, row-major, or null when {@code container} is not a crafting grid. */
    public static CombineInputs combineInputs(Container container, ItemStack result) {
        if (!(container instanceof CraftingContainer grid)) return null;
        return combineInputs(grid.getItems(), grid.getWidth(), result);
    }

    /** The modifiers an item actually has: its own component, else its vanilla ones (plain armour). */
    public static ItemAttributeModifiers effectiveModifiers(ItemStack stack) {
        ItemAttributeModifiers own = stack.get(DataComponents.ATTRIBUTE_MODIFIERS);
        return own != null && !own.modifiers().isEmpty() ? own : vanillaModifiers(stack);
    }

    /**
     * The combined modifiers: every primary modifier, with each one the secondary has higher (same
     * attribute, id and operation) rerolled between the two by {@link #mergedAmount}.
     */
    public static ItemAttributeModifiers mergeCombined(CombineInputs in, RandomSource rng) {
        ItemAttributeModifiers primary = effectiveModifiers(in.primary());
        ItemAttributeModifiers secondary = effectiveModifiers(in.secondary());
        List<ItemAttributeModifiers.Entry> out = new ArrayList<>(primary.modifiers().size());
        for (ItemAttributeModifiers.Entry entry : primary.modifiers()) {
            AttributeModifier mod = entry.modifier();
            java.util.OptionalDouble other = matchingAmount(secondary, entry);
            double amount = other.isPresent() ? mergedAmount(mod.amount(), other.getAsDouble(), rng.nextDouble()) : mod.amount();
            out.add(amount == mod.amount() ? entry : new ItemAttributeModifiers.Entry(entry.attribute(),
                new AttributeModifier(mod.id(), amount, mod.operation()), entry.slot()));
        }
        return new ItemAttributeModifiers(out, primary.showInTooltip());
    }

    /**
     * Per rolled stat, what combining can give: the primary's number up to the secondary's when that
     * is higher (tooltip numbers, player base included). Shown in the crafting result slot.
     */
    public static Map<Holder<Attribute>, StatRange> combineRanges(CombineInputs in) {
        Map<Holder<Attribute>, StatRange> out = new LinkedHashMap<>();
        ItemAttributeModifiers secondary = effectiveModifiers(in.secondary());
        for (ItemAttributeModifiers.Entry e : effectiveModifiers(in.primary()).modifiers()) {
            Holder<Attribute> attr = e.attribute();
            if (!isRolledStat(attr) || e.modifier().operation() != AttributeModifier.Operation.ADD_VALUE) continue;
            double base = playerBaseFor(attr);
            double p = e.modifier().amount();
            double s = matchingAmount(secondary, e).orElse(p);
            out.put(attr, new StatRange(base + p, base + Math.max(p, s)));
        }
        return out;
    }

    private static java.util.OptionalDouble matchingAmount(ItemAttributeModifiers mods, ItemAttributeModifiers.Entry entry) {
        AttributeModifier mod = entry.modifier();
        for (ItemAttributeModifiers.Entry e : mods.modifiers()) {
            if (same(e.attribute(), entry.attribute()) && e.modifier().id().equals(mod.id())
                && e.modifier().operation() == mod.operation()) {
                return java.util.OptionalDouble.of(e.modifier().amount());
            }
        }
        return java.util.OptionalDouble.empty();
    }

    /** What a crafted stat can land on, as vanilla's tooltip shows it (player base included). */
    public record StatRange(double min, double max) {}

    /**
     * Per attribute the stamp varies, the range a craft of {@code stack} can roll at this level and
     * rank: vanilla to the best roll. Empty when the craft would be left untouched. Shown in the
     * crafting result slot by the client tooltip.
     */
    public static Map<Holder<Attribute>, StatRange> statRanges(ItemStack stack, int levelTier, int rank) {
        Map<Holder<Attribute>, StatRange> out = new LinkedHashMap<>();
        if (rank <= 0 || !isGear(stack)) return out;
        int tier = maxTier(levelTier, rank);
        if (tier <= 0) return out;
        double bonus = ItemStatLevelScaling.primaryStatBonus(stack, tier);
        for (ItemAttributeModifiers.Entry e : vanillaModifiers(stack).modifiers()) {
            Holder<Attribute> attr = e.attribute();
            if (!isRolledStat(attr) || e.modifier().operation() != AttributeModifier.Operation.ADD_VALUE) continue;
            double base = playerBaseFor(attr);
            double vanillaAmt = e.modifier().amount();
            boolean primary = same(attr, Attributes.ATTACK_DAMAGE) || same(attr, Attributes.ARMOR);
            out.put(attr, new StatRange(base + vanillaAmt, base + maxAmount(base, vanillaAmt, primary, bonus)));
        }
        return out;
    }

    /**
     * The max durability a craft of {@code stack} can roll at this level and rank, vanilla to the best
     * roll; null when it would stay as it is.
     */
    public static StatRange maxDurabilityRange(ItemStack stack, int levelTier, int rank) {
        if (rank <= 0 || stack.isEmpty() || !stack.isDamageableItem()) return null;
        int vanilla = stack.getItem().components().getOrDefault(DataComponents.MAX_DAMAGE, 0);
        if (vanilla <= 0 || stack.getMaxDamage() != vanilla) return null;
        int top = maxDurabilityTop(vanilla, ItemStatLevelScaling.maxDurabilityFactor(stack, maxTier(levelTier, rank)));
        return top > vanilla ? new StatRange(vanilla, top) : null;
    }

    private static boolean same(Holder<Attribute> a, Holder<Attribute> b) {
        return a.value() == b.value();
    }

    private static boolean isRolledStat(Holder<Attribute> attr) {
        return same(attr, Attributes.ATTACK_DAMAGE) || same(attr, Attributes.ATTACK_SPEED)
            || same(attr, Attributes.ARMOR) || same(attr, Attributes.ARMOR_TOUGHNESS);
    }

    private static double playerBaseFor(Holder<Attribute> attr) {
        if (same(attr, Attributes.ATTACK_DAMAGE)) return PLAYER_BASE_ATTACK_DAMAGE;
        if (same(attr, Attributes.ATTACK_SPEED)) return PLAYER_BASE_ATTACK_SPEED;
        return 0.0;
    }

    /** Keeps the client's level tier current for the result-slot preview; only players with the perk. */
    @SubscribeEvent
    public static void onPlayerTick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        if (player.tickCount % TIER_SYNC_INTERVAL != 0) return;
        if (Perks.rank(player, TierOnePerks.CRAFT_LEVEL_STATS) <= 0) return;
        int tier = Math.max(0, levelTierFor(player));
        Integer last = LAST_SENT_TIER.put(player.getUUID(), tier);
        if (last == null || last != tier) PacketDistributor.sendToPlayer(player, new CraftLevelTierPacket(tier));
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        LAST_SENT_TIER.remove(event.getEntity().getUUID());
    }

    @SubscribeEvent
    public static void onItemCrafted(PlayerEvent.ItemCraftedEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            stampCraft(player, event.getCrafting(), event.getInventory());
        }
    }

    /**
     * Shift-click crafting: vanilla moves the result into the inventory first and fires
     * {@code ItemCraftedEvent} with the emptied leftover, so the event can't reach the item.
     * {@code mixin.CraftingResultQuickMoveMixin} calls this on the result just before the move.
     */
    public static void onQuickCraft(ServerPlayer player, ItemStack result, Container grid) {
        stampCraft(player, result, grid);
    }

    private static void stampCraft(ServerPlayer player, ItemStack stack, Container grid) {
        if (!isAffected(stack)) return;
        int rank = Perks.rank(player, TierOnePerks.CRAFT_LEVEL_STATS);
        if (rank <= 0) return;
        int levelTier = levelTierFor(player);
        applyTo(stack, grid, levelTier, rank, player.getRandom());
        LOGGER.debug("[DungeonTrain] Craft Level Stats rank {}: {} at level tier {}, max durability {} for {}",
            rank, BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath(), levelTier, stack.getMaxDamage(),
            player.getScoreboardName());
    }

    /**
     * What the perk does to a craft: a combine merges the two items' stats, a fresh craft rolls stats
     * and max durability, and anything else ({@link #reworksInput}, such as dyeing) keeps the item as it was.
     */
    static void applyTo(ItemStack stack, Container grid, int levelTier, int rank, RandomSource rng) {
        CombineInputs combine = combineInputs(grid, stack);
        if (combine != null) {
            if (isGear(stack)) stack.set(DataComponents.ATTRIBUTE_MODIFIERS, mergeCombined(combine, rng));
            return;
        }
        if (levelTier <= 0 || reworksInput(grid, stack)) return;
        int tier = rolledTier(levelTier, qualityRoll(rank, rng), rank);
        stamp(stack, tier, rng);
        rollMaxDurability(stack, tier, rng);
    }
}
