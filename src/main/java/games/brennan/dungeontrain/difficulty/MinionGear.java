package games.brennan.dungeontrain.difficulty;

import net.minecraft.core.HolderLookup;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.ItemStack;

import java.util.List;

/**
 * Gear for a summoned minion (Dungeon Perks' Summon Mob, through {@code TrainPerksHost#rollGear}): the same
 * pools, enchants and item stats as a carriage mob at the train's level, but no luck in how many pieces it
 * gets. Every minion summoned at one level carries the same number of items, all of that level: vanilla's
 * own spawn gear is taken off first (a held bow or crossbow stays, upgraded, so a skeleton can still shoot).
 * No digging tool, no potion effects, no lucky gear.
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
     * @return false when the level has no tier (nothing changed)
     */
    public static boolean apply(Mob mob, int carriageIndex, RandomSource rng, DifficultyApplier.StatScaling statScaling) {
        int tierIndex = DifficultyProgression.tierForTravelled(carriageIndex);
        DifficultyTier tier = ProceduralTiers.tierFor(tierIndex);
        if (tier == null) return false;
        if (!DifficultyApplier.supportsArmor(mob)) {
            mob.addTag(DifficultyApplier.APPLIED_TAG);
            return true;
        }
        takeOffSpawnGear(mob);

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
        double weaponChance = hasWeapon(weapon.chance()) ? ALWAYS : 0.0;
        DifficultyApplier.applyWeaponSlot(mob, weapon.mainhand(), weaponChance, tier.enchant(),
            registries, rng, statTier, heldBowTier, tierIndex, false);
        mob.addTag(DifficultyApplier.APPLIED_TAG);
        return true;
    }

    /** Vanilla's random spawn armor and melee weapon, so none of the minion's gear sits below the stage. */
    private static void takeOffSpawnGear(Mob mob) {
        for (EquipmentSlot slot : ARMOR_ORDER) mob.setItemSlot(slot, ItemStack.EMPTY);
        if (!DifficultyApplier.isRangedWeapon(mob.getMainHandItem())) mob.setItemSlot(EquipmentSlot.MAINHAND, ItemStack.EMPTY);
        mob.setItemSlot(EquipmentSlot.OFFHAND, ItemStack.EMPTY);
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
