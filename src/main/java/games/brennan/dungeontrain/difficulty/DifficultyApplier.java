package games.brennan.dungeontrain.difficulty;

import com.mojang.logging.LogUtils;
import games.brennan.adventureitemnames.api.NameComposer;
import games.brennan.adventureitemstats.api.StatsModifier;
import games.brennan.dungeontrain.combat.MobDigGoal;
import games.brennan.dungeontrain.combat.MobTrickGoals;
import games.brennan.dungeontrain.debug.DebugFlags;
import games.brennan.dungeontrain.registry.ModMobEffects;
import games.brennan.playermob.entity.PlayerMobEntity;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.HolderSet;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.EnchantmentTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.AgeableMob;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import net.minecraft.world.entity.boss.wither.WitherBoss;
import net.minecraft.world.entity.monster.AbstractIllager;
import net.minecraft.world.entity.monster.AbstractSkeleton;
import net.minecraft.world.entity.monster.Creeper;
import net.minecraft.world.entity.monster.Ghast;
import net.minecraft.world.entity.monster.MagmaCube;
import net.minecraft.world.entity.monster.Phantom;
import net.minecraft.world.entity.monster.Slime;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.entity.monster.piglin.AbstractPiglin;
import net.minecraft.world.entity.monster.piglin.Piglin;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ProjectileWeaponItem;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import org.slf4j.Logger;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;

/**
 * Applies a {@link DifficultyTier}'s armor / weapon / effects / enchantments to
 * a freshly-spawned DT carriage mob. Pure logic — no event wiring, no NBT
 * reading; the caller has already fished {@code pIdx} out of the entity's
 * persistent data and decided the mob should be touched.
 *
 * <p>Idempotency is enforced by the caller via a sticky marker tag
 * ({@link #APPLIED_TAG}); this class assumes it's called exactly once per
 * eligible mob.</p>
 *
 * <p>Pre-existing equipment is respected — if a variant's NBT already set, say,
 * a netherite chestplate, we don't overwrite it. Empty slots only.</p>
 */
public final class DifficultyApplier {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** Sticky marker tag — present on a mob once we've rolled difficulty for it. */
    public static final String APPLIED_TAG = "dungeontrain_difficulty_applied";

    /** Tag on a mob whose gear rolled lucky ({@link LuckyGear}) — find them with {@code @e[tag=...]}. */
    public static final String LUCKY_TAG = "dungeontrain_lucky_gear";

    /** Persistent-data key holding a tool mob's {@link ToolTiers#breakTier break tier}; absent = no digging. */
    public static final String DIG_TIER_KEY = "dungeontrain_dig_tier";

    /** Drop chance for difficulty-applied gear — matches vanilla zombie/skeleton ~0.085. */
    private static final float DIFFICULTY_DROP_CHANCE = 0.05f;

    /**
     * How the per-tier AIS primary-stat bonus ({@link ItemStatLevelScaling}) scales an
     * applied equipment piece — attack damage on weapons, armor on armor.
     */
    public enum StatScaling {
        /** No per-tier stat bonus — plain AIS roll. The baseline for ungeared vanilla parity. */
        NONE,
        /** Scale off the full difficulty tier (strong from tier 1). PlayerMobs use this. */
        FULL,
        /**
         * Scale off the post-material-cap tier
         * ({@code max(0, tier - }{@link ProceduralTiers#MATERIAL_CAP_LEVEL}{@code )}) — the
         * bonus is 0 until gear material ceilings at netherite (level 58, {@link ProceduralTiers#MATERIAL_CAP_LEVEL}), then climbs so
         * hostile gear keeps getting stronger past the plateau. Regular carriage hostiles
         * use this; tiers ≤ 50 stay identical to a plain AIS roll.
         */
        PAST_MATERIAL_CAP
    }

    private DifficultyApplier() {}

    /**
     * Returns true when this mob type renders / interacts with armor slots
     * meaningfully. Bosses and blob-shape mobs are excluded — armor on a slime
     * is invisible and a netherite ghast is just silly. Potion effects still
     * apply to all of them.
     */
    public static boolean supportsArmor(Mob mob) {
        return !(mob instanceof Slime
                || mob instanceof MagmaCube
                || mob instanceof Ghast
                || mob instanceof Phantom
                || mob instanceof EnderDragon
                || mob instanceof WitherBoss);
    }

    /**
     * Roll and apply the difficulty tier for {@code carriageIndex} onto
     * {@code mob}, including potion effects. Tags the mob with
     * {@link #APPLIED_TAG} on completion.
     *
     * @return true if any modification was made, false if no-op (registry empty,
     *         tier returned null, etc.)
     */
    public static boolean apply(Mob mob, int carriageIndex, RandomSource rng) {
        return apply(mob, carriageIndex, rng, true);
    }

    /**
     * As {@link #apply(Mob, int, RandomSource)}, but {@code applyEffects} gates
     * the potion-effect pass — pass {@code false} to roll only equipment
     * (armor + weapon + enchants). Applies no per-tier stat bonus
     * ({@link StatScaling#NONE}); callers that want scaled item stats use the
     * {@link #apply(Mob, int, RandomSource, boolean, StatScaling)} overload.
     *
     * @return true if any modification was made, false if no-op (registry empty,
     *         tier returned null, etc.)
     */
    public static boolean apply(Mob mob, int carriageIndex, RandomSource rng, boolean applyEffects) {
        return apply(mob, carriageIndex, rng, applyEffects, StatScaling.NONE);
    }

    /**
     * As {@link #apply(Mob, int, RandomSource, boolean)}, but {@code statScaling}
     * opts into difficulty-scaled item stats: each rolled equipment piece additionally
     * gets a flat {@link ItemStatLevelScaling#primaryStatBonus primary-stat bonus}
     * sized per {@link StatScaling}. {@link StatScaling#FULL} scales off the current
     * tier (PlayerMobs); {@link StatScaling#PAST_MATERIAL_CAP} scales off the
     * post-netherite-cap tier so regular carriage hostiles keep gaining gear strength
     * past level 58 while tiers ≤ 58 stay a plain AIS roll; {@link StatScaling#NONE}
     * adds no bonus.
     *
     * @return true if any modification was made, false if no-op (registry empty,
     *         tier returned null, etc.)
     */
    public static boolean apply(Mob mob, int carriageIndex, RandomSource rng,
                                boolean applyEffects, StatScaling statScaling) {
        // carriageIndex here is always live player progress (maxTravelledCarriageIndex),
        // which already folds in the difficulty travelled-offset at its source — so a
        // plain tierForTravelled here picks up an admin offset without double-applying.
        return applyAtLevel(mob, DifficultyProgression.tierForTravelled(carriageIndex), rng, applyEffects, statScaling);
    }

    /**
     * As {@link #apply(Mob, int, RandomSource, boolean, StatScaling)} at difficulty level {@code tierIndex} instead
     * of a distance travelled, for a mob that keeps its own level (a room's extra hostile).
     */
    public static boolean applyAtLevel(Mob mob, int tierIndex, RandomSource rng,
                                       boolean applyEffects, StatScaling statScaling) {
        // Tier 0 = vanilla baseline; no equipment, effects, or enchantments.
        // Real progression starts at tier 1 once the player has actually
        // travelled `carriagesPerTier` carriages while boarded.
        DifficultyTier tier = ProceduralTiers.tierFor(tierIndex);
        if (tier == null) return false;

        // The tier feeding the per-tier AIS stat bonus: 0 = none (baseline), full tier
        // (PlayerMobs), or the post-material-cap tier (regular hostiles keep scaling
        // past the netherite plateau — 0 at/below level 58, then climbing).
        int statScalingTier = statScalingTier(statScaling, tierIndex);

        int heldBowStatTier = ItemStatLevelScaling.heldBowTier(statScaling != StatScaling.NONE, tierIndex);

        // Effects roll first: how many land at their stage's top level decides whether this mob is
        // one of the lucky few whose gear rolls near chest quality (LuckyGear). Creepers convert
        // their active effects into a lingering AreaEffectCloud on explosion (vanilla
        // Creeper#explodeCreeper), so they never get difficulty effects — and so are never lucky.
        // The effect curve is read later for mobs that first spawn further down the train (and for
        // babies), so they are not buffed the moment they appear.
        boolean lucky = false;
        if (applyEffects && !(mob instanceof Creeper)) {
            int effectLevel = tierIndex - MobEffectOffsets.offsetFor(mob);
            // Picked first: a builder's Speed is held to the lowest a mob gets at its level.
            boolean builder = canPlaceBlocks(mob) && BlockPlacers.roll(mob, tierIndex, rng);
            int maxCount = rollEffectsAt(mob, effectLevel, tier.name(), rng, builder);
            lucky = rng.nextDouble() < LuckyGear.luckyChance(effectLevel, maxCount);
            if (lucky) mob.addTag(LUCKY_TAG);
            if (lucky && DebugFlags.logLootRolls()) {
                LOGGER.info("[DungeonTrain] Lucky gear: uuid={} type={} tier={} effectLevel={} maxEffects={}",
                        mob.getUUID(), mob.getType().getDescriptionId(), tierIndex, effectLevel, maxCount);
            }
        }

        boolean armorOk = supportsArmor(mob);
        ServerLevel serverLevel = mob.level() instanceof ServerLevel sl ? sl : null;
        HolderLookup.Provider registries = serverLevel != null ? serverLevel.registryAccess() : null;

        if (armorOk) {
            List<EquipmentSlot> emptySlots = emptySlots(mob);
            applyArmor(mob, armorLevel(tierIndex, mob.isBaby()), statScaling, registries, rng, lucky);
            applyWeaponSlot(mob, SpearUsers.weaponsFor(mob, tier.weapon().mainhand(), tierIndex), tier.weapon().chance(), tier.enchant(), registries, rng, statScalingTier, heldBowStatTier, tierIndex, lucky);
            // Before the tool: nearly every deep mob gets one, and with a weapon in the main hand it takes the off-hand.
            if (applyEffects && canTrap(mob)) {
                WebTrappers.roll(mob, tierIndex, rng, DIFFICULTY_DROP_CHANCE);
                PearlThrowers.roll(mob, tierIndex, rng);
            }
            applyToolSlot(mob, tier.enchant(), registries, rng, statScalingTier, tierIndex, lucky);
            MobTrickGoals.attach(mob);
            // Only the pieces rolled above: an echo's own gear keeps the wear its player died with.
            if (mob instanceof PlayerMobEntity) {
                emptySlots.forEach(slot -> GearWear.applyRandom(mob.getItemBySlot(slot), rng));
            }
        }

        mob.addTag(APPLIED_TAG);
        return true;
    }

    private static List<EquipmentSlot> emptySlots(Mob mob) {
        return Arrays.stream(EquipmentSlot.values())
                .filter(slot -> mob.getItemBySlot(slot).isEmpty())
                .toList();
    }

    private static int statScalingTier(StatScaling statScaling, int level) {
        return switch (statScaling) {
            case NONE -> 0;
            case FULL -> level;
            case PAST_MATERIAL_CAP -> ItemStatLevelScaling.pastCapTier(level, ProceduralTiers.MATERIAL_CAP_LEVEL);
        };
    }

    /** Level a mob's armor is rolled at: a baby's runs {@link MobEffectOffsets#BABY_OFFSET} levels behind. */
    static int armorLevel(int level, boolean baby) {
        return baby ? level - MobEffectOffsets.BABY_OFFSET : level;
    }

    /** The four armor slots, rolled at {@code armorLevel}; nothing at or below level 0. */
    private static void applyArmor(Mob mob, int armorLevel, StatScaling statScaling, HolderLookup.Provider registries,
                                   RandomSource rng, boolean lucky) {
        DifficultyTier tier = ProceduralTiers.tierFor(armorLevel);
        if (tier == null) return;
        int statTier = statScalingTier(statScaling, armorLevel);
        DifficultyTier.ArmorSet armor = tier.armor();
        applyArmorSlot(mob, EquipmentSlot.HEAD, armor.helmet(), armor.slotChance(), tier.enchant(), registries, rng, statTier, armorLevel, lucky);
        applyArmorSlot(mob, EquipmentSlot.CHEST, armor.chestplate(), armor.slotChance(), tier.enchant(), registries, rng, statTier, armorLevel, lucky);
        applyArmorSlot(mob, EquipmentSlot.LEGS, armor.leggings(), armor.slotChance(), tier.enchant(), registries, rng, statTier, armorLevel, lucky);
        applyArmorSlot(mob, EquipmentSlot.FEET, armor.boots(), armor.slotChance(), tier.enchant(), registries, rng, statTier, armorLevel, lucky);
    }

    /**
     * The armor pass alone, at difficulty level {@code level}: the empty slots roll as on a carriage hostile
     * of that level, with no weapon, tool or potion effects. For a spawner that hands out its own effects
     * (late vexes). Tags the mob with {@link #APPLIED_TAG}.
     *
     * @return false at or below level 0, or for a mob that wears no armor — nothing applied
     */
    public static boolean applyArmorAtLevel(Mob mob, int level, StatScaling statScaling, RandomSource rng) {
        if (level <= 0 || !supportsArmor(mob)) return false;
        applyArmor(mob, armorLevel(level, mob.isBaby()), statScaling, mob.registryAccess(), rng, false);
        mob.addTag(APPLIED_TAG);
        return true;
    }

    /**
     * The potion-effect pass alone — no armor, weapon or tool — for a hostile DT spawns outside the
     * carriage placer (a creaking heart's Creaking). Same tier, offset and chance rolls as
     * {@link #apply}; tags the mob with {@link #APPLIED_TAG}.
     *
     * @return false when the travelled progress is still tier 0 (vanilla baseline) — nothing applied
     */
    public static boolean applyEffects(Mob mob, int carriageIndex, RandomSource rng) {
        int tierIndex = DifficultyProgression.tierForTravelled(carriageIndex);
        DifficultyTier tier = ProceduralTiers.tierFor(tierIndex);
        if (tier == null) return false;
        rollEffects(mob, tierIndex, tier.name(), rng);
        mob.addTag(APPLIED_TAG);
        return true;
    }

    /**
     * The potion-effect pass at an effect level the caller has already worked out, off the same curve and
     * chance rolls as every other mob ({@link ProceduralTiers#effectsFor}), with no {@link MobEffectOffsets}
     * shift. For a spawner whose mobs keep their own clock (late phantoms count from the point their spawn
     * rate tops out). Tags the mob with {@link #APPLIED_TAG}.
     *
     * @return false at or below level 0 — nothing applied
     */
    public static boolean applyEffectsAtLevel(Mob mob, int effectLevel, RandomSource rng) {
        if (effectLevel <= 0) return false;
        rollEffectsAt(mob, effectLevel, "effect level " + effectLevel, rng, false);
        mob.addTag(APPLIED_TAG);
        return true;
    }

    private static void rollEffects(Mob mob, int tierIndex, String tierName, RandomSource rng) {
        rollEffectsAt(mob, tierIndex - MobEffectOffsets.offsetFor(mob), tierName, rng, false);
    }

    /**
     * Rolls and applies the effects at {@code effectLevel}; returns how many landed at their stage's top level.
     * {@code slowest} holds Speed to the lowest a mob gets at that level.
     */
    private static int rollEffectsAt(Mob mob, int effectLevel, String tierName, RandomSource rng, boolean slowest) {
        int atCap = 0;
        for (DifficultyTier.EffectSpec spec : ProceduralTiers.effectsFor(effectLevel)) {
            if (rng.nextDouble() >= chanceFor(mob, spec)) continue;
            Holder<MobEffect> holder = lookupEffect(spec.id());
            if (holder == null) {
                LOGGER.warn("[DungeonTrain] Difficulty: unknown mob effect '{}' in tier '{}' — skipping",
                        spec.id(), tierName);
                continue;
            }
            // -1 is the vanilla infinite sentinel (MobEffectInstance.INFINITE_DURATION);
            // a huge finite duration would render as an absurd hour count in Jade.
            int duration = spec.durationTicks() < 0
                    ? MobEffectInstance.INFINITE_DURATION
                    : spec.durationTicks();
            int amplifier = rollAmplifier(spec.minAmplifier(), spec.amplifier(), rng);
            if (LuckyGear.isAtCap(amplifier, spec)) atCap++;
            // After the count, so being a builder never costs a mob its luck.
            if (slowest && holder.is(MobEffects.MOVEMENT_SPEED)) amplifier = Math.min(spec.minAmplifier(), amplifier);
            mob.addEffect(usableBy(mob, new MobEffectInstance(holder, duration, amplifier, false, true)));
        }
        return atCap;
    }

    /** {@code spec}'s chance on this mob: Resistance, which rolls first, makes Regeneration less likely. */
    private static double chanceFor(Mob mob, DifficultyTier.EffectSpec spec) {
        if (!ProceduralTiers.REGENERATION.equals(spec.id())) return spec.chance();
        MobEffectInstance resistance = mob.getEffect(MobEffects.DAMAGE_RESISTANCE);
        int resistanceLevel = resistance == null ? 0 : resistance.getAmplifier() + 1;
        return ProceduralTiers.regenerationChance(spec.chance(), resistanceLevel);
    }

    /**
     * Undead refuse Regeneration, so they get Degeneration, which heals them at the same pace, at the
     * same level and duration.
     */
    private static MobEffectInstance usableBy(Mob mob, MobEffectInstance rolled) {
        if (!rolled.is(MobEffects.REGENERATION) || !mob.isInvertedHealAndHarm() || mob.canBeAffected(rolled)) {
            return rolled;
        }
        return new MobEffectInstance(ModMobEffects.DEGENERATION, rolled.getDuration(), rolled.getAmplifier(), false, true);
    }

    /**
     * Amplifier actually applied for an effect whose stage range is {@code [min, cap]}: uniform
     * over it, so later stages spread their buffs downward (Speed IV stage = Speed I-IV) and never
     * above the cap. A floor above the cap clamps to the cap. A single-value range (including a
     * cap of 0) draws nothing from {@code rng}, so early-stage rolls are unchanged.
     */
    static int rollAmplifier(int min, int cap, RandomSource rng) {
        int max = Math.max(0, cap);
        int lo = Math.max(0, Math.min(min, max));
        return lo == max ? max : lo + rng.nextInt(max - lo + 1);
    }

    private static void applyArmorSlot(Mob mob, EquipmentSlot slot,
                                       List<DifficultyTier.WeightedItem> pool,
                                       double slotChance,
                                       DifficultyTier.EnchantSpec enchant,
                                       HolderLookup.Provider registries,
                                       RandomSource rng,
                                       int statScalingTier,
                                       int tierIndex,
                                       boolean lucky) {
        if (pool.isEmpty() || slotChance <= 0.0) return;
        if (!mob.getItemBySlot(slot).isEmpty()) return;
        if (rng.nextDouble() >= slotChance) return;

        ItemStack stack = rollEquipment(pool, enchant, registries, rng, statScalingTier, tierIndex, lucky);
        if (stack == null) return;
        mob.setItemSlot(slot, stack);
        mob.setDropChance(slot, dropChance(lucky));
    }

    /**
     * Mainhand weapon roll, ranged-aware. Mirrors {@link #applyArmorSlot} for an
     * <em>empty</em> mainhand (weighted-pick the tier weapon, enchant, name, drop
     * chance). When the mob already holds a <em>ranged</em> weapon — a bow or
     * crossbow from its vanilla default equipment ({@code finalizeSpawn}) — the
     * weapon is kept, enchanted with the tier enchant and rolled for AIS Ranged Damage,
     * so higher tiers scale a skeleton's bow / pillager's crossbow instead of swapping
     * it for a melee weapon (which would strip the mob of its ranged attack). Any other
     * pre-existing mainhand (melee default, author-baked) is left untouched — the
     * same "empty slots only" contract the armor slots honour.
     */
    private static void applyWeaponSlot(Mob mob,
                                        List<DifficultyTier.WeightedItem> pool,
                                        double chance,
                                        DifficultyTier.EnchantSpec enchant,
                                        HolderLookup.Provider registries,
                                        RandomSource rng,
                                        int statScalingTier,
                                        int heldBowStatTier,
                                        int tierIndex,
                                        boolean lucky) {
        ItemStack current = mob.getItemBySlot(EquipmentSlot.MAINHAND);
        if (!current.isEmpty()) {
            if (isRangedWeapon(current)) {
                maybeEnchant(current, enchant, registries, rng, tierIndex);
                rollHeldBow(current, rng, heldBowStatTier, tierIndex, lucky);
                mob.setItemSlot(EquipmentSlot.MAINHAND, current);
                // A normal held bow keeps its vanilla drop chance; a lucky one drops like lucky gear.
                if (lucky) mob.setDropChance(EquipmentSlot.MAINHAND, LuckyGear.LUCKY_DROP_CHANCE);
            }
            return;
        }
        if (pool.isEmpty() || chance <= 0.0) return;
        if (rng.nextDouble() >= chance) return;

        ItemStack stack = rollEquipment(pool, enchant, registries, rng, statScalingTier, tierIndex, lucky);
        if (stack == null) return;
        mob.setItemSlot(EquipmentSlot.MAINHAND, stack);
        mob.setDropChance(EquipmentSlot.MAINHAND, dropChance(lucky));
    }

    /** AIS stats for a bow from default equipment. A bow already carrying its own stats (author-baked) keeps them. */
    private static void rollHeldBow(ItemStack bow, RandomSource rng, int heldBowStatTier,
                                    int tierIndex, boolean lucky) {
        if (bow.getComponentsPatch().get(DataComponents.ATTRIBUTE_MODIFIERS) != null) return;
        LuckyGear.applyStats(bow, rng, ItemStatLevelScaling.primaryStatBonus(bow, heldBowStatTier), tierIndex, lucky);
        rollMaxDurability(bow, rng, heldBowStatTier, tierIndex, lucky);
    }

    /** Max durability at the tier the piece's stats scale by: chest loot's full tier for a lucky mob. */
    private static void rollMaxDurability(ItemStack stack, RandomSource rng, int statTier,
                                          int tierIndex, boolean lucky) {
        StatsModifier.applyMaxDurability(stack, rng,
            ItemStatLevelScaling.maxDurabilityFactor(stack, lucky ? tierIndex : statTier));
    }

    private static float dropChance(boolean lucky) {
        return lucky ? LuckyGear.LUCKY_DROP_CHANCE : DIFFICULTY_DROP_CHANCE;
    }

    /**
     * Digging-tool roll ({@link ToolTiers}), after the weapon so it knows which hand is free: an empty
     * mainhand takes the tool, otherwise it goes in the offhand (a held weapon stays in the main hand).
     * Hands-on mobs only. A mob given a tool carries its {@link ToolTiers#rollTier rolled break tier} in
     * {@link #DIG_TIER_KEY} and gets its {@link MobDigGoal}.
     */
    private static void applyToolSlot(Mob mob,
                                      DifficultyTier.EnchantSpec enchant,
                                      HolderLookup.Provider registries,
                                      RandomSource rng,
                                      int statScalingTier,
                                      int tierIndex,
                                      boolean lucky) {
        if (!canHoldTools(mob)) return;
        int digTier = ToolTiers.rollTier(tierIndex, rng::nextDouble);
        if (digTier == ToolTiers.NO_TIER) return;
        EquipmentSlot slot = mob.getItemBySlot(EquipmentSlot.MAINHAND).isEmpty()
                ? EquipmentSlot.MAINHAND
                : EquipmentSlot.OFFHAND;
        if (!mob.getItemBySlot(slot).isEmpty()) return;

        ItemStack stack = rollEquipment(ToolTiers.toolPool(tierIndex), enchant, registries, rng, statScalingTier, tierIndex, lucky);
        if (stack == null) return;
        mob.setItemSlot(slot, stack);
        mob.setDropChance(slot, dropChance(lucky));
        mob.getPersistentData().putInt(DIG_TIER_KEY, digTier);
        MobDigGoal.attach(mob);
    }

    /** Mobs with hands, less Player Mobs: those build their own way. */
    static boolean canPlaceBlocks(Mob mob) {
        return canHoldTools(mob) && !(mob instanceof PlayerMobEntity);
    }

    /** Builders less ordinary piglins, which put away whatever is in their off-hand. */
    static boolean canTrap(Mob mob) {
        return canPlaceBlocks(mob) && !(mob instanceof Piglin);
    }

    /** Mobs with hands that show and swing a held tool. */
    static boolean canHoldTools(Mob mob) {
        return mob instanceof Zombie
                || mob instanceof AbstractSkeleton
                || mob instanceof AbstractPiglin
                || mob instanceof AbstractIllager
                || mob instanceof PlayerMobEntity;
    }

    /**
     * Roll one equipment piece from {@code pool}: weighted-pick → tier enchant →
     * AIN name → AIS stats. {@code statScalingTier} (0 = none) adds a flat
     * {@link ItemStatLevelScaling#primaryStatBonus primary-stat bonus} on top of the
     * AIS roll. Returns {@code null} when the pool is empty or the picked item id
     * doesn't resolve. Does not touch the mob — the caller places the stack and sets
     * its drop chance.
     */
    private static ItemStack rollEquipment(List<DifficultyTier.WeightedItem> pool,
                                           DifficultyTier.EnchantSpec enchant,
                                           HolderLookup.Provider registries,
                                           RandomSource rng,
                                           int statScalingTier,
                                           int tierIndex,
                                           boolean lucky) {
        DifficultyTier.WeightedItem picked = weightedPick(pool, rng);
        if (picked == null) return null;
        Item item = BuiltInRegistries.ITEM.get(picked.item());
        if (item == null) {
            LOGGER.warn("[DungeonTrain] Difficulty: unknown item '{}' in equipment pool — skipping", picked.item());
            return null;
        }
        ItemStack stack = new ItemStack(item);
        maybeEnchant(stack, enchant, registries, rng, tierIndex);
        NameComposer.applyName(stack, rng);
        LuckyGear.applyStats(stack, rng,
            ItemStatLevelScaling.primaryStatBonus(stack, statScalingTier), tierIndex, lucky);
        rollMaxDurability(stack, rng, statScalingTier, tierIndex, lucky);
        return stack;
    }

    /**
     * Roll the tier enchant onto {@code stack} in place. No-op when the spec is
     * empty / zero-chance, the chance roll fails, the item isn't enchantable, or
     * registries are unavailable. Draws from the same enchanting-table pool vanilla
     * uses, so only item-valid enchants apply (Power on a bow, Quick Charge on a
     * crossbow, etc.).
     */
    private static void maybeEnchant(ItemStack stack,
                                     DifficultyTier.EnchantSpec enchant,
                                     HolderLookup.Provider registries,
                                     RandomSource rng,
                                     int tierIndex) {
        if (enchant == null || enchant.maxLevel() <= 0 || enchant.chance() <= 0.0) return;
        if (rng.nextDouble() >= enchant.chance()) return;
        if (!stack.isEnchantable() || registries == null) return;
        Optional<HolderSet.Named<Enchantment>> tag = registries
                .lookup(Registries.ENCHANTMENT)
                .flatMap(reg -> reg.get(EnchantmentTags.IN_ENCHANTING_TABLE));
        if (tag.isPresent()) {
            EnchantmentHelper.enchantItem(rng, stack, enchant.maxLevel(), tag.get().stream());
            // Clamp to DT's progression cap so a cap-remover mod can't push mob gear past the
            // carriage's difficulty tier (vanillaMax + tier/10); inert without such a mod.
            EnchantLevelCap.clampToProgression(stack, tierIndex);
        }
    }

    /** Bow or crossbow — the ranged weapons a mob's default equipment supplies. */
    private static boolean isRangedWeapon(ItemStack stack) {
        return stack.getItem() instanceof ProjectileWeaponItem;
    }

    private static DifficultyTier.WeightedItem weightedPick(List<DifficultyTier.WeightedItem> pool, RandomSource rng) {
        int total = 0;
        for (DifficultyTier.WeightedItem wi : pool) total += wi.weight();
        if (total <= 0) return null;
        int roll = rng.nextInt(total);
        int acc = 0;
        for (DifficultyTier.WeightedItem wi : pool) {
            acc += wi.weight();
            if (roll < acc) return wi;
        }
        return pool.get(pool.size() - 1);
    }

    private static Holder<MobEffect> lookupEffect(ResourceLocation id) {
        MobEffect raw = BuiltInRegistries.MOB_EFFECT.get(id);
        if (raw == null) return null;
        return BuiltInRegistries.MOB_EFFECT.wrapAsHolder(raw);
    }

    /** Public helper: should this mob be considered for difficulty at all? */
    public static boolean isEligible(Mob mob, boolean affectsBabyMobs) {
        if (mob.getTags().contains(APPLIED_TAG)) return false;
        if (!affectsBabyMobs && mob instanceof AgeableMob a && a.isBaby()) return false;
        return true;
    }
}
