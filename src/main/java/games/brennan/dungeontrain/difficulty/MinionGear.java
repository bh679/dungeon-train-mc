package games.brennan.dungeontrain.difficulty;

import net.minecraft.core.HolderLookup;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.item.ItemStack;

import java.util.List;

/**
 * Gear for a summoned minion (Dungeon Perks' Summon Mob, through {@code TrainPerksHost#rollGear}): the same
 * pools, enchants and item stats as a carriage mob at the train's level, but no luck in how many pieces it
 * gets. Every minion summoned at one level carries the same number of items, all of that level: vanilla's
 * own spawn armor is taken off first (see {@link #takeOffSpawnGear} for the main hand). No digging tool,
 * no potion effects, no lucky gear.
 */
public final class MinionGear {

    /** Armor slots in the order they fill. */
    private static final EquipmentSlot[] ARMOR_ORDER = {
        EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.HEAD, EquipmentSlot.FEET
    };
    /** A sure roll for the slot helpers: {@code rng.nextDouble()} is always below it. */
    private static final double ALWAYS = 1.0;

    private MinionGear() {}

    /** Armor pieces at a stage whose per-slot chance is {@code slotChance}: its expected count, rounded. */
    static int armorPieces(double slotChance) {
        double clamped = Math.max(0.0, Math.min(1.0, slotChance));
        return (int) Math.round(ARMOR_ORDER.length * clamped);
    }

    /** Whether a stage whose weapon chance is {@code chance} gives a weapon: more likely than not. */
    static boolean hasWeapon(double chance) {
        return chance >= 0.5;
    }

    /**
     * Gears {@code mob} for {@code carriageIndex} (live player progress, as for carriage mobs).
     *
     * @return false for a mob that wears no armor (nothing changed)
     */
    public static boolean apply(Mob mob, int carriageIndex, RandomSource rng, DifficultyApplier.StatScaling statScaling) {
        if (!DifficultyApplier.supportsArmor(mob)) return false;
        int tierIndex = DifficultyProgression.tierForTravelled(carriageIndex);
        DifficultyTier tier = ProceduralTiers.tierFor(tierIndex);
        boolean armed = tier != null && hasWeapon(tier.weapon().chance());
        // Before the tier check: a level-0 minion carries nothing, not vanilla's chance armor.
        takeOffSpawnGear(mob, armed);
        if (tier == null) {
            mob.addTag(DifficultyApplier.APPLIED_TAG);
            return true;
        }

        int statTier = DifficultyApplier.statScalingTier(statScaling, tierIndex);
        int heldBowTier = ItemStatLevelScaling.heldBowTier(statScaling != DifficultyApplier.StatScaling.NONE, tierIndex);
        HolderLookup.Provider registries = mob.level() instanceof ServerLevel sl ? sl.registryAccess() : null;
        DifficultyTier.ArmorSet armor = tier.armor();
        int pieces = armorPieces(armor.slotChance());
        for (int i = 0; i < pieces; i++) {
            EquipmentSlot slot = ARMOR_ORDER[i];
            DifficultyApplier.applyArmorSlot(mob, slot, poolFor(armor, slot), ALWAYS, tier.enchant(),
                registries, rng, statTier, tierIndex, false);
        }
        DifficultyTier.WeaponSet weapon = tier.weapon();
        if (armed || DifficultyApplier.isRangedWeapon(mob.getMainHandItem())) {
            DifficultyApplier.applyWeaponSlot(mob, weapon.mainhand(), armed ? ALWAYS : 0.0, tier.enchant(),
                registries, rng, statTier, heldBowTier, tierIndex, false);
        }
        mob.addTag(DifficultyApplier.APPLIED_TAG);
        return true;
    }

    /**
     * Vanilla's spawn armor, so none of the minion's armor sits below the stage. The main hand: from the
     * weapon stage a melee weapon makes way for the stage's (a bow or crossbow stays, upgraded); below it a
     * mob keeps the weapon its kind always spawns with (a wither skeleton's sword, a piglin's), and only a
     * zombie's chance weapon goes, so the count stays the same for every minion of a kind.
     */
    private static void takeOffSpawnGear(Mob mob, boolean armed) {
        for (EquipmentSlot slot : ARMOR_ORDER) mob.setItemSlot(slot, ItemStack.EMPTY);
        ItemStack held = mob.getMainHandItem();
        boolean dropHeld = armed ? !DifficultyApplier.isRangedWeapon(held) : mob instanceof Zombie;
        if (dropHeld) mob.setItemSlot(EquipmentSlot.MAINHAND, ItemStack.EMPTY);
    }

    private static List<DifficultyTier.WeightedItem> poolFor(DifficultyTier.ArmorSet armor, EquipmentSlot slot) {
        return switch (slot) {
            case HEAD -> armor.helmet();
            case CHEST -> armor.chestplate();
            case LEGS -> armor.leggings();
            default -> armor.boots();
        };
    }
}
