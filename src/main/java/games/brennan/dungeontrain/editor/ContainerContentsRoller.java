package games.brennan.dungeontrain.editor;

import games.brennan.dungeonperks.perks.effects.hoarder.ChestSenseRarity;
import games.brennan.dungeontrain.provenance.ItemProvenance;
import games.brennan.dungeontrain.provenance.ProvenanceScope;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.HolderSet;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.tags.EnchantmentTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.Container;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.Potion;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.item.component.SuspiciousStewEffects;
import net.minecraft.world.item.crafting.AbstractCookingRecipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.SingleRecipeInput;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.BrushableBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.entity.PotDecorations;
import net.minecraft.world.level.block.state.BlockState;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;
import java.util.function.Predicate;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.compat.DisposableCamera;
import games.brennan.dungeontrain.compat.photo.SharedPhotos;
import games.brennan.dungeontrain.compat.photo.album.FoundAlbums;
import io.github.mortuusars.exposure_polaroid.ExposurePolaroid;
import games.brennan.dungeontrain.appearance.ArmorAppearanceRoller;
import games.brennan.dungeontrain.debug.DebugFlags;
import games.brennan.dungeontrain.difficulty.DifficultyProgression;
import games.brennan.dungeontrain.difficulty.EnchantLevelCap;
import games.brennan.dungeontrain.difficulty.ItemStatLevelScaling;
import games.brennan.adventureitemnames.api.NameComposer;
import games.brennan.adventureitemstats.api.StatsModifier;
import games.brennan.dungeontrain.config.DungeonTrainConfig;
import games.brennan.dungeontrain.event.SharedBookGate;
import games.brennan.dungeontrain.narrative.NarrativeProgressData;
import games.brennan.dungeontrain.narrative.LeaderboardBookPendingTag;
import games.brennan.dungeontrain.narrative.RunStatBookFactory;
import games.brennan.dungeontrain.narrative.LeaderboardPool;
import games.brennan.dungeontrain.narrative.RandomBookFactory;
import games.brennan.dungeontrain.narrative.RandomBookRegistry;
import games.brennan.dungeontrain.narrative.PlayerBookPendingTag;
import games.brennan.dungeontrain.narrative.SharedBookPool;
import net.minecraft.server.MinecraftServer;
import net.neoforged.neoforge.server.ServerLifecycleHooks;
import games.brennan.dungeontrain.item.LiveHeadpiecePendingTag;
import games.brennan.dungeontrain.registry.ModItems;
import org.slf4j.Logger;

/**
 * Pure utility — turn a {@link ContainerContentsPool} into the {@code Items}
 * NBT list that {@link net.minecraft.world.level.block.entity.RandomizableContainerBlockEntity}
 * and {@link net.minecraft.world.level.block.entity.DispenserBlockEntity}
 * read on load.
 *
 * <p>Determinism: the roll is keyed on
 * {@code (worldSeed, carriageIndex, localPos, slot)} so the same chest in
 * the same carriage at the same world seed always rolls the same contents.
 * Mixer mirrors the variant-resolve mixer in
 * {@link CarriageVariantBlocks#pickIndexWeighted}.</p>
 */
public final class ContainerContentsRoller {

    private static final Logger LOGGER = LogUtils.getLogger();

    private static final long MIX_X = 0x9E3779B97F4A7C15L;
    private static final long MIX_Y = 0xBF58476D1CE4E5B9L;
    private static final long MIX_Z = 0x94D049BB133111EBL;
    private static final long MIX_S = 0xC6BC279692B5C323L;
    private static final long MIX_C = 0xCAFEBABE12345678L;

    /** Salt for the durability-chance roll (does it apply on this spawn?). */
    private static final long SALT_DUR_CHANCE  = 0xD1E5D1E5DEADCAFEL;
    /** Salt for the actual durability value when the chance roll succeeds. */
    private static final long SALT_DUR_VALUE   = 0x12345678ABCDEF01L;
    /** Salt for the enchantment-chance roll. */
    private static final long SALT_ENCH_CHANCE = 0xFEEDFACECAFEBABEL;
    /** Seed source for the vanilla EnchantmentHelper RandomSource. */
    private static final long SALT_ENCH_VALUE  = 0xBADDCAFE0FF1CE00L;
    /** Salt for a book entry's {@link BookEnchants} roll (which random enchantments, how many). */
    private static final long SALT_BOOK_ENCHANTS = 0xB00CE7C4A7750BE5L;
    /**
     * Slot offset for each extra book a vault hands out from one rich-book roll, so book 2 and 3 roll
     * their own enchantments instead of copying book 1. Past any real container's slot count.
     */
    private static final int EXTRA_BOOK_SLOT_STRIDE = 1 << 16;
    /** Salt for the random-book placeholder substitution. */
    private static final long SALT_RANDOM_BOOK = 0xB0011AB1ECAFEBE0L;
    private static final long SALT_LEADERBOARD_BOOK = 0x1EADE7B0A2DB00C5L;
    private static final long SALT_STAT_BOOK = 0x5A7B00C0FA017A11L;
    /** Salt for the random_pottery_sherd placeholder's pick. */
    private static final long SALT_RANDOM_SHERD = 0x5E2D5E2D90770E12L;
    /** Salt for a goat horn's instrument (the random_goat_horn placeholder, or a plain horn entry). */
    private static final long SALT_HORN_INSTRUMENT = 0x6047A0E2B1A57E27L;
    /** Salt for a loot pot's sherd sides; left out of diffIndex so a pot looks the same at every difficulty. */
    private static final long SALT_POT_DECOR = 0xDEC0257E2D5A1DE5L;
    /** Salt for the coin flip that turns an unfilled random_playerphoto slot into a disposable camera. */
    private static final long SALT_PHOTO_CAMERA = 0xCA3E2AF0705A11E5L;
    /** Salt for which Dungeon Totem a {@code dungeontrain:random_totem} slot becomes. */
    private static final long SALT_RANDOM_TOTEM = 0x7073E3C0FFEE1D01L;

    /**
     * Which of the two kinds a {@code stats_book} slot comes up. Its own salt, so the flip does not
     * correlate with either kind's own content roll — a slot that comes up leaderboard must not
     * thereby always pick the same board.
     */
    static final long SALT_STATS_BOOK_KIND = 0x57A751CF11C0DE55L;
    /** Salt for the "shared vs local pool" coin-flip on a placeholder book roll. */
    private static final long SALT_SHARED_BOOK_CHANCE = 0x5A1EDB00C0FFEE12L;

    /** Salt for the procedural name composer (naturally-spawned items). */
    private static final long SALT_NAME        = 0x4E414D4544585742L;
    /** Salt for the AIS Gaussian stat roller (naturally-spawned items). */
    private static final long SALT_STATS       = 0x5354415453534447L;
    /** Salt for the max-durability roll; its own stream, so every other roll stays as it was. */
    private static final long SALT_MAX_DURABILITY = 0x4D4158445552414CL;
    /** Salt for the leather-dye chance roll (leather armor only). */
    private static final long SALT_DYE_CHANCE    = 0xDEADD13DC0DEC0DEL;
    /** Salt for picking which vanilla DyeColor to apply when the dye chance hits. */
    private static final long SALT_DYE_VALUE     = 0xC010D1E1C010D1E2L;
    /** Salt for the armor-trim chance roll (any ArmorItem). */
    private static final long SALT_TRIM_CHANCE   = 0x7411C0DE5A1750CCL;
    /** Salt for picking the trim pattern from the registry. */
    private static final long SALT_TRIM_PATTERN  = 0x7411B0BB1EA110CEL;
    /** Salt for picking the trim material via weighted selection. */
    private static final long SALT_TRIM_MATERIAL = 0x7411DECAFC0FFEE5L;
    /** Salt for the per-50-carriage arrow potion roll. */
    private static final long SALT_ARROW_EPOCH_POTION = 0xA770E1EC7C0FFEE5L;
    /** Salt for the per-50-carriage drinkable-potion effect roll (decorrelated from arrows). */
    private static final long SALT_POTION_EPOCH_EFFECT = 0xB0D1ED5EEDC0FFEEL;
    /** Salt for the per-50-carriage potion-form roll (drinkable / splash / lingering). */
    private static final long SALT_POTION_EPOCH_FORM = 0xF0E1F0E1CAFED00DL;

    /** Salt for the per-50-carriage suspicious-stew effect roll (decorrelated from potions/arrows). */
    private static final long SALT_STEW_EPOCH_EFFECT = 0x57EDEFEC70FFEE55L;

    /** Salt for the brushable-block (suspicious sand/gravel) archaeology LootTableSeed. */
    private static final long SALT_BRUSHABLE_SEED = 0x5A5DB00C0FFEE123L;
    /** Seed of the roll that packs a shulker box entry's {@code contents} prefab into the box. */
    private static final long SALT_SHULKER_CONTENTS = 0x5B01CE7B0C5EED11L;
    /** Slots in a shulker box. */
    static final int SHULKER_SLOTS = 27;

    /**
     * Where a shulker entry's {@code contents} prefab id is looked up. The store in play; a test swaps in
     * its own map ({@link #setContentsLookup}) because the store reads the game directory.
     */
    private static volatile Function<String, Optional<ContainerContentsPool>> contentsLookup =
        id -> LootPrefabStore.load(id).map(LootPrefabStore.Data::pool);

    /**
     * BE NBT key on {@code decorated_pot} that holds the single contained
     * {@link ItemStack}. Matches the vanilla 1.21.1
     * {@code DecoratedPotBlockEntity.TAG_ITEM} schema so the pot's native
     * {@code loadAdditional} populates its {@code item} field and the standard
     * {@code DecoratedPotBlock.onRemove} → {@code Containers.dropContentsOnDestroy}
     * spills it on break alongside the sherd shards.
     */
    private static final String NBT_POT_ITEM = "item";
    /** Vanilla {@code DecoratedPotBlockEntity} key for its four side items (1.21.1). */
    private static final String NBT_POT_SHERDS = "sherds";

    // ------------------------------------------------------------------
    // Epoch effects: random vanilla potions whose power escalates as the run
    // progresses. Effectless tipped arrows and the random-potion placeholders
    // share the level/tier/index math below but each carries its own tier
    // table and a decorrelating salt:
    //   • effectless tipped arrows            → ARROW_EFFECT_TIERS  (offensive + healing / regen)
    //   • dungeontrain:random_potion          → POTION_EFFECT_TIERS (broad)
    //   • dungeontrain:random_good_potion     → GOOD_POTION_TIERS
    //   • dungeontrain:random_bad_potion      → BAD_POTION_TIERS
    // A minecraft:potion entry is NEVER randomised — it spawns the potion it
    // stores (ContainerContentsPotions), or "Uncraftable" when none is stored.
    // Suspicious stews (below, STEW_EFFECTS) are the one exception: vanilla
    // stew effects don't escalate with anything, so they skip the
    // level/tier machinery and roll uniformly from a single flat pool.
    // ------------------------------------------------------------------

    /**
     * Carriages per effect re-roll, shared by every epoch effect. The rolled
     * potion stays constant for this many carriages, so every effectless item
     * found inside one block shares the same effect; it changes at the next
     * block boundary. Doubles as the progression "level" that drives the tier
     * tables.
     */
    private static final int EFFECT_EPOCH_CARRIAGES = 50;

    /** Levels that share one power tier — the pacing dial for the ramp. */
    private static final int EFFECT_LEVELS_PER_TIER = 1;

    /** Potion bottle forms rolled per band: drinkable / splash / lingering. */
    private static final int POTION_FORM_COUNT = 3;

    /**
     * Ordered, escalating power tiers of vanilla potions applied to
     * "Uncraftable" tipped arrows. The level (= carriages travelled /
     * {@link #EFFECT_EPOCH_CARRIAGES}) selects a tier via
     * {@link #arrowEffectTierIndex(int)}; deeper tiers are nastier. Using
     * registered potions keeps vanilla names/tooltips for free ("Arrow of
     * Poison", "Arrow of Harming II", …). This table is the single place to
     * retune which effects appear at which level and how power ramps.
     *
     * <p>Every tier has one harmful effect. Past the first, each also lists a
     * beneficial one, rolled with even odds per 50-carriage block: Healing,
     * which damages the undead that Harming heals (skeletons, zombies), or
     * Regeneration. They alternate so neighbours never match; the last tier has both.</p>
     *
     * <p>Effects are <b>distinctly named</b> so crossing a 50-carriage boundary
     * <i>visibly</i> changes the arrow. Two rules keep that promise: (1) no
     * potion is shared by adjacent tiers, and (2) no
     * {@code long_*} duration variants — those render with the SAME display
     * name as their base potion ({@code long_slowness} → "Arrow of Slowness"),
     * which would read as "no change" to the player. Past the last tier each
     * block re-rolls that tier, so the same arrow can come up twice running.</p>
     */
    private static final List<List<ResourceLocation>> ARROW_EFFECT_TIERS = List.of(
        tierIds("weakness"),                        // T0 — carts 0–49    → Weakness
        tierIds("slowness", "healing"),             // T1 — carts 50–99   → Slowness or Healing
        tierIds("poison", "regeneration"),          // T2 — carts 100–149 → Poison or Regeneration
        tierIds("harming", "healing"),              // T3 — carts 150–199 → Harming or Healing
        tierIds("strong_poison", "regeneration"),   // T4 — carts 200–249 → Poison II or Regeneration
        tierIds("strong_harming", "strong_healing", "strong_regeneration") // T5 — carts 250+ → Harming II, Healing II or Regeneration II
    );

    /** Test seam: read-only view of the configured arrow-effect tiers. */
    static List<List<ResourceLocation>> arrowEffectTiersView() {
        return ARROW_EFFECT_TIERS;
    }

    /**
     * Potion of Luck and DT's Luck II. Both sit in the random / random-good tables but only roll
     * when the entry's Luck toggle is on ({@link ContainerContentsEntry#includeLuck()}).
     */
    static final ResourceLocation LUCK_POTION = ResourceLocation.withDefaultNamespace("luck");
    static final ResourceLocation STRONG_LUCK_POTION =
        ResourceLocation.fromNamespaceAndPath(games.brennan.dungeontrain.DungeonTrain.MOD_ID, "strong_luck");

    /**
     * Ordered, escalating tiers of vanilla potions for the
     * {@code dungeontrain:random_potion} placeholder found in loot. Unlike
     * the offensive arrow table these span ALL effect kinds (beneficial +
     * offensive + utility), arranged by rough potency: a 50-carriage block
     * sticky-picks one id from its tier, and deeper blocks unlock stronger /
     * level-II effects.
     *
     * <p>Same two invariants as {@link #ARROW_EFFECT_TIERS} (enforced by
     * {@code PotionEpochEffectTest}): no {@code long_*} duration variants (they
     * render with the base potion's display name) and no potion shared across
     * adjacent tiers, so crossing a block boundary always visibly changes the
     * potion.</p>
     */
    private static final List<List<ResourceLocation>> POTION_EFFECT_TIERS = List.of(
        tierIds("weakness", "healing", "night_vision", "water_breathing"),                       // T0 — carts 0–49
        tierIds("slowness", "swiftness", "leaping", "fire_resistance"),                          // T1 — carts 50–99
        tierIds("poison", "regeneration", "invisibility", "slow_falling"),                       // T2 — carts 100–149
        tierIds("harming", "strength", "infested", "luck"),                                      // T3 — carts 150–199
        tierIds("strong_poison", "strong_healing", "strong_swiftness", "weaving"),               // T4 — carts 200–249
        withStrongLuck(tierIds("strong_harming", "strong_regeneration", "strong_strength", "oozing", "strong_leaping")) // T5 — carts 250+
    );

    /** Test seam: read-only view of the configured potion-effect tiers. */
    static List<List<ResourceLocation>> potionEffectTiersView() {
        return POTION_EFFECT_TIERS;
    }

    /**
     * Ordered, escalating tiers of <b>beneficial</b> vanilla potions for the
     * {@code dungeontrain:random_good_potion} placeholder. Same invariants as
     * {@link #POTION_EFFECT_TIERS} (no {@code long_*}, no id shared across
     * adjacent tiers). Every tier carries four ids so several good potions in
     * one chest are usually different. With the entry's scale-with-distance
     * toggle off the pick is uniform across the flattened table instead.
     */
    private static final List<List<ResourceLocation>> GOOD_POTION_TIERS = List.of(
        tierIds("healing", "night_vision", "water_breathing", "leaping"),               // T0 — carts 0–49
        tierIds("swiftness", "fire_resistance", "slow_falling", "invisibility"),        // T1 — carts 50–99
        tierIds("regeneration", "strength", "strong_leaping", "luck"),                  // T2 — carts 100–149
        withStrongLuck(tierIds("strong_healing", "strong_swiftness", "strong_regeneration", "strong_strength")) // T3 — carts 150+
    );

    /** Test seam: read-only view of the good-potion tiers. */
    static List<List<ResourceLocation>> goodPotionTiersView() {
        return GOOD_POTION_TIERS;
    }

    /**
     * Harmful twin of {@link #GOOD_POTION_TIERS} for
     * {@code dungeontrain:random_bad_potion}. Vanilla has few harmful potions, so
     * the 1.21 ominous-trial potions (infested / weaving / oozing / wind_charged)
     * pad every tier to three ids — a chest that drops several bad potions should
     * rarely drop the same one twice.
     */
    private static final List<List<ResourceLocation>> BAD_POTION_TIERS = List.of(
        tierIds("weakness", "slowness", "infested"),            // T0 — carts 0–49
        tierIds("poison", "weaving", "oozing"),                 // T1 — carts 50–99
        tierIds("harming", "strong_slowness", "wind_charged"),  // T2 — carts 100–149
        tierIds("strong_poison", "strong_harming", "weaving")   // T3 — carts 150+ (weaving is two tiers back, so no adjacent repeat)
    );

    /** Test seam: read-only view of the bad-potion tiers. */
    static List<List<ResourceLocation>> badPotionTiersView() {
        return BAD_POTION_TIERS;
    }

    /**
     * The complete, flat set of vanilla {@link MobEffect}s a suspicious stew
     * can normally carry — exactly the 9 distinct effects vanilla's own
     * flowers assign via {@code Blocks} (dandelion/blue_orchid → saturation,
     * poppy/torchflower → night_vision, allium → fire_resistance,
     * azure_bluet → blindness, the four tulips → weakness,
     * oxeye_daisy → regeneration, cornflower → jump_boost,
     * lily_of_the_valley → poison, wither_rose → wither). Unlike
     * {@link #POTION_EFFECT_TIERS} there is no escalation by distance
     * travelled — vanilla suspicious stew effects don't scale with anything,
     * they're just "whichever flower it was mixed with" — so every
     * container-rolled stew, anywhere on the train, picks uniformly from this
     * whole set.
     */
    private static final List<ResourceLocation> STEW_EFFECTS = tierIds(
        "saturation", "night_vision", "fire_resistance", "blindness",
        "weakness", "regeneration", "jump_boost", "poison", "wither"
    );

    /** Test seam: read-only view of the configured stew-effect pool. */
    static List<ResourceLocation> stewEffectsView() {
        return STEW_EFFECTS;
    }

    /** Flat duration applied to every rolled stew effect, in ticks (400 = 20s). */
    private static final int STEW_EFFECT_DURATION_TICKS = 400;

    /** Every id of every tier, in tier order — the unscaled pick space. Test seam. */
    static List<ResourceLocation> flattenTiers(List<List<ResourceLocation>> tiers) {
        List<ResourceLocation> out = new ArrayList<>();
        for (List<ResourceLocation> tier : tiers) out.addAll(tier);
        return out;
    }

    /** {@code ids} without Luck and Luck II, unless {@code includeLuck}. Test seam. */
    static List<ResourceLocation> luckFiltered(List<ResourceLocation> ids, boolean includeLuck) {
        if (includeLuck) return ids;
        List<ResourceLocation> out = new ArrayList<>(ids.size());
        for (ResourceLocation id : ids) {
            if (!LUCK_POTION.equals(id) && !STRONG_LUCK_POTION.equals(id)) out.add(id);
        }
        return List.copyOf(out);
    }

    private static List<ResourceLocation> withStrongLuck(List<ResourceLocation> tier) {
        List<ResourceLocation> out = new ArrayList<>(tier);
        out.add(STRONG_LUCK_POTION);
        return List.copyOf(out);
    }

    private static List<ResourceLocation> tierIds(String... potionPaths) {
        List<ResourceLocation> ids = new ArrayList<>(potionPaths.length);
        for (String path : potionPaths) {
            ids.add(ResourceLocation.withDefaultNamespace(path));
        }
        return List.copyOf(ids);
    }

    private ContainerContentsRoller() {}

    /**
     * Build the BE NBT for a container at {@code localPos} given a pool. If
     * the pool is empty or the block has no Container BE, returns
     * {@code baseNbt} unchanged.
     *
     * <p>Container size is read from the freshly-instantiated BlockEntity
     * (via {@code beType.create}) so dispensers get 9 slots, hoppers 5,
     * chests 27, etc. — without us hardcoding a table.</p>
     */
    @Nullable
    public static CompoundTag roll(ContainerContentsPool pool, BlockState state,
                                   BlockPos localPos, long worldSeed, int carriageIndex,
                                   @Nullable CompoundTag baseNbt,
                                   HolderLookup.Provider registries,
                                   @Nullable Level level) {
        return roll(pool, state, localPos, worldSeed, carriageIndex, carriageIndex,
            baseNbt, registries, level);
    }

    /**
     * {@link #roll(ContainerContentsPool, BlockState, BlockPos, long, int, CompoundTag, HolderLookup.Provider, Level)}
     * with the difficulty frame split out from the seed frame — see
     * {@link #rollItemStack(ContainerContentsEntry, int, BlockPos, long, int, int, int, HolderLookup.Provider)}
     * for why world-X-keyed callers (tunnels) must pass a distinct {@code diffIndex}.
     *
     * <p>Whatever lands in a container is fingerprinted ({@link RolledItemsFingerprint}) so a difficulty
     * swap can leave untouched containers as generated. Brushables and vaults aren't containers and keep
     * their NBT as rolled.</p>
     */
    @Nullable
    public static CompoundTag roll(ContainerContentsPool pool, BlockState state,
                                   BlockPos localPos, long worldSeed, int carriageIndex,
                                   int diffIndex,
                                   @Nullable CompoundTag baseNbt,
                                   HolderLookup.Provider registries,
                                   @Nullable Level level) {
        CompoundTag rolled = rollUnstamped(pool, state, localPos, worldSeed, carriageIndex, diffIndex,
            baseNbt, registries, level);
        if (rolled == null || rolled == baseNbt || isBrushable(state) || VaultLoot.isVault(state)) return rolled;
        return RolledItemsFingerprint.stamp(rolled, registries);
    }

    @Nullable
    private static CompoundTag rollUnstamped(ContainerContentsPool pool, BlockState state,
                                             BlockPos localPos, long worldSeed, int carriageIndex,
                                             int diffIndex,
                                             @Nullable CompoundTag baseNbt,
                                             HolderLookup.Provider registries,
                                             @Nullable Level level) {
        pool = games.brennan.dungeontrain.event.LiveEyeBoost.forCarriage(pool, carriageIndex);
        if (pool == null || pool.isEmpty()) return baseNbt;
        if (!state.hasBlockEntity()) return baseNbt;
        int totalWeight = pool.totalWeight();
        if (totalWeight <= 0) return baseNbt;

        // Decorated pots take a dedicated single-item path. The BE is a vanilla
        // ContainerSingleItem in 1.21.1, but it stores its slot under the
        // "item" key (singular), not the generic "Items" ListTag — so the
        // chest-style branch below would silently drop the rolled stack on
        // load. Route it to rollDecoratedPot before the generic path runs.
        if (isDecoratedPot(state)) {
            CompoundTag pot = rollDecoratedPot(pool, totalWeight, localPos, worldSeed, carriageIndex, diffIndex, baseNbt, registries);
            return state.is(Blocks.DECORATED_POT) ? withRandomSherdSides(pot, localPos, worldSeed, carriageIndex, registries) : pot;
        }
        // Suspicious sand / gravel hold one item under the same "item" key, but aren't a
        // Container at all — an authored pool rolls into it the way a vase does.
        if (isBrushable(state)) {
            return rollBrushable(pool, totalWeight, localPos, worldSeed, carriageIndex, diffIndex, baseNbt, registries);
        }
        // A vault rolls nothing now: it carries the pool and rolls each player's reward on unlock.
        if (VaultLoot.isVault(state)) {
            return VaultLoot.writeVault(pool, localPos, worldSeed, carriageIndex, diffIndex, baseNbt, registries);
        }
        // A BetterEnd pedestal holds one item on top, saved under its own "active_item" key.
        if (isEndPedestal(state)) {
            CompoundTag pedestal = rollEndPedestal(pool, totalWeight, localPos, worldSeed, carriageIndex, diffIndex,
                baseNbt, registries);
            return withPedestalPreview(pedestal, isStagePedestal(state) ? pool : null);
        }
        int slots = containerSlotsFor(state);
        if (slots <= 0) return baseNbt;

        // Furnace family has semantic slots (input / fuel / output) — route to
        // a slot-aware path so the input slot gets a cookable item, the fuel
        // slot gets a burnable item, and the output slot gets anything.
        if (isFurnaceLike(state)) {
            return rollFurnace(pool, state, localPos, worldSeed, carriageIndex, diffIndex, baseNbt, registries, level);
        }

        // Roll K = uniform random in [fillMin, effectiveMax] (inclusive).
        int effectiveMax = pool.fillMax() == ContainerContentsPool.FILL_ALL
            ? slots : Math.min(pool.fillMax(), slots);
        int effectiveMin = Math.max(0, Math.min(pool.fillMin(), effectiveMax));
        int k = rollKCount(effectiveMin, effectiveMax, localPos, worldSeed, carriageIndex);
        int[] slotsToFill = resolveSlotSubset(slots, k, localPos, worldSeed, carriageIndex);

        ListTag items = new ListTag();
        int rarestWeight = Integer.MAX_VALUE;
        for (int slot : slotsToFill) {
            ContainerContentsEntry picked = pickEntry(pool, totalWeight, localPos, worldSeed, carriageIndex, slot);
            if (picked == null || picked.isAir()) continue;
            // Per-entry count is a max — roll the actual stack count
            // uniformly in [picked.minCount(), picked.count()] for variety per slot.
            int rolledCount = rollItemCount(picked.minCount(), picked.count(), localPos, worldSeed, carriageIndex, slot);
            ItemStack stack = rollItemStack(picked, rolledCount, localPos, worldSeed, carriageIndex, diffIndex, slot, registries);
            if (stack.isEmpty()) continue;
            CompoundTag stackTag = (CompoundTag) stack.save(registries, new CompoundTag());
            stackTag.putByte("Slot", (byte) slot);
            items.add(stackTag);
            rarestWeight = Math.min(rarestWeight, picked.weight());
        }

        CompoundTag out = baseNbt == null ? new CompoundTag() : baseNbt.copy();
        // Drop any pre-existing Items list — the rolled pool is authoritative.
        out.put("Items", items);
        // Chest Sense colours the container by its rarest rolled item's chance.
        if (rarestWeight != Integer.MAX_VALUE) {
            out = ChestSenseRarity.withRarestPct(out, ChestSenseRarity.pctOf(rarestWeight, totalWeight));
        }
        // Chests and barrels also bake their Luck-potion bonus candidates now, from the
        // same pool, so the open-time hook never has to recover the pool from a position.
        if (LuckyBonusRoller.isBonusContainer(state)) {
            ListTag bonus = LuckyBonusRoller.preRoll(
                pool, localPos, worldSeed, carriageIndex, diffIndex, LuckyBonusRoller.MAX_LUCKY_BONUS, registries);
            out = LuckyBonusRoller.withBonus(out, bonus);
        }
        return out;
    }

    /**
     * Variant of {@link #roll} that returns a flat list of rolled
     * {@link ItemStack}s instead of an {@code Items} NBT ListTag. Used by the
     * entity-side variant path ({@code EntityVariantApplicator}) where the
     * consumer needs to bucket stacks into entity-specific slot layouts
     * (armor stand {@code ArmorItems}/{@code HandItems}, item frame
     * {@code Item}) rather than container slot indices.
     *
     * <p>Reuses the same deterministic mixers as the chest path —
     * {@code (localPos, worldSeed, carriageIndex)} drive the K-count + slot-
     * subset, and a per-slot salt drives entry + count + stack rolls. The
     * {@code slotCount} parameter sets the synthetic upper bound (e.g. 6 for
     * armor stands = 4 armor + 2 hands, 1 for item frames). The returned list
     * is unordered with respect to entity slots; callers are expected to map
     * each stack to its semantic slot (e.g. via
     * {@code Mob.getEquipmentSlotForItem}).</p>
     */
    public static List<ItemStack> rollStacks(ContainerContentsPool pool, int slotCount,
                                              BlockPos localPos, long worldSeed, int carriageIndex,
                                              HolderLookup.Provider registries) {
        return rollStacks(pool, slotCount, localPos, worldSeed, carriageIndex, carriageIndex, registries);
    }

    /**
     * {@link #rollStacks(ContainerContentsPool, int, BlockPos, long, int, HolderLookup.Provider)}
     * with the difficulty frame split out from the seed frame.
     */
    public static List<ItemStack> rollStacks(ContainerContentsPool pool, int slotCount,
                                              BlockPos localPos, long worldSeed, int carriageIndex,
                                              int diffIndex,
                                              HolderLookup.Provider registries) {
        return rollStacks(pool, slotCount, localPos, worldSeed, carriageIndex, diffIndex, false, registries);
    }

    /**
     * {@link #rollStacks(ContainerContentsPool, int, BlockPos, long, int, int, HolderLookup.Provider)},
     * and with {@code splitOverflow} a rolled count above the item's stack size is handed out as
     * several stacks ({@link #overflowStacks}) instead of being cut to one. Vault rewards split, so
     * "totem 3-7" gives 3 to 7 totems; chests and entity fills do not.
     */
    public static List<ItemStack> rollStacks(ContainerContentsPool pool, int slotCount,
                                              BlockPos localPos, long worldSeed, int carriageIndex,
                                              int diffIndex, boolean splitOverflow,
                                              HolderLookup.Provider registries) {
        pool = games.brennan.dungeontrain.event.LiveEyeBoost.forCarriage(pool, carriageIndex);
        if (pool == null || pool.isEmpty()) return List.of();
        if (slotCount <= 0) return List.of();
        int totalWeight = pool.totalWeight();
        if (totalWeight <= 0) return List.of();

        int effectiveMax = pool.fillMax() == ContainerContentsPool.FILL_ALL
            ? slotCount : Math.min(pool.fillMax(), slotCount);
        int effectiveMin = Math.max(0, Math.min(pool.fillMin(), effectiveMax));
        int k = rollKCount(effectiveMin, effectiveMax, localPos, worldSeed, carriageIndex);
        if (k <= 0) return List.of();
        int[] slotsToFill = resolveSlotSubset(slotCount, k, localPos, worldSeed, carriageIndex);

        List<ItemStack> out = new ArrayList<>();
        for (int slot : slotsToFill) {
            ContainerContentsEntry picked = pickEntry(pool, totalWeight, localPos, worldSeed, carriageIndex, slot);
            if (picked == null || picked.isAir()) continue;
            int rolledCount = rollItemCount(picked.minCount(), picked.count(), localPos, worldSeed, carriageIndex, slot);
            ItemStack stack = rollItemStack(picked, rolledCount, localPos, worldSeed, carriageIndex, diffIndex, slot, registries);
            if (stack.isEmpty()) continue;
            out.add(stack);
            if (splitOverflow) {
                out.addAll(rollsEachBook(picked)
                    ? extraBooks(picked, stack, rolledCount, localPos, worldSeed, carriageIndex, diffIndex, slot, registries)
                    : overflowStacks(stack, rolledCount));
            }
        }
        return out;
    }

    /**
     * True for an entry whose items each roll on their own: books with random enchantments, packed
     * shulker boxes and random totems, so two from one vault are not copies of each other.
     */
    static boolean rollsEachBook(ContainerContentsEntry picked) {
        return (picked.hasEnchants() && picked.enchants().hasRandom()) || picked.hasContents()
            || isRandomTotem(picked);
    }

    private static boolean isRandomTotem(ContainerContentsEntry picked) {
        return resolveItem(picked.itemId()) == ModItems.RANDOM_TOTEM.get();
    }

    /**
     * The books beyond {@code first} that a rich-book roll of {@code rolledCount} still owes, each
     * rolled on its own ({@link #EXTRA_BOOK_SLOT_STRIDE}) so a vault's 1-3 books are all different.
     */
    private static List<ItemStack> extraBooks(ContainerContentsEntry picked, ItemStack first, int rolledCount,
                                              BlockPos localPos, long worldSeed, int carriageIndex,
                                              int diffIndex, int slot, HolderLookup.Provider registries) {
        List<ItemStack> out = new ArrayList<>();
        for (int i = 1; i <= rolledCount - first.getCount(); i++) {
            ItemStack book = rollItemStack(picked, 1, localPos, worldSeed, carriageIndex, diffIndex,
                slot + EXTRA_BOOK_SLOT_STRIDE * i, registries);
            if (!book.isEmpty()) out.add(book);
        }
        return out;
    }

    /**
     * The stacks beyond {@code first} that a roll of {@code rolledCount} still owes once
     * {@link #rollItemStack} has cut {@code first} to its max stack: copies of {@code first},
     * each at most a full stack, until the count is met. Empty when nothing was cut.
     */
    static List<ItemStack> overflowStacks(ItemStack first, int rolledCount) {
        int max = first.getMaxStackSize();
        int remaining = rolledCount - first.getCount();
        if (remaining <= 0 || first.getCount() < max) return List.of();
        List<ItemStack> out = new ArrayList<>();
        while (remaining > 0) {
            int n = Math.min(max, remaining);
            out.add(first.copyWithCount(n));
            remaining -= n;
        }
        return out;
    }

    /**
     * Deterministic K = uniform integer in {@code [min, max]}. Same mixer
     * basis as the slot-pick / count rolls but with a distinct salt so all
     * three rolls are independent.
     *
     * <p>Package-private so {@link EntityVariantApplicator} can drive its
     * slot-aware armor stand fill with the same seed math.</p>
     */
    static int rollKCount(int min, int max, BlockPos localPos, long worldSeed, int carriageIndex) {
        if (max <= min) return min;
        long state = worldSeed
            ^ ((long) localPos.getX() * MIX_X)
            ^ ((long) localPos.getY() * MIX_Y)
            ^ ((long) localPos.getZ() * MIX_Z)
            ^ ((long) carriageIndex * MIX_C)
            ^ 0x5BD1E995L; // K-roll salt
        state = (state ^ (state >>> 30)) * 0xBF58476D1CE4E5B9L;
        state = (state ^ (state >>> 27)) * 0x94D049BB133111EBL;
        state = state ^ (state >>> 31);
        int range = max - min + 1;
        return min + (int) ((state & 0x7FFFFFFFFFFFFFFFL) % range);
    }

    /**
     * Deterministic stack count for a slot — uniform in {@code [min, max]}.
     * Independent salt so it doesn't correlate with the entry pick.
     *
     * <p>With {@code min == 1} this is exactly the {@code [1, max]} roll every
     * pool used before entries had a minimum, so existing worlds roll the same
     * stacks.</p>
     *
     * <p>Package-private so {@link EntityVariantApplicator} can roll counts
     * the same way per equipment slot.</p>
     */
    static int rollItemCount(int min, int max, BlockPos localPos, long worldSeed, int carriageIndex, int slot) {
        if (min < 1) min = 1;
        if (max <= min) return Math.max(1, max);
        long state = worldSeed
            ^ ((long) localPos.getX() * MIX_X)
            ^ ((long) localPos.getY() * MIX_Y)
            ^ ((long) localPos.getZ() * MIX_Z)
            ^ ((long) carriageIndex * MIX_C)
            ^ ((long) slot * MIX_S)
            ^ 0xA5A5A5A5DEADBEEFL; // count-roll salt
        state = (state ^ (state >>> 30)) * 0xBF58476D1CE4E5B9L;
        state = (state ^ (state >>> 27)) * 0x94D049BB133111EBL;
        state = state ^ (state >>> 31);
        return min + (int) ((state & 0x7FFFFFFFFFFFFFFFL) % (max - min + 1));
    }

    /**
     * Pick {@code count} slot indices from {@code [0..slots)} via seeded
     * Fisher–Yates. Returns the prefix of length {@code count}.
     */
    private static int[] resolveSlotSubset(int slots, int count, BlockPos localPos,
                                           long worldSeed, int carriageIndex) {
        if (count >= slots) {
            int[] all = new int[slots];
            for (int i = 0; i < slots; i++) all[i] = i;
            return all;
        }
        if (count <= 0) return new int[0];
        long state = worldSeed
            ^ ((long) localPos.getX() * MIX_X)
            ^ ((long) localPos.getY() * MIX_Y)
            ^ ((long) localPos.getZ() * MIX_Z)
            ^ ((long) carriageIndex * MIX_C);
        int[] order = new int[slots];
        for (int i = 0; i < slots; i++) order[i] = i;
        for (int i = slots - 1; i > 0; i--) {
            state = (state ^ (state >>> 30)) * 0xBF58476D1CE4E5B9L;
            state = (state ^ (state >>> 27)) * 0x94D049BB133111EBL;
            state = state ^ (state >>> 31);
            int j = (int) ((state & 0x7FFFFFFFFFFFFFFFL) % (i + 1));
            int tmp = order[i];
            order[i] = order[j];
            order[j] = tmp;
        }
        int[] picked = new int[count];
        System.arraycopy(order, 0, picked, 0, count);
        return picked;
    }

    /**
     * Slot count for a container BE at {@code state}. Public so the menu
     * controller can show a hint of "max" when the player nudges fill count
     * past the container's capacity.
     */
    public static int slotsForContainer(BlockState state) {
        if (isBrushable(state)) return 1;
        if (VaultLoot.isVault(state)) return VaultLoot.VAULT_SLOTS;
        if (isEndPedestal(state)) return 1;
        return containerSlotsFor(state);
    }

    /**
     * Slot count for a container BE. Looks up the BE type's default instance,
     * casts to {@link Container}. Returns 0 for non-container BEs.
     */
    private static int containerSlotsFor(BlockState state) {
        if (isEndPedestal(state)) return 1;
        // A Vista TV's block entity is a one-slot container, but the slot is its tuner: loot rolled
        // into it hid there and spilled when the TV broke. No pool ever fills a TV.
        if (games.brennan.dungeontrain.compat.vista.TvBlocks.isTelevision(state)) return 0;
        return nativeContainerSlots(state);
    }

    /** Native vanilla {@link Container} slot count, or 0 if the BE doesn't implement it. */
    private static int nativeContainerSlots(BlockState state) {
        BlockEntityType<?> beType = beTypeFor(state);
        if (beType == null) return 0;
        try {
            BlockEntity probe = beType.create(BlockPos.ZERO, state);
            if (probe instanceof Container c) return c.getContainerSize();
        } catch (Throwable ignored) {
            // Some BEs throw on null Level access during construction — bail.
        }
        return 0;
    }

    public static boolean isDecoratedPot(BlockState state) {
        return state.is(Blocks.DECORATED_POT) || isGloomslatePot(state);
    }

    /**
     * Deeper Darker's Gloomslate Pot — a vase like vanilla's: its block entity is the same single-item
     * container holding its stack under the {@link #NBT_POT_ITEM} key, so every pot path here (the roll, the
     * Luck bonus, the drop on break) treats it as a decorated pot. (The mod's Ancient Vase has no block entity
     * at all — it drops its own loot table on break — so it needs nothing from here.)
     */
    public static boolean isGloomslatePot(BlockState state) {
        return net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(state.getBlock()).equals(GLOOMSLATE_POT);
    }

    /** BetterEnd pedestal block entity's key for the one stack it shows on top. */
    public static final String NBT_PEDESTAL_ITEM = "active_item";

    /**
     * A BetterEnd pedestal (quartz, purpur, flavolite, jadestone…): a one-slot container that shows its item on
     * top. Matched by id, so DT needs no BetterEnd class. The Infusion Pedestal (disabled ritual crafting) and the
     * Eternal Pedestal (its portal) are left out.
     */
    public static boolean isEndPedestal(BlockState state) {
        net.minecraft.resources.ResourceLocation id =
            net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(state.getBlock());
        return isEndPedestalId(id.getNamespace(), id.getPath());
    }

    /** Key of the Stage Pedestal's preview list: every item its pool can roll, which the editor cycles on top. */
    public static final String NBT_PEDESTAL_PREVIEW = "dt_preview";

    /** The Stage Pedestal placeholder (not a real BetterEnd pedestal). */
    public static boolean isStagePedestal(BlockState state) {
        net.minecraft.resources.ResourceLocation id =
            net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(state.getBlock());
        return "dungeontrain".equals(id.getNamespace()) && "stage_pedestal".equals(id.getPath());
    }

    /**
     * {@code tag} with the preview list set to each distinct item of {@code pool}, in pool order, or removed when
     * {@code pool} is null, so a real pedestal stamped from a Stage Pedestal never keeps the editor-only list.
     */
    static CompoundTag withPedestalPreview(CompoundTag tag, @Nullable ContainerContentsPool pool) {
        tag.remove(NBT_PEDESTAL_PREVIEW);
        if (pool == null) return tag;
        ListTag ids = new ListTag();
        java.util.Set<String> seen = new java.util.LinkedHashSet<>();
        for (ContainerContentsEntry e : pool.entries()) {
            if (seen.add(e.itemId().toString())) ids.add(net.minecraft.nbt.StringTag.valueOf(e.itemId().toString()));
        }
        if (!ids.isEmpty()) tag.put(NBT_PEDESTAL_PREVIEW, ids);
        return tag;
    }

    static boolean isEndPedestalId(String namespace, String path) {
        // The Stage Pedestal placeholder holds its item the same way, so a pool links to it in the editor.
        if ("dungeontrain".equals(namespace) && "stage_pedestal".equals(path)) return true;
        return "betterend".equals(namespace) && path.endsWith("_pedestal")
            && !"infusion_pedestal".equals(path) && !"eternal_pedestal".equals(path);
    }

    /**
     * Pedestal roll path: the vase's single-item roll written under {@link #NBT_PEDESTAL_ITEM}, at a count of
     * one (a pedestal only ever takes one item), with no Luck-potion bonus.
     */
    static CompoundTag rollEndPedestal(ContainerContentsPool pool, int totalWeight,
                                               BlockPos localPos, long worldSeed, int carriageIndex,
                                               int diffIndex,
                                               @Nullable CompoundTag baseNbt,
                                               HolderLookup.Provider registries) {
        CompoundTag out = baseNbt == null ? new CompoundTag() : baseNbt.copy();
        out.remove(NBT_PEDESTAL_ITEM);
        out.remove("Items");
        return putSingleItem(out, pool, totalWeight, localPos, worldSeed, carriageIndex, diffIndex, registries,
            NBT_PEDESTAL_ITEM, /*maxCount*/ 1);
    }

    private static final net.minecraft.resources.ResourceLocation GLOOMSLATE_POT =
        net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("deeperdarker", "gloomslate_pot");

    /**
     * Decorated-pot roll path — picks a single weighted entry and writes it as
     * an {@link ItemStack} CompoundTag under vanilla's {@link #NBT_POT_ITEM}
     * key. The {@code fillMin}/{@code fillMax} pool semantics are preserved
     * for vases: with {@code effectiveMax = min(fillMax, 1)} the K-roll either
     * picks "1" (an item drops) or "0" (no item this carriage), giving the
     * same rarity dial the chest path uses. Vanilla's
     * {@code DecoratedPotBlock.onRemove} then handles the world drop on break.
     */
    private static CompoundTag rollDecoratedPot(ContainerContentsPool pool, int totalWeight,
                                                BlockPos localPos, long worldSeed, int carriageIndex,
                                                int diffIndex,
                                                @Nullable CompoundTag baseNbt,
                                                HolderLookup.Provider registries) {
        CompoundTag out = baseNbt == null ? new CompoundTag() : baseNbt.copy();
        out.remove(NBT_POT_ITEM);
        // Vases also bake their single Luck-potion bonus candidate now, from the same pool —
        // whether or not the base roll below lands an item, so a lucky breaker can still get
        // one out of a vase that rolled empty (mirrors chests, whose bonus fills empty slots).
        ListTag bonus = LuckyBonusRoller.preRoll(
            pool, localPos, worldSeed, carriageIndex, diffIndex, LuckyBonusRoller.VASE_BONUS, registries);
        out = LuckyBonusRoller.withBonus(out, bonus);
        return putSingleItem(out, pool, totalWeight, localPos, worldSeed, carriageIndex, diffIndex, registries);
    }

    /**
     * One loot pot in {@link RandomVariantLoot#POT_DECOR_CHANCE} gets random sherd sides, written as
     * vanilla's {@code sherds} key. A pot whose template already carries sherds keeps them.
     */
    private static CompoundTag withRandomSherdSides(CompoundTag pot, BlockPos localPos, long worldSeed,
                                                    int carriageIndex, HolderLookup.Provider registries) {
        if (pot.contains(NBT_POT_SHERDS)) return pot;
        PotDecorations sides = RandomVariantLoot.decoratePot(
            mix(localPos, worldSeed, carriageIndex, /*slot*/ 0, SALT_POT_DECOR), registries);
        return sides.equals(PotDecorations.EMPTY) ? pot : sides.save(pot);
    }

    /**
     * Brushable roll path — the vase's single-item roll written under the same {@code item} key,
     * minus the Luck-potion bonus (that is served when a vase breaks; nothing brushes one out).
     * Any {@code LootTable} / {@code LootTableSeed} is dropped first: vanilla
     * {@code BrushableBlockEntity} prefers a stored table over {@code item}, so leaving one behind
     * would quietly put the archaeology loot back.
     */
    private static CompoundTag rollBrushable(ContainerContentsPool pool, int totalWeight,
                                             BlockPos localPos, long worldSeed, int carriageIndex,
                                             int diffIndex,
                                             @Nullable CompoundTag baseNbt,
                                             HolderLookup.Provider registries) {
        CompoundTag out = baseNbt == null ? new CompoundTag() : baseNbt.copy();
        out.remove(NBT_POT_ITEM);
        out.remove(NBT_BRUSHABLE_LOOT_TABLE);
        out.remove(NBT_BRUSHABLE_LOOT_SEED);
        return putSingleItem(out, pool, totalWeight, localPos, worldSeed, carriageIndex, diffIndex, registries);
    }

    /**
     * Roll K in {@code [fillMin, min(fillMax, 1)]} and, when it lands on 1, write one weighted pick
     * into {@code out} under {@link #NBT_POT_ITEM}. Shared by the two single-item holders.
     */
    private static CompoundTag putSingleItem(CompoundTag out, ContainerContentsPool pool, int totalWeight,
                                             BlockPos localPos, long worldSeed, int carriageIndex,
                                             int diffIndex, HolderLookup.Provider registries) {
        return putSingleItem(out, pool, totalWeight, localPos, worldSeed, carriageIndex, diffIndex, registries,
            NBT_POT_ITEM, Integer.MAX_VALUE);
    }

    /** As above, under {@code key}, the stack capped at {@code maxCount}. */
    private static CompoundTag putSingleItem(CompoundTag out, ContainerContentsPool pool, int totalWeight,
                                             BlockPos localPos, long worldSeed, int carriageIndex,
                                             int diffIndex, HolderLookup.Provider registries,
                                             String key, int maxCount) {
        int effectiveMax = pool.fillMax() == ContainerContentsPool.FILL_ALL
            ? 1 : Math.min(pool.fillMax(), 1);
        int effectiveMin = Math.max(0, Math.min(pool.fillMin(), effectiveMax));
        int k = rollKCount(effectiveMin, effectiveMax, localPos, worldSeed, carriageIndex);
        if (k <= 0) return out;

        ContainerContentsEntry picked = pickEntry(pool, totalWeight, localPos, worldSeed, carriageIndex, /*slot*/ 0);
        if (picked == null || picked.isAir()) return out;

        int rolledCount = rollItemCount(picked.minCount(), picked.count(), localPos, worldSeed, carriageIndex, /*slot*/ 0);
        ItemStack stack = rollItemStack(picked, rolledCount, localPos, worldSeed, carriageIndex, diffIndex, /*slot*/ 0, registries);
        if (stack.isEmpty()) return out;
        if (stack.getCount() > maxCount) stack = stack.copyWithCount(maxCount);
        CompoundTag stackTag = (CompoundTag) stack.save(registries, new CompoundTag());
        out.put(key, stackTag);
        return ChestSenseRarity.withRarestPct(out, ChestSenseRarity.pctOf(picked.weight(), totalWeight));
    }

    // ------------------------------------------------------------------
    //  Brushable blocks (suspicious sand / gravel) — archaeology loot
    // ------------------------------------------------------------------

    /** Vanilla {@code BrushableBlockEntity} loot-table NBT keys (1.21.1). */
    private static final String NBT_BRUSHABLE_LOOT_TABLE = "LootTable";
    private static final String NBT_BRUSHABLE_LOOT_SEED  = "LootTableSeed";

    /** Loot table stamped onto suspicious gravel (its natural world-gen home). */
    private static final ResourceLocation BRUSHABLE_GRAVEL_TABLE =
        ResourceLocation.withDefaultNamespace("archaeology/trail_ruins_common");
    /** Loot table stamped onto suspicious sand (the iconic desert-pyramid dig). */
    private static final ResourceLocation BRUSHABLE_SAND_TABLE =
        ResourceLocation.withDefaultNamespace("archaeology/desert_pyramid");

    /**
     * True for any {@link BrushableBlock} — suspicious sand and suspicious
     * gravel. Their {@code BrushableBlockEntity} is not a {@link Container}, so
     * it never reaches the chest/pot roll paths; it takes the dedicated
     * {@link #stampArchaeologyLoot} path instead.
     */
    public static boolean isBrushable(BlockState state) {
        return state.getBlock() instanceof BrushableBlock;
    }

    /**
     * True for any block the loot (C) menu can author a pool for: a vanilla {@link Container}, or a
     * brushable block, whose single dig item rolls from the pool like a vase's, or a vault, which
     * rolls each player's reward from it on unlock ({@link VaultLoot}).
     */
    public static boolean isLootAuthorable(BlockState state) {
        return isContainerState(state) || isBrushable(state) || VaultLoot.isVault(state);
    }

    /**
     * Stamp a vanilla archaeology loot table + a deterministic seed onto a
     * brushable block's BE NBT so brushing it on the train yields a random
     * item, exactly like world-gen suspicious sand. Vanilla
     * {@code BrushableBlockEntity.loadAdditional} prefers a stored
     * {@code LootTable} over any pre-set {@code item} and resolves it lazily on
     * brush ({@code unpackLootTable}) — so we only need to write the two keys.
     *
     * <p>Deterministic per carriage cell: the {@code LootTableSeed} is derived
     * from {@code (worldSeed, carriageIndex, localPos)} with the same mixer the
     * chest path uses, so the same sand block at the same seed always digs up
     * the same loot.</p>
     *
     * <p>Idempotent / author-respecting: if {@code baseNbt} already carries a
     * {@code LootTable} or a non-empty {@code item} (an author baked loot in),
     * it is returned unchanged.</p>
     */
    public static CompoundTag stampArchaeologyLoot(BlockState state, @Nullable CompoundTag baseNbt,
                                                   BlockPos localPos, long worldSeed, int carriageIndex) {
        if (baseNbt != null
            && (baseNbt.contains(NBT_BRUSHABLE_LOOT_TABLE) || baseNbt.contains(NBT_POT_ITEM))) {
            return baseNbt;
        }
        ResourceLocation table = state.is(Blocks.SUSPICIOUS_GRAVEL)
            ? BRUSHABLE_GRAVEL_TABLE
            : BRUSHABLE_SAND_TABLE;
        long seed = mix(localPos, worldSeed, carriageIndex, /*slot*/ 0, SALT_BRUSHABLE_SEED);

        CompoundTag out = baseNbt == null ? new CompoundTag() : baseNbt.copy();
        out.putString(NBT_BRUSHABLE_LOOT_TABLE, table.toString());
        out.putLong(NBT_BRUSHABLE_LOOT_SEED, seed);
        return out;
    }

    /** Furnace family — 3-slot cookers with semantic slots (input / fuel / output). */
    public static boolean isFurnaceLike(BlockState state) {
        return state.is(Blocks.FURNACE)
            || state.is(Blocks.BLAST_FURNACE)
            || state.is(Blocks.SMOKER);
    }

    private static RecipeType<? extends AbstractCookingRecipe> furnaceRecipeType(BlockState state) {
        if (state.is(Blocks.BLAST_FURNACE)) return RecipeType.BLASTING;
        if (state.is(Blocks.SMOKER))         return RecipeType.SMOKING;
        return RecipeType.SMELTING;
    }

    /**
     * Furnace-aware roll. Each pool entry classifies by its function in a
     * priority cascade:
     * <ol>
     *   <li>cookable for this furnace's recipe type → input slot (0)</li>
     *   <li>else fuel (positive burn time) → fuel slot (1)</li>
     *   <li>else (smelt-result or none-of-the-above) → output slot (2)</li>
     * </ol>
     *
     * <p>An item that is both cookable AND fuel (e.g. some wood logs) lands in
     * the input slot — cookable wins by priority. Charcoal (fuel AND a
     * smelt-result) lands in the fuel slot — fuel wins over smelt-result.</p>
     *
     * <p>The pool's fillMin/fillMax still controls how many slots get filled —
     * K = uniform(fillMin, min(fillMax, 3)). Slots are attempted in priority
     * order; a slot whose bucket is empty is skipped without consuming K, so
     * a K=1 pool with only fuel will still put the fuel in slot 1 rather than
     * leaving the furnace empty.</p>
     */
    private static CompoundTag rollFurnace(ContainerContentsPool pool, BlockState state,
                                           BlockPos localPos, long worldSeed, int carriageIndex,
                                           int diffIndex,
                                           @Nullable CompoundTag baseNbt,
                                           HolderLookup.Provider registries,
                                           @Nullable Level level) {
        RecipeType<? extends AbstractCookingRecipe> rt = furnaceRecipeType(state);
        final int FURNACE_SLOTS = 3;
        int effectiveMax = pool.fillMax() == ContainerContentsPool.FILL_ALL
            ? FURNACE_SLOTS : Math.min(pool.fillMax(), FURNACE_SLOTS);
        int effectiveMin = Math.max(0, Math.min(pool.fillMin(), effectiveMax));
        int k = rollKCount(effectiveMin, effectiveMax, localPos, worldSeed, carriageIndex);

        if (DebugFlags.logLootRolls()) {
            int pinned0 = 0, pinned1 = 0, pinned2 = 0, auto = 0;
            for (ContainerContentsEntry e : pool.entries()) {
                int so = e.slotOverride();
                if (so == 0) pinned0++;
                else if (so == 1) pinned1++;
                else if (so == 2) pinned2++;
                else auto++;
            }
            LOGGER.info("[DT-furnace] rollFurnace block={} K={} fillMin={} fillMax={} entries={} pinned(in/fuel/out/auto)={}/{}/{}/{} carriageIdx={} localPos={}",
                state.getBlock(), k, pool.fillMin(), pool.fillMax(),
                pool.entries().size(), pinned0, pinned1, pinned2, auto,
                carriageIndex, localPos);
        }

        ListTag items = new ListTag();
        int filled = 0;

        // Per slot, prefer entries the author has explicitly pinned to that
        // slot (slotOverride == slot). Pinned items override the cookable /
        // fuel functional checks — the author has decided "this goes here"
        // regardless of recipe data. Only fall through to the auto bucket
        // when no entry was pinned to that slot.
        if (filled < k) {
            ContainerContentsEntry input = pickForSlot(pool, ContainerContentsEntry.SLOT_INPUT,
                e -> isCookable(e, rt, level) && e.slotOverride() == ContainerContentsEntry.SLOT_AUTO,
                localPos, worldSeed, carriageIndex);
            boolean wrote = appendRolled(items, ContainerContentsEntry.SLOT_INPUT, input,
                localPos, worldSeed, carriageIndex, diffIndex, registries);
            if (DebugFlags.logLootRolls()) {
                LOGGER.info("[DT-furnace] slot0 picked={} wrote={}",
                    input == null ? "null" : input.itemId(), wrote);
            }
            if (wrote) filled++;
        }

        if (filled < k) {
            ContainerContentsEntry fuel = pickForSlot(pool, ContainerContentsEntry.SLOT_FUEL,
                e -> isFuel(e, rt) && !isCookable(e, rt, level) && e.slotOverride() == ContainerContentsEntry.SLOT_AUTO,
                localPos, worldSeed, carriageIndex);
            boolean wrote = appendRolled(items, ContainerContentsEntry.SLOT_FUEL, fuel,
                localPos, worldSeed, carriageIndex, diffIndex, registries);
            if (DebugFlags.logLootRolls()) {
                LOGGER.info("[DT-furnace] slot1 picked={} wrote={}",
                    fuel == null ? "null" : fuel.itemId(), wrote);
            }
            if (wrote) filled++;
        }

        if (filled < k) {
            ContainerContentsEntry out2 = pickForSlot(pool, ContainerContentsEntry.SLOT_OUTPUT,
                e -> !isCookable(e, rt, level) && !isFuel(e, rt) && e.slotOverride() == ContainerContentsEntry.SLOT_AUTO,
                localPos, worldSeed, carriageIndex);
            boolean wrote = appendRolled(items, ContainerContentsEntry.SLOT_OUTPUT, out2,
                localPos, worldSeed, carriageIndex, diffIndex, registries);
            if (DebugFlags.logLootRolls()) {
                LOGGER.info("[DT-furnace] slot2 picked={} wrote={}",
                    out2 == null ? "null" : out2.itemId(), wrote);
            }
            if (wrote) filled++;
        }

        CompoundTag out = baseNbt == null ? new CompoundTag() : baseNbt.copy();
        out.put("Items", items);
        return out;
    }

    /**
     * Two-tier pick for a furnace slot: explicit override wins, then auto bucket.
     *
     * <p>Tier 1 — entries with {@code slotOverride == slot}. These are author-pinned
     * and override the functional checks (a wooden sword pinned to the fuel slot
     * lands in the fuel slot even though it's also cookable).</p>
     *
     * <p>Tier 2 — entries matching {@code autoBucket}. The {@code autoBucket} filter
     * should restrict to entries with {@code slotOverride == SLOT_AUTO} so pinned
     * entries don't get double-counted across slots.</p>
     */
    @Nullable
    private static ContainerContentsEntry pickForSlot(ContainerContentsPool pool, int slot,
                                                      Predicate<ContainerContentsEntry> autoBucket,
                                                      BlockPos localPos, long worldSeed, int carriageIndex) {
        ContainerContentsEntry explicit = pickFiltered(pool,
            e -> e.slotOverride() == slot,
            localPos, worldSeed, carriageIndex, slot);
        if (explicit != null) return explicit;
        return pickFiltered(pool, autoBucket, localPos, worldSeed, carriageIndex, slot);
    }

    /**
     * Weighted pick over the subset of pool entries matching {@code filter}.
     * Returns null when the subset is empty or all subset weights are 0.
     * Mixer uses {@code slot} so different slots produce independent picks.
     *
     * <p>Package-private so {@link EntityVariantApplicator}'s slot-aware fill
     * can reuse the same weighted-filter pick for per-equipment-slot rolls.</p>
     */
    @Nullable
    static ContainerContentsEntry pickFiltered(ContainerContentsPool pool,
                                               Predicate<ContainerContentsEntry> filter,
                                               BlockPos localPos, long worldSeed,
                                               int carriageIndex, int slot) {
        List<ContainerContentsEntry> subset = new ArrayList<>();
        int subsetWeight = 0;
        for (ContainerContentsEntry e : pool.entries()) {
            if (!filter.test(e)) continue;
            subset.add(e);
            subsetWeight += e.weight();
        }
        if (subset.isEmpty() || subsetWeight <= 0) return null;

        long mixed = worldSeed
            ^ ((long) localPos.getX() * MIX_X)
            ^ ((long) localPos.getY() * MIX_Y)
            ^ ((long) localPos.getZ() * MIX_Z)
            ^ ((long) carriageIndex * MIX_C)
            ^ ((long) slot * MIX_S);
        mixed = (mixed ^ (mixed >>> 30)) * 0xBF58476D1CE4E5B9L;
        mixed = (mixed ^ (mixed >>> 27)) * 0x94D049BB133111EBL;
        mixed = mixed ^ (mixed >>> 31);
        long unsigned = mixed & 0x7FFFFFFFFFFFFFFFL;
        int target = (int) (unsigned % subsetWeight);
        for (ContainerContentsEntry e : subset) {
            target -= e.weight();
            if (target < 0) return e;
        }
        return subset.get(subset.size() - 1);
    }

    /** True if the entry's item has a positive burn time for the given cooking type. */
    private static boolean isFuel(ContainerContentsEntry e, RecipeType<?> recipeType) {
        Item item = resolveItem(e.itemId());
        if (item == null) return false;
        return new ItemStack(item).getBurnTime(recipeType) > 0;
    }

    /** True if the entry's item has a matching cooking recipe for the given type. */
    private static boolean isCookable(ContainerContentsEntry e,
                                      RecipeType<? extends AbstractCookingRecipe> recipeType,
                                      @Nullable Level level) {
        if (level == null) return false;
        Item item = resolveItem(e.itemId());
        if (item == null) return false;
        SingleRecipeInput input = new SingleRecipeInput(new ItemStack(item));
        Optional<? extends RecipeHolder<? extends AbstractCookingRecipe>> recipe =
            level.getRecipeManager().getRecipeFor(recipeType, input, level);
        return recipe.isPresent();
    }

    /**
     * Roll count + stack and write the NBT entry into {@code items} at
     * {@code slot}. Returns true when an entry was actually added — caller uses
     * this to decide whether the slot "consumed" a fill count.
     */
    private static boolean appendRolled(ListTag items, int slot, @Nullable ContainerContentsEntry picked,
                                        BlockPos localPos, long worldSeed, int carriageIndex, int diffIndex,
                                        HolderLookup.Provider registries) {
        if (picked == null || picked.isAir()) return false;
        int rolledCount = rollItemCount(picked.minCount(), picked.count(), localPos, worldSeed, carriageIndex, slot);
        ItemStack stack = rollItemStack(picked, rolledCount, localPos, worldSeed, carriageIndex, diffIndex, slot, registries);
        if (stack.isEmpty()) return false;
        CompoundTag stackTag = (CompoundTag) stack.save(registries, new CompoundTag());
        stackTag.putByte("Slot", (byte) slot);
        items.add(stackTag);
        return true;
    }

    /**
     * Build the rolled {@link ItemStack} for a chosen pool entry. Materializes
     * the registered Item, clamps the stack size to its max, then conditionally
     * applies random durability and a random enchantment.
     *
     * <p>Each gate (durability, enchantment) uses an independent deterministic
     * salt so toggling one effect doesn't shift the other's roll outcome — the
     * same chest at the same world seed always produces the same loot.</p>
     *
     * <p>Package-private so {@link EntityVariantApplicator}'s slot-aware fill
     * can call the same per-stack roll with its slot ordinal as the slot key.</p>
     */
    static ItemStack rollItemStack(ContainerContentsEntry picked, int rolledCount,
                                           BlockPos localPos, long worldSeed,
                                           int carriageIndex, int slot,
                                           HolderLookup.Provider registries) {
        return rollItemStack(picked, rolledCount, localPos, worldSeed,
            carriageIndex, carriageIndex, slot, registries);
    }

    /**
     * {@link #rollItemStack(ContainerContentsEntry, int, BlockPos, long, int, int, HolderLookup.Provider)}
     * with the difficulty frame split out from the seed frame.
     *
     * <p>{@code carriageIndex} is purely an RNG seed input; {@code diffIndex} is the
     * <em>carriage-equivalent position index</em> fed to
     * {@link DifficultyProgression#positionTier} for stat scaling. For carriages the two
     * are the same value (a carriage's pIdx is both its seed key and its position). For
     * world-X-keyed placements such as tunnels they are not: the seed wants the raw
     * world-X so neighbouring tiles stay distinct, while the tier wants
     * {@code floorDiv(worldX, carriageLength)} — see {@code TunnelPlacer}.</p>
     */
    static ItemStack rollItemStack(ContainerContentsEntry picked, int rolledCount,
                                           BlockPos localPos, long worldSeed,
                                           int carriageIndex, int diffIndex, int slot,
                                           HolderLookup.Provider registries) {
        ItemStack stack = rollItemStackUnmarked(picked, rolledCount, localPos, worldSeed,
            carriageIndex, diffIndex, slot, registries);
        // New gear, with its carriage when a train carriage's stamp is in scope (tunnels and
        // dimensional carriages roll here too, under other kinds of index).
        ItemProvenance.markFresh(stack, ProvenanceScope.current());
        return stack;
    }

    private static ItemStack rollItemStackUnmarked(ContainerContentsEntry picked, int rolledCount,
                                                   BlockPos localPos, long worldSeed,
                                                   int carriageIndex, int diffIndex, int slot,
                                                   HolderLookup.Provider registries) {
        Item item = resolveItem(picked.itemId());
        if (item == null) return ItemStack.EMPTY;

        // Editor-only placeholder dungeontrain:random_book — substitute a
        // stamped vanilla WRITTEN_BOOK rolled from RandomBookRegistry. Pool
        // empty → return EMPTY so the slot stays empty rather than dropping
        // the useless placeholder into the world.
        // Furnace path note: a substituted written book lands in the output
        // slot (fails isCookable + isFuel). Cosmetically odd but harmless.
        if (item == ModItems.RANDOM_BOOK.get()) {
            // No leaderboard share here any more. A random book is a random book; the numbers-about-you
            // books reach loot through their own entry (dungeontrain:stats_book), which the loot tables
            // place explicitly. Hiding them inside this roll meant an author reading a loot table could
            // not see they were in it at all.
            // Community shared-books DISCOVERY: when the server has opted in and the per-roll coin-flip
            // hits the read-scaled chance (0% until hardcoded random books get read, up to the config
            // max at 100% read), substitute an approved community book from the relay pool (crediting
            // its author). Falls back to the local narrative pool when discovery is off, the chance
            // misses, or the shared pool is empty/offline — local behaviour unchanged whenever the
            // feature can't produce a book.
            if (SharedBookGate.canDiscover()) {
                double chance = sharedBookLootChanceForWorld();
                if (chance > 0.0 && rollSharedBookChance(chance, localPos, worldSeed, carriageIndex, slot)) {
                    // Taper hit → this slot should become a community book. WHICH book is chosen per-player
                    // when the stack first reaches a hand (SharedBookSelector via NarrativeBookEvents), so
                    // bake a local placeholder now and mark it pending rather than resolving world-wide here.
                    long pendingSeed = mix(localPos, worldSeed, carriageIndex, slot, SALT_RANDOM_BOOK);
                    ItemStack local = RandomBookFactory.rollFromPool(pendingSeed).orElse(ItemStack.EMPTY);
                    if (!local.isEmpty()) PlayerBookPendingTag.markPending(local);
                    return local;
                }
            }
            long bookSeed = mix(localPos, worldSeed, carriageIndex, slot, SALT_RANDOM_BOOK);
            return RandomBookFactory.rollFromPool(bookSeed).orElse(ItemStack.EMPTY);
        }

        // Editor-only placeholder dungeontrain:random_playerbook — like
        // random_book, but sources EXCLUSIVELY from player-written community
        // books. The shared pool is tried unconditionally (no read-scaled
        // taper), so player books are the primary source. When discovery is
        // off or the shared pool is empty/offline it falls back to a hardcoded
        // local random book so the slot is never wasted.
        // Editor-only placeholder dungeontrain:random_leaderboard_book — a
        // deliberately-placed leaderboard book. Same bake-and-stamp as the
        // random_book share above, minus the coin flip: somebody asked for one.
        if (item == ModItems.RANDOM_LEADERBOARD_BOOK.get()) {
            return bakeLeaderboardPlaceholder(localPos, worldSeed, carriageIndex, slot);
        }

        // Editor-only placeholder dungeontrain:random_stat_book — a deliberately-placed Faulthurst stat
        // book. Same bake as the random_book share above, minus the coin flip: somebody asked for one.
        if (item == ModItems.RANDOM_STAT_BOOK.get()) {
            return bakeStatBook(localPos, worldSeed, carriageIndex, slot);
        }

        // Loot-facing dungeontrain:stats_book — the coin-flip between the two above, and the entry
        // ordinary loot tables carry. Which kind a slot becomes is decided here and for good.
        if (item == ModItems.STATS_BOOK.get()) {
            return bakeStatsBook(localPos, worldSeed, carriageIndex, slot);
        }

        // Editor placeholders dungeontrain:random_potion / random_good_potion /
        // random_bad_potion — the ONLY entries that randomise a potion: any / beneficial /
        // harmful vanilla potion in a random bottle form. The entry's scale toggle decides
        // whether the power tier follows carriages travelled or the pick is flat.
        if (item == ModItems.RANDOM_POTION.get()) {
            return bakeRandomPotion(POTION_EFFECT_TIERS, picked.scaleWithDistance(), picked.includeLuck(), picked.potionForm(),
                localPos, worldSeed, carriageIndex, slot, rolledCount, registries);
        }
        if (item == ModItems.RANDOM_GOOD_POTION.get()) {
            return bakeRandomPotion(GOOD_POTION_TIERS, picked.scaleWithDistance(), picked.includeLuck(), picked.potionForm(),
                localPos, worldSeed, carriageIndex, slot, rolledCount, registries);
        }
        if (item == ModItems.RANDOM_BAD_POTION.get()) {
            return bakeRandomPotion(BAD_POTION_TIERS, picked.scaleWithDistance(), picked.includeLuck(), picked.potionForm(),
                localPos, worldSeed, carriageIndex, slot, rolledCount, registries);
        }

        // dungeontrain:random_totem — one Dungeon Totem by RandomTotemTable's weights, with no Void
        // Totem before the void (VoidTotemGate). A vault's several totems each roll on their own
        // (rollsEachBook). None registered: the vanilla totem.
        if (item == ModItems.RANDOM_TOTEM.get()) {
            long seed = mix(localPos, worldSeed, carriageIndex, slot, SALT_RANDOM_TOTEM);
            return RandomTotemTable.pick(seed, net.minecraft.core.registries.BuiltInRegistries.ITEM::containsKey,
                    VoidTotemGate.reachedAtCarriage(diffIndex))
                .map(id -> new ItemStack(net.minecraft.core.registries.BuiltInRegistries.ITEM.get(id)))
                .orElseGet(() -> new ItemStack(net.minecraft.world.item.Items.TOTEM_OF_UNDYING));
        }

        // A community photo; when the relay has none left to hand out, sometimes a disposable camera
        // instead — likelier the fewer photos the relay holds — so players go and take more. Otherwise
        // a player book, so the slot is never wasted.
        // Someone else's album; with none to hand out, the finder's own album instead.
        if (item == ModItems.RANDOM_PLAYERPHOTOALBUM.get()) {
            ItemStack album = FoundAlbums.rollFound(mix(localPos, worldSeed, carriageIndex, slot, SALT_RANDOM_BOOK));
            return album.isEmpty() ? new ItemStack(ModItems.YOUR_PHOTOALBUM.get()) : album;
        }
        if (item == ModItems.RANDOM_PLAYERPHOTO.get()) {
            ItemStack found = SharedPhotos.rollFound(mix(localPos, worldSeed, carriageIndex, slot, SALT_RANDOM_BOOK));
            if (!found.isEmpty()) return found;
            return rollPerMille(SharedPhotos.cameraFallbackPerMille(), localPos, worldSeed, carriageIndex, slot, SALT_PHOTO_CAMERA)
                ? DisposableCamera.create() : rollPlayerBook(localPos, worldSeed, carriageIndex, slot);
        }

        // The Live Eye slot. Baked with no player in sight, so it always bakes a pending Live Eye;
        // event/LiveEyeLootResolver decides — when a player first sees it (open, Jade look, or
        // arrival in their inventory) — whether it stays a Live Eye or becomes a TV.
        if (item == ModItems.RANDOM_LIVE_HEADPIECE.get()) {
            ItemStack headpiece = new ItemStack(ModItems.LIVE_HEADPIECE.get());
            LiveHeadpiecePendingTag.markPending(headpiece);
            // Baked while the Live Eye boost was on: a spare if it is seen after the boost ends.
            if (games.brennan.dungeontrain.event.LiveEyeBoost.boostedFor(carriageIndex)) {
                LiveHeadpiecePendingTag.markBoosted(headpiece);
            }
            return headpiece;
        }

        // Polaroid's plain instant camera is hidden (DisabledModContent); a loot entry for it is the
        // one camera players get — DT's disposable camera.
        if (item == ExposurePolaroid.Items.INSTANT_CAMERA.get()) {
            return DisposableCamera.create();
        }

        if (item == ModItems.RANDOM_PLAYERBOOK.get()) {
            return rollPlayerBook(localPos, worldSeed, carriageIndex, slot);
        }

        // Editor placeholders dungeontrain:random_pottery_sherd / random_goat_horn — any sherd /
        // any horn instrument, from the vanilla tags (see RandomVariantLoot).
        if (item == ModItems.RANDOM_POTTERY_SHERD.get()) {
            return RandomVariantLoot.bakeSherd(
                mix(localPos, worldSeed, carriageIndex, slot, SALT_RANDOM_SHERD), rolledCount, registries);
        }
        if (item == ModItems.RANDOM_GOAT_HORN.get()) {
            return RandomVariantLoot.bakeGoatHorn(
                mix(localPos, worldSeed, carriageIndex, slot, SALT_HORN_INSTRUMENT), registries);
        }

        int maxStack = new ItemStack(item).getMaxStackSize();
        ItemStack stack = new ItemStack(item, Math.max(1, Math.min(maxStack, rolledCount)));
        // A loot entry cannot store a horn's instrument, and a horn without one never plays.
        RandomVariantLoot.fillMissingInstrument(
            stack, mix(localPos, worldSeed, carriageIndex, slot, SALT_HORN_INSTRUMENT), registries);

        // A potion entry carries the potion the author added from their hand. Whether
        // that potion is kept or randomised is decided further down.
        ContainerContentsPotions.applyStoredPotion(stack, picked.potionId(), registries);
        // A written-book entry carries the signed book the author added from their hand.
        ContainerContentsBooks.applyStoredBook(stack, picked.book(), registries);
        // A shulker box entry naming a loot prefab comes out packed with a roll of that prefab.
        if (picked.hasContents()) {
            packShulker(stack, picked.contents(), localPos, worldSeed, carriageIndex, diffIndex, slot, registries);
        }
        // A book entry's own enchantments: exact ones (a Mending book) and/or a roll of different
        // max-level ones. It becomes an enchanted book, which the random-enchant roll below skips.
        if (picked.hasEnchants()) {
            stack = ContainerContentsEnchants.apply(stack, picked.enchants(),
                RandomSource.create(mix(localPos, worldSeed, carriageIndex, slot, SALT_BOOK_ENCHANTS)), registries);
            stack = EnchantLevelCap.clampToProgression(stack, DifficultyProgression.positionTier(diffIndex));
        }

        if (picked.randomDurability() && stack.isDamageableItem()
            && rollChance(picked.durabilityChance(), localPos, worldSeed,
                          carriageIndex, slot, SALT_DUR_CHANCE)) {
            int max = stack.getMaxDamage();
            if (max > 1) {
                int damage = rollUniformInt(max - 1, localPos, worldSeed,
                    carriageIndex, slot, SALT_DUR_VALUE);
                stack.setDamageValue(damage);
            }
        }

        // level = uniform draw over [1,30], mirroring the power input of a fully-
        // bookshelved (15-shelf) vanilla enchanting table — same "uniform draw within
        // a natural vanilla-derived bound" style as the durability roll above, and
        // shared by every enchantable entry in this pool (not book-specific).
        if (picked.randomEnchantment() && stack.isEnchantable()
            && rollChance(picked.enchantmentChance(), localPos, worldSeed,
                          carriageIndex, slot, SALT_ENCH_CHANCE)) {
            long seed = mix(localPos, worldSeed, carriageIndex, slot, SALT_ENCH_VALUE);
            RandomSource rs = RandomSource.create(seed);
            int level = 1 + rs.nextInt(30);
            Optional<HolderSet.Named<Enchantment>> nonTreasure = registries
                .lookup(Registries.ENCHANTMENT)
                .flatMap(reg -> reg.get(EnchantmentTags.IN_ENCHANTING_TABLE));
            if (nonTreasure.isPresent()) {
                // Must capture the return value: vanilla's enchantItem special-cases
                // Items.BOOK by internally reassigning to a NEW ItemStack(ENCHANTED_BOOK)
                // and enchanting THAT before returning it, rather than mutating the
                // passed-in stack in place (every other enchantable item IS mutated in
                // place, so this reassignment is a no-op for them but load-bearing here).
                stack = EnchantmentHelper.enchantItem(rs, stack, level, nonTreasure.get().stream());
                // Clamp rolled enchant levels to DT's progression cap (vanillaMax + tier/10) so a
                // cap-remover mod can't inflate loot beyond the carriage's difficulty — inert
                // without such a mod, since vanilla never rolls above its own max.
                stack = EnchantLevelCap.clampToProgression(stack,
                    DifficultyProgression.positionTier(diffIndex));
                if (DebugFlags.logLootRolls()) {
                    LOGGER.info("[DT-ench] item={} level={} result={} enchantments={} carriageIdx={} localPos={}",
                        item, level, stack.getItem(),
                        EnchantmentHelper.getEnchantmentsForCrafting(stack), carriageIndex, localPos);
                }
            }
        }

        // Otherwise-effectless ("Uncraftable") tipped arrows get a per-block
        // offensive effect. Keyed on (worldSeed, level) only — independent of
        // localPos/slot — so every arrow in the same 50-carriage block matches.
        applyEpochArrowEffect(stack, item, worldSeed, carriageIndex, registries);

        // Potions are never randomised here: a minecraft:potion entry spawns exactly the
        // potion it stores (Water, Awkward, Healing, ...; none stored → "Uncraftable").
        // Random potions are the dungeontrain:random_*_potion placeholders handled above.

        // Otherwise-effectless suspicious stews found in loot get a real
        // potion effect. There's no alternate "form" to swap to, so this
        // mutates stack in place rather than reassigning.
        applyEpochStewEffect(stack, item, localPos, worldSeed, carriageIndex, slot, registries);

        long nameSeed = mix(localPos, worldSeed, carriageIndex, slot, SALT_NAME);
        RandomSource nameRng = RandomSource.create(nameSeed);
        NameComposer.applyName(stack, nameRng);

        long statsSeed = mix(localPos, worldSeed, carriageIndex, slot, SALT_STATS);
        RandomSource statsRng = RandomSource.create(statsSeed);
        // Scale the stat roll by the difficulty tier at this position (deterministic
        // from diffIndex for a given difficulty offset, so the same chest rolls
        // identical stats; an admin /dungeontrain difficulty shifts the tier so loot
        // power tracks the carriage stage). Editor preview uses pIdx -1 → tier 0 → no bonus.
        // diffIndex is the carriage-equivalent position index, NOT the seed key — a
        // raw world-X here would inflate the tier by ~carriageLength.
        int diffTier = DifficultyProgression.positionTier(diffIndex);
        StatsModifier.applyStats(stack, statsRng,
            ItemStatLevelScaling.primaryStatBonus(stack, diffTier));
        // After the random-durability roll above: AIS keeps that wear's percentage of the new max.
        StatsModifier.applyMaxDurability(stack,
            RandomSource.create(mix(localPos, worldSeed, carriageIndex, slot, SALT_MAX_DURABILITY)),
            ItemStatLevelScaling.maxDurabilityFactor(stack, diffTier));

        RandomSource dyeChanceRng = RandomSource.create(
            mix(localPos, worldSeed, carriageIndex, slot, SALT_DYE_CHANCE));
        RandomSource dyeValueRng = RandomSource.create(
            mix(localPos, worldSeed, carriageIndex, slot, SALT_DYE_VALUE));
        ArmorAppearanceRoller.maybeApplyDye(stack, dyeChanceRng, dyeValueRng);

        RandomSource trimChanceRng = RandomSource.create(
            mix(localPos, worldSeed, carriageIndex, slot, SALT_TRIM_CHANCE));
        RandomSource trimPatternRng = RandomSource.create(
            mix(localPos, worldSeed, carriageIndex, slot, SALT_TRIM_PATTERN));
        RandomSource trimMaterialRng = RandomSource.create(
            mix(localPos, worldSeed, carriageIndex, slot, SALT_TRIM_MATERIAL));
        ArmorAppearanceRoller.maybeApplyTrim(
            stack, trimChanceRng, trimPatternRng, trimMaterialRng, registries);

        return stack;
    }

    /**
     * Apply the per-level effect to an otherwise-effectless
     * ("Uncraftable") tipped arrow. No-op for any other item, and never
     * overwrites an arrow that already carries a potion.
     *
     * <p><b>Determinism exception:</b> unlike every other roll in this class,
     * the potion is keyed on {@code (worldSeed, level)} ONLY — deliberately not
     * {@code localPos}/{@code slot}. That is exactly what makes every
     * uncraftable arrow within the same 50-carriage block resolve to the same
     * effect. The {@code level} also selects an escalating power tier
     * ({@link #ARROW_EFFECT_TIERS}) so arrows grow nastier deeper into the run.</p>
     */
    static void applyEpochArrowEffect(ItemStack stack, Item item, long worldSeed,
                                      int carriageIndex, HolderLookup.Provider registries) {
        if (item != Items.TIPPED_ARROW) return;
        PotionContents existing = stack.get(DataComponents.POTION_CONTENTS);
        if (existing != null && existing.potion().isPresent()) return; // already tipped — leave it

        int level = arrowEffectLevel(carriageIndex);
        int tier = arrowEffectTierIndex(level);
        List<Holder<Potion>> pool = resolvePotions(ARROW_EFFECT_TIERS.get(tier), registries);
        if (pool.isEmpty()) return;

        int idx = arrowPotionIndex(worldSeed, carriageIndex, pool.size());
        Holder<Potion> potion = pool.get(idx);
        stack.set(DataComponents.POTION_CONTENTS, new PotionContents(potion));

        if (DebugFlags.logLootRolls()) {
            LOGGER.info("[DT-arrow] level={} tier={} potion={} carriageIdx={}",
                level, tier,
                potion.unwrapKey().map(k -> k.location().toString()).orElse("?"),
                carriageIndex);
        }
    }

    /**
     * Bake a random vanilla potion from {@code tiers} in a drinkable / splash / lingering
     * bottle, for the {@code random_potion} / {@code random_good_potion} /
     * {@code random_bad_potion} placeholders.
     *
     * <p>With {@code scale} the TIER (the pool of allowed effects) escalates with travelled
     * distance; without it the pick is uniform across every tier's ids, so a chest near the
     * engine can hold a level-II potion. Either way the effect and the bottle form are each
     * independently random, keyed on the full {@code (localPos, worldSeed, carriageIndex,
     * slot)} so two random potions in the same 50-carriage band can differ, yet a fixed
     * chest/slot stays deterministic (re-opens identical).</p>
     *
     * <p>{@code includeLuck} off drops Potion of Luck and Luck II from the pick.</p>
     *
     * <p>{@code form} pins the bottle (drinkable / splash / lingering); {@link PotionForm#ANY}
     * rolls it per spawn.</p>
     *
     * <p>Returns {@link ItemStack#EMPTY} only when no potion resolves (a stripped or modded
     * potion registry), so the slot is skipped rather than filled with a blank bottle.</p>
     */
    static ItemStack bakeRandomPotion(List<List<ResourceLocation>> tiers, boolean scale, boolean includeLuck,
                                      PotionForm form,
                                      BlockPos localPos, long worldSeed, int carriageIndex,
                                      int slot, int count, HolderLookup.Provider registries) {
        int level = epochLevel(carriageIndex);
        int tier = scale ? epochTierIndex(level, tiers.size()) : -1;
        List<ResourceLocation> ids = luckFiltered(scale ? tiers.get(tier) : flattenTiers(tiers), includeLuck);
        List<Holder<Potion>> pool = resolvePotions(ids, registries);
        if (pool.isEmpty()) return ItemStack.EMPTY;

        int effIdx = potionEffectIndex(localPos, worldSeed, carriageIndex, slot, pool.size());
        Holder<Potion> potion = pool.get(effIdx);

        Item formItem = form.item() != null
            ? form.item()
            : potionFormItem(potionFormIndex(localPos, worldSeed, carriageIndex, slot));
        int maxStack = new ItemStack(formItem).getMaxStackSize();
        ItemStack result = new ItemStack(formItem, Math.max(1, Math.min(maxStack, count)));
        result.set(DataComponents.POTION_CONTENTS, new PotionContents(potion));

        if (DebugFlags.logLootRolls()) {
            LOGGER.info("[DT-potion] level={} tier={} potion={} form={} carriageIdx={} localPos={}",
                level, scale ? String.valueOf(tier) : "flat",
                potion.unwrapKey().map(k -> k.location().toString()).orElse("?"),
                net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(formItem),
                carriageIndex, localPos);
        }
        return result;
    }

    /**
     * Give an otherwise-effectless {@code minecraft:suspicious_stew} found in
     * loot a real {@link net.minecraft.world.item.component.SuspiciousStewEffects}
     * component. No-op for any other item, and never overwrites a stew that
     * already carries an effect. Unlike {@link #bakeRandomPotion} there's
     * no alternate item "form" to swap to, so this mutates {@code stack} in
     * place rather than returning a new one.
     *
     * <p>Unlike the arrow/potion epoch effects, this does <b>not</b> escalate
     * with travelled distance — vanilla suspicious stews don't scale with
     * anything, so every stew picks uniformly from the full {@link #STEW_EFFECTS}
     * pool, per-instance random (keyed on the full position) so a fixed
     * chest/slot stays deterministic across reloads.</p>
     */
    static void applyEpochStewEffect(ItemStack stack, Item item, BlockPos localPos,
                                     long worldSeed, int carriageIndex, int slot,
                                     HolderLookup.Provider registries) {
        if (item != Items.SUSPICIOUS_STEW) return;
        if (!isEffectlessStew(stack)) return; // leave real-effect stews alone

        List<Holder<MobEffect>> pool = resolveMobEffects(STEW_EFFECTS, registries);
        if (pool.isEmpty()) return;

        int idx = stewEffectIndex(localPos, worldSeed, carriageIndex, slot, pool.size());
        Holder<MobEffect> effect = pool.get(idx);
        stack.set(DataComponents.SUSPICIOUS_STEW_EFFECTS,
            new SuspiciousStewEffects(List.of(new SuspiciousStewEffects.Entry(effect, STEW_EFFECT_DURATION_TICKS))));

        if (DebugFlags.logLootRolls()) {
            LOGGER.info("[DT-stew] effect={} carriageIdx={}",
                effect.unwrapKey().map(k -> k.location().toString()).orElse("?"),
                carriageIndex);
        }
    }

    /**
     * True when {@code stack} carries no suspicious-stew effect — absent
     * component, or a component with an empty effect list. A stew with any
     * real effect returns false so it is never overwritten.
     */
    private static boolean isEffectlessStew(ItemStack stack) {
        SuspiciousStewEffects existing = stack.get(DataComponents.SUSPICIOUS_STEW_EFFECTS);
        return existing == null || existing.effects().isEmpty();
    }

    /** Map a {@link #potionFormIndex} result to its potion item (0/1/2 → drink/splash/lingering). */
    private static Item potionFormItem(int formIndex) {
        return switch (formIndex) {
            case 1 -> Items.SPLASH_POTION;
            case 2 -> Items.LINGERING_POTION;
            default -> Items.POTION;
        };
    }

    // ---- Shared epoch math (arrows + potions) -----------------------------

    /**
     * Progression level for an epoch roll = carriages travelled divided by the
     * epoch size. Symmetric for backward generation (negative indices).
     */
    static int epochLevel(int carriageIndex) {
        return Math.floorDiv(Math.abs(carriageIndex), EFFECT_EPOCH_CARRIAGES);
    }

    /** Map a level to a power tier in a {@code tierCount}-tier table, clamped to the top. */
    static int epochTierIndex(int level, int tierCount) {
        int tier = Math.max(0, level) / EFFECT_LEVELS_PER_TIER;
        return Math.min(tier, tierCount - 1);
    }

    /**
     * Deterministic, <b>band-locked</b> index into a tier's pool, keyed on
     * {@code (worldSeed, level, salt)} only — independent of {@code localPos}/
     * {@code slot} so every effectless item in the block resolves to the same
     * entry. Used by the arrow path ({@link #arrowPotionIndex}); potions instead
     * roll per-instance via {@link #potionEffectIndex}. The {@code salt} keeps
     * the roll independent of other epoch rolls.
     */
    static int epochPotionIndex(long worldSeed, int carriageIndex, int poolSize, long salt) {
        if (poolSize <= 1) return 0;
        int level = epochLevel(carriageIndex);
        long state = worldSeed
            ^ ((long) level * MIX_C)
            ^ salt;
        state = (state ^ (state >>> 30)) * 0xBF58476D1CE4E5B9L;
        state = (state ^ (state >>> 27)) * 0x94D049BB133111EBL;
        state = state ^ (state >>> 31);
        return (int) ((state & 0x7FFFFFFFFFFFFFFFL) % poolSize);
    }

    // ---- Arrow delegates (stable names for rollItemStack + ArrowEpochEffectTest)

    static int arrowEffectLevel(int carriageIndex) {
        return epochLevel(carriageIndex);
    }

    static int arrowEffectTierIndex(int level) {
        return epochTierIndex(level, ARROW_EFFECT_TIERS.size());
    }

    static int arrowPotionIndex(long worldSeed, int carriageIndex, int poolSize) {
        return epochPotionIndex(worldSeed, carriageIndex, poolSize, SALT_ARROW_EPOCH_POTION);
    }

    // ---- Potion seams (PotionEpochEffectTest) -----------------------------

    static int potionEffectTierIndex(int level) {
        return epochTierIndex(level, POTION_EFFECT_TIERS.size());
    }

    /**
     * Per-instance random index into the current tier's pool — keyed on the full
     * {@code (localPos, worldSeed, carriageIndex, slot)} so potions in the same
     * band vary, while a fixed chest/slot stays deterministic.
     */
    static int potionEffectIndex(BlockPos localPos, long worldSeed, int carriageIndex,
                                 int slot, int poolSize) {
        if (poolSize <= 1) return 0;
        long state = mix(localPos, worldSeed, carriageIndex, slot, SALT_POTION_EPOCH_EFFECT);
        return (int) ((state & 0x7FFFFFFFFFFFFFFFL) % poolSize);
    }

    /** Per-instance random bottle form: 0 = drinkable, 1 = splash, 2 = lingering. */
    static int potionFormIndex(BlockPos localPos, long worldSeed, int carriageIndex, int slot) {
        long state = mix(localPos, worldSeed, carriageIndex, slot, SALT_POTION_EPOCH_FORM);
        return (int) ((state & 0x7FFFFFFFFFFFFFFFL) % POTION_FORM_COUNT);
    }

    /**
     * Resolve potion ids to holders via the {@code registries} provider
     * (mirroring the enchantment branch), dropping any that don't resolve so a
     * stripped/modded registry degrades to a shorter pool rather than crashing.
     */
    private static List<Holder<Potion>> resolvePotions(List<ResourceLocation> ids,
                                                       HolderLookup.Provider registries) {
        Optional<HolderLookup.RegistryLookup<Potion>> lookup =
            registries.lookup(Registries.POTION);
        if (lookup.isEmpty()) return List.of();
        List<Holder<Potion>> out = new ArrayList<>(ids.size());
        for (ResourceLocation id : ids) {
            lookup.get().get(ResourceKey.create(Registries.POTION, id)).ifPresent(out::add);
        }
        return out;
    }

    // ---- Stew seams (StewEpochEffectTest) ---------------------------------

    /**
     * Per-instance random index into the full {@link #STEW_EFFECTS} pool —
     * keyed on the full {@code (localPos, worldSeed, carriageIndex, slot)} so
     * stews anywhere on the train vary, while a fixed chest/slot stays
     * deterministic across reloads.
     */
    static int stewEffectIndex(BlockPos localPos, long worldSeed, int carriageIndex,
                               int slot, int poolSize) {
        if (poolSize <= 1) return 0;
        long state = mix(localPos, worldSeed, carriageIndex, slot, SALT_STEW_EPOCH_EFFECT);
        return (int) ((state & 0x7FFFFFFFFFFFFFFFL) % poolSize);
    }

    /**
     * Resolve mob-effect ids to holders via the {@code registries} provider
     * (mirroring {@link #resolvePotions}), dropping any that don't resolve so a
     * stripped/modded registry degrades to a shorter pool rather than crashing.
     */
    private static List<Holder<MobEffect>> resolveMobEffects(List<ResourceLocation> ids,
                                                              HolderLookup.Provider registries) {
        Optional<HolderLookup.RegistryLookup<MobEffect>> lookup =
            registries.lookup(Registries.MOB_EFFECT);
        if (lookup.isEmpty()) return List.of();
        List<Holder<MobEffect>> out = new ArrayList<>(ids.size());
        for (ResourceLocation id : ids) {
            lookup.get().get(ResourceKey.create(Registries.MOB_EFFECT, id)).ifPresent(out::add);
        }
        return out;
    }

    /** A community player book (pending per-player resolution) or, with discovery off, a local book. */
    private static ItemStack rollPlayerBook(BlockPos localPos, long worldSeed, int carriageIndex, int slot) {
        if (SharedBookGate.canDiscover()) {
            // Always defer to per-player selection at hand-time. Bake a local placeholder so the slot
            // isn't wasted and mark it pending; when it first reaches a player's hand,
            // NarrativeBookEvents.onEquipmentChange resolves it through SharedBookSelector against THAT
            // player's read/served state (community-book selection is per-player, so it can't be
            // resolved world-wide at container-load like it was before).
            long pendingSeed = mix(localPos, worldSeed, carriageIndex, slot, SALT_RANDOM_BOOK);
            ItemStack local = RandomBookFactory.rollFromPool(pendingSeed).orElse(ItemStack.EMPTY);
            if (!local.isEmpty()) PlayerBookPendingTag.markPending(local);
            return local;
        }
        // Discovery disabled — a permanent, intended local book; nothing to
        // upgrade to, so it is not marked pending.
        long bookSeed = mix(localPos, worldSeed, carriageIndex, slot, SALT_RANDOM_BOOK);
        return RandomBookFactory.rollFromPool(bookSeed).orElse(ItemStack.EMPTY);
    }

    /** {@link #rollChance} in tenths of a percent, for odds like 12.5%. */
    static boolean rollPerMille(int perMille, BlockPos localPos, long worldSeed,
                                int carriageIndex, int slot, long salt) {
        if (perMille <= 0) return false;
        if (perMille >= 1000) return true;
        long state = mix(localPos, worldSeed, carriageIndex, slot, salt);
        long unsigned = state & 0x7FFFFFFFFFFFFFFFL;
        return (int) (unsigned % 1000L) < perMille;
    }

    /**
     * Roll {@code true} with probability {@code pct} %, deterministically seeded
     * by {@code (localPos, worldSeed, carriageIndex, slot, salt)}. {@code pct=0}
     * never fires; {@code pct>=100} always fires. Package-private so other
     * {@code editor} classes (e.g. {@link BlockLootDefaults}) can reuse the same
     * seeded-chance idiom instead of re-deriving it.
     */
    static boolean rollChance(int pct, BlockPos localPos, long worldSeed,
                              int carriageIndex, int slot, long salt) {
        if (pct <= 0) return false;
        if (pct >= 100) return true;
        long state = mix(localPos, worldSeed, carriageIndex, slot, salt);
        long unsigned = state & 0x7FFFFFFFFFFFFFFFL;
        return (int) (unsigned % 100L) < pct;
    }

    /**
     * Bake a Faulthurst stat book for this slot.
     *
     * <p>Simpler than {@link #bakeLeaderboardPlaceholder} in the one way that matters: nothing has to
     * be fetched, so this always produces a real, readable, signed book and never returns empty. The
     * seed fixes the note's opener here and for good; the closing remark is drawn by the same seed,
     * but from the pool the eventual subject's tone allows, so it settles at the first refresh.</p>
     *
     * <p>What a container cannot know is the READER, and the number is about them. So the book leaves
     * here with no stat line at all — an opener and a follow-up, which is a terse but honest scrap —
     * and {@code RunStatBookEvents} fills the number in the moment it reaches a hand, keeping it
     * current until the book is opened. See {@code RunStatBookTag}.</p>
     */
    private static ItemStack bakeStatBook(BlockPos localPos, long worldSeed,
                                          int carriageIndex, int slot) {
        return RunStatBookFactory.create(mix(localPos, worldSeed, carriageIndex, slot, SALT_STAT_BOOK));
    }

    /**
     * Flip for a {@code stats_book} slot: half a tall leaderboard board, half a Faulthurst note about
     * the finder's own run.
     *
     * <p>Deterministic on the same seed inputs as every other roll, so a chest at a given world seed
     * always holds the same kind — a player who reloads to re-roll a chest gets what they got.</p>
     *
     * <p><b>The stat note is the fallback, not a third outcome.</b> The leaderboard side can come back
     * empty (it needs a carrier book from the local random-book pool), and an empty slot is the one
     * result this entry must never produce: a loot table asked for a book here. The stat note needs
     * nothing fetched and nothing pooled, so it can always answer.</p>
     */
    private static ItemStack bakeStatsBook(BlockPos localPos, long worldSeed,
                                           int carriageIndex, int slot) {
        boolean board = rollDoubleChance(0.5, localPos, worldSeed, carriageIndex, slot, SALT_STATS_BOOK_KIND);
        if (board) {
            ItemStack leaderboard = bakeLeaderboardPlaceholder(localPos, worldSeed, carriageIndex, slot);
            if (!leaderboard.isEmpty()) {
                if (DebugFlags.logLootRolls()) {
                    LOGGER.info("[DT-stats] kind=leaderboard carriageIdx={} localPos={} slot={}",
                        carriageIndex, localPos, slot);
                }
                return leaderboard;
            }
        }
        if (DebugFlags.logLootRolls()) {
            // Worth distinguishing: "the flip said stat note" and "the flip said board and the local
            // pool could not carry one" look identical in a chest and are very different problems.
            LOGGER.info("[DT-stats] kind=stat carriageIdx={} localPos={} slot={} flip={}",
                carriageIndex, localPos, slot, board ? "board-unavailable" : "stat");
        }
        return bakeStatBook(localPos, worldSeed, carriageIndex, slot);
    }

    /**
     * Bake the stand-in for a leaderboard book: an ordinary local random book carrying the pending
     * marker and the roll seed.
     *
     * <p>It cannot be the real thing yet for two reasons — the board may not have been fetched (the
     * pool only asks for one once a book exists, which is what this call signals), and the closing
     * line is the READER's rank, which a container has no way of knowing. So the slot holds a real,
     * readable book either way, and {@code NarrativeBookEvents} upgrades it at the first hand.</p>
     *
     * <p>Returns empty only when the local random-book pool itself is empty, which leaves the caller
     * to fall through rather than drop a useless placeholder into the world.</p>
     */
    private static ItemStack bakeLeaderboardPlaceholder(BlockPos localPos, long worldSeed,
                                                        int carriageIndex, int slot) {
        long seed = mix(localPos, worldSeed, carriageIndex, slot, SALT_LEADERBOARD_BOOK);
        ItemStack local = RandomBookFactory.rollFromPool(seed).orElse(ItemStack.EMPTY);
        if (local.isEmpty()) return ItemStack.EMPTY;
        LeaderboardBookPendingTag.markPending(local, seed);
        LeaderboardPool.noteWanted(); // demand signal — nothing is fetched until a book actually exists
        return local;
    }

    /**
     * Deterministic coin-flip against a {@code [0,1]} double probability (unlike {@link #rollChance},
     * which takes an int percentage) — used for the shared-book substitution chance so the config's
     * fractional {@code sharedBookLootChance} isn't quantised to whole percents. Same seed inputs →
     * same outcome, so a chest at a given world seed always makes the same shared-vs-local choice.
     */
    private static boolean rollSharedBookChance(double chance, BlockPos localPos, long worldSeed,
                                                int carriageIndex, int slot) {
        return rollDoubleChance(chance, localPos, worldSeed, carriageIndex, slot, SALT_SHARED_BOOK_CHANCE);
    }

    /** Generalised fractional-probability variant of {@link #rollChance} — salt-parameterised. */
    static boolean rollDoubleChance(double chance, BlockPos localPos, long worldSeed,
                                    int carriageIndex, int slot, long salt) {
        if (chance <= 0.0) return false;
        if (chance >= 1.0) return true;
        long state = mix(localPos, worldSeed, carriageIndex, slot, salt);
        // Map the 63-bit magnitude to [0,1): scale by 2^-63. (The previous
        // `/ (double) (1L << 63)` divided by Long.MIN_VALUE — a NEGATIVE 2^63 —
        // making the roll always negative and the check always true, so the
        // shared-book substitution fired on every eligible roll regardless of
        // the configured chance.)
        double roll = (state & 0x7FFFFFFFFFFFFFFFL) * 0x1p-63;
        return roll < chance;
    }

    /**
     * The effective shared-community-book loot chance for the current world. Two independent factors
     * combine:
     * <ol>
     *   <li><b>Variant-read scaling</b> — the chance is scaled by the fraction of hardcoded random-book
     *       VARIANTS the world has ever read: 0% at none read, rising to the (tapered) max once every
     *       variant is read, so community books surface only as the hand-authored pool is exhausted (a
     *       book with many variants contributes proportionally more to the denominator).</li>
     *   <li><b>Max taper</b> — the MAX itself ({@link DungeonTrainConfig#getSharedBookLootMaxChance()})
     *       tapers down from its configured value toward the community pool's <em>fair share</em>
     *       {@code P/(P+V)} as the world reads more community books, so late-game loot settles at an
     *       even distribution across all books instead of staying community-heavy. See
     *       {@link #taperedMaxChance}.</li>
     * </ol>
     * Reads the world's monotonic ever-read counts via the running server's overworld (loot rolls have
     * no {@code Level} in scope). Returns 0 (→ purely local pool) when there is no server/world yet or
     * the random-book registry is empty.
     */
    private static double sharedBookLootChanceForWorld() {
        double max = DungeonTrainConfig.getSharedBookLootMaxChance();
        if (max <= 0.0) return 0.0;
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        if (server == null) return 0.0;
        int variantTotal = RandomBookRegistry.totalVariantCount();
        if (variantTotal <= 0) return 0.0;
        NarrativeProgressData data = NarrativeProgressData.get(server.overworld());
        int variantsRead = data.distinctRandomBookVariantsEverRead();
        // Community pool figures (P, Pr) come from the relay-backed SharedBookPool; approvedTotal()==0
        // means "unknown" (relay offline / too old / empty) and taperedMaxChance keeps the flat max.
        double effectiveMax = taperedMaxChance(max, SharedBookPool.approvedTotal(),
                variantTotal, data.distinctSharedBooksEverRead());
        double variantFraction = Math.min(1.0, (double) variantsRead / (double) variantTotal);
        return effectiveMax * variantFraction;
    }

    /**
     * The shared-book loot MAX chance after tapering from the configured {@code max} down toward the
     * community pool's fair share as the world reads more community books. With {@code P} approved
     * community books, {@code V} hand-authored variants and {@code communityRead} community books read:
     *
     * <pre>
     *   E    = P / (P + V)                        // even-distribution floor (fair share)
     *   f    = min(1, communityRead / P)           // fraction of the community pool read
     *   Meff = clamp(max - (max - E) * f, 0, max)  // taper max -&gt; E, never above max
     * </pre>
     *
     * Returns {@code max} unchanged when {@code communityTotal <= 0} — the "unknown / empty pool" case
     * (relay offline, too old to report a total, or genuinely no approved books) — preserving today's
     * flat-max behaviour. A pool large enough that {@code E >= max} simply holds at {@code max} (the
     * clamp prevents tapering upward). Package-private and server-free so it is unit-testable.
     */
    static double taperedMaxChance(double max, int communityTotal, int variantTotal, int communityRead) {
        if (max <= 0.0) return 0.0;
        if (communityTotal <= 0) return max; // unknown / empty community pool → no taper
        long denom = (long) communityTotal + (long) Math.max(0, variantTotal);
        double even = denom <= 0L ? 0.0 : (double) communityTotal / (double) denom;
        double readFraction = Math.min(1.0, Math.max(0.0, (double) communityRead / (double) communityTotal));
        double tapered = max - (max - even) * readFraction;
        return Math.max(0.0, Math.min(max, tapered));
    }

    /** Uniform integer in {@code [0, max]} (inclusive), deterministically seeded. */
    private static int rollUniformInt(int max, BlockPos localPos, long worldSeed,
                                      int carriageIndex, int slot, long salt) {
        if (max <= 0) return 0;
        long state = mix(localPos, worldSeed, carriageIndex, slot, salt);
        long unsigned = state & 0x7FFFFFFFFFFFFFFFL;
        return (int) (unsigned % (long)(max + 1));
    }

    /** Splittable-mix of the deterministic-roll inputs. Package-private for {@link TrappedChestRoll}. */
    static long mix(BlockPos localPos, long worldSeed, int carriageIndex, int slot, long salt) {
        long state = worldSeed
            ^ ((long) localPos.getX() * MIX_X)
            ^ ((long) localPos.getY() * MIX_Y)
            ^ ((long) localPos.getZ() * MIX_Z)
            ^ ((long) carriageIndex * MIX_C)
            ^ ((long) slot * MIX_S)
            ^ salt;
        state = (state ^ (state >>> 30)) * 0xBF58476D1CE4E5B9L;
        state = (state ^ (state >>> 27)) * 0x94D049BB133111EBL;
        state = state ^ (state >>> 31);
        return state;
    }

    @Nullable
    private static BlockEntityType<?> beTypeFor(BlockState state) {
        try {
            return state.getBlock() instanceof net.minecraft.world.level.block.EntityBlock eb
                ? probeType(eb, state)
                : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static BlockEntityType<?> probeType(net.minecraft.world.level.block.EntityBlock eb, BlockState state) {
        BlockEntity be = eb.newBlockEntity(BlockPos.ZERO, state);
        return be == null ? null : be.getType();
    }

    /** Package-private so {@link LuckyBonusRoller} can draw its bonus candidates with the same mixer. */
    @Nullable
    static ContainerContentsEntry pickEntry(ContainerContentsPool pool, int totalWeight,
                                                    BlockPos localPos, long worldSeed, int carriageIndex,
                                                    int slot) {
        long mixed = worldSeed
            ^ ((long) localPos.getX() * MIX_X)
            ^ ((long) localPos.getY() * MIX_Y)
            ^ ((long) localPos.getZ() * MIX_Z)
            ^ ((long) carriageIndex * MIX_C)
            ^ ((long) slot * MIX_S);
        // Splittable-mix
        mixed = (mixed ^ (mixed >>> 30)) * 0xBF58476D1CE4E5B9L;
        mixed = (mixed ^ (mixed >>> 27)) * 0x94D049BB133111EBL;
        mixed = mixed ^ (mixed >>> 31);
        long unsigned = mixed & 0x7FFFFFFFFFFFFFFFL;
        int target = (int) (unsigned % totalWeight);
        for (ContainerContentsEntry e : pool.entries()) {
            target -= e.weight();
            if (target < 0) return e;
        }
        return pool.entries().get(pool.entries().size() - 1);
    }

    /**
     * Fill {@code box} with a roll of loot prefab {@code prefabId}, the way a chest of that prefab fills:
     * {@code [fillMin, fillMax]} of the 27 slots, each rolled item in the slot it rolled into. Seeded from the
     * outer roll's frame and {@code slot}, so the same box always packs the same, and two boxes differ.
     * One level deep only: the prefab's own shulker entries come out empty, so a prefab naming itself (or
     * two naming each other) cannot loop. A prefab that is missing or empty leaves the box empty.
     */
    static void packShulker(ItemStack box, String prefabId, BlockPos localPos, long worldSeed,
                            int carriageIndex, int diffIndex, int slot, HolderLookup.Provider registries) {
        Optional<ContainerContentsPool> found = contentsLookup.apply(prefabId);
        if (found.isEmpty() || found.get().isEmpty()) {
            LOGGER.warn("[DungeonTrain] Shulker loot entry names loot prefab '{}', which {} — the box spawns empty",
                prefabId, found.isEmpty() ? "does not exist" : "has no entries");
            return;
        }
        ContainerContentsPool pool = withoutContents(found.get());
        int totalWeight = pool.totalWeight();
        if (totalWeight <= 0) return;
        long seed = mix(localPos, worldSeed, carriageIndex, slot, SALT_SHULKER_CONTENTS);
        int effectiveMax = pool.fillMax() == ContainerContentsPool.FILL_ALL
            ? SHULKER_SLOTS : Math.min(pool.fillMax(), SHULKER_SLOTS);
        int effectiveMin = Math.max(0, Math.min(pool.fillMin(), effectiveMax));
        int k = rollKCount(effectiveMin, effectiveMax, localPos, seed, carriageIndex);
        List<ItemStack> items = new ArrayList<>(SHULKER_SLOTS);
        for (int i = 0; i < SHULKER_SLOTS; i++) items.add(ItemStack.EMPTY);
        for (int s : resolveSlotSubset(SHULKER_SLOTS, k, localPos, seed, carriageIndex)) {
            ContainerContentsEntry e = pickEntry(pool, totalWeight, localPos, seed, carriageIndex, s);
            if (e == null || e.isAir()) continue;
            int count = rollItemCount(e.minCount(), e.count(), localPos, seed, carriageIndex, s);
            items.set(s, rollItemStack(e, count, localPos, seed, carriageIndex, diffIndex, s, registries));
        }
        box.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(items));
    }

    /** {@code pool} with every entry's {@code contents} dropped: what an inner roll rolls from. */
    static ContainerContentsPool withoutContents(ContainerContentsPool pool) {
        List<ContainerContentsEntry> out = new ArrayList<>(pool.size());
        for (ContainerContentsEntry e : pool.entries()) out.add(e.contents() == null ? e : e.withContents(null));
        return new ContainerContentsPool(out, pool.fillMin(), pool.fillMax(), pool.vaultKey(), pool.best());
    }

    /** Swap where {@code contents} prefab ids resolve; tests only. Returns the lookup it replaced. */
    static Function<String, Optional<ContainerContentsPool>> setContentsLookup(
            Function<String, Optional<ContainerContentsPool>> lookup) {
        Function<String, Optional<ContainerContentsPool>> previous = contentsLookup;
        contentsLookup = lookup;
        return previous;
    }

    /**
     * True if a fresh {@link BlockEntity} created from {@code state} is a
     * {@link Container}. Used by the menu controller to reject "look at a
     * non-container" toggle attempts up front.
     */
    public static boolean isContainerState(BlockState state) {
        return containerSlotsFor(state) > 0;
    }

    /** Lookup helper for a placed-world Item id, returns null if not registered. */
    @Nullable
    public static Item resolveItem(net.minecraft.resources.ResourceLocation id) {
        return net.minecraft.core.registries.BuiltInRegistries.ITEM.get(id);
    }
}
