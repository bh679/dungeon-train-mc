package games.brennan.dungeontrain.difficulty;

import com.mojang.logging.LogUtils;
import games.brennan.adventureitemstats.api.StatsModifier;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemStack;
import org.slf4j.Logger;

import java.util.Optional;

/**
 * Rolls the gear a room's template <b>saved</b> on an armour stand or in an item frame for the level
 * of the carriage it spawns in.
 *
 * <p>Gear a stand rolls from a loot pool already scales ({@code ContainerContentsRoller.rollItemStack}).
 * Gear the author left on the stand in the editor did not: it was copied in exactly as saved, so a
 * stand deep in a run handed out the same armour as one in the first carriage. Each piece now rolls
 * its own level between 0 and the carriage's ({@link #rolledTier}) and gets the
 * {@link ItemStatLevelScaling} bonus and max durability of that level. The carriage's level is the
 * best a piece can be, and most come out well below it, so the spread widens the deeper the stand is.</p>
 *
 * <p>Only the stats change. The item, its name, enchantments, dye, trim and wear stay as saved.</p>
 *
 * <p>The roll is a function of the world seed, the carriage, the cell and the slot, never of when it
 * runs, so a room stamped again comes out with the same gear.</p>
 */
public final class SavedGearScaling {

    private static final Logger LOGGER = LogUtils.getLogger();

    private static final String KEY_ID = "id";
    private static final String KEY_ARMOR_ITEMS = "ArmorItems";
    private static final String KEY_HAND_ITEMS = "HandItems";
    private static final String KEY_FRAME_ITEM = "Item";

    private static final String ID_ARMOR_STAND = "minecraft:armor_stand";
    private static final String ID_ITEM_FRAME = "minecraft:item_frame";
    private static final String ID_GLOW_ITEM_FRAME = "minecraft:glow_item_frame";

    /** Slot numbers for the seed: the four armour slots, then the two hands, then a frame's item. */
    private static final int FIRST_ARMOR_SLOT = 0;
    private static final int FIRST_HAND_SLOT = 4;
    private static final int FRAME_SLOT = 6;

    private static final long SALT = 0x5AED6EA25CA1E5D1L;

    /**
     * How strongly a piece's level leans low: the roll is the carriage's level times a uniform draw
     * raised to this power. At 2 half the pieces are under a quarter of the carriage's level and
     * about three in ten reach half of it.
     */
    static final double LOW_SKEW = 2.0;

    private SavedGearScaling() {}

    /**
     * {@code entityNbt} with the gear it holds rolled for {@code tier}. Returns the input itself when
     * there is nothing to do: another kind of entity, tier 0 or below (gear stays exactly as saved),
     * or no gear. Never writes to the input.
     */
    public static CompoundTag scaled(CompoundTag entityNbt, HolderLookup.Provider registries,
                                     long worldSeed, int carriageIndex, BlockPos localPos, int tier) {
        if (entityNbt == null || tier <= 0) return entityNbt;
        String id = entityNbt.getString(KEY_ID);
        // A fault here must not stop the room spawning its entities: the gear stays as saved.
        try {
            if (ID_ARMOR_STAND.equals(id)) {
                return scaledStand(entityNbt, registries, worldSeed, carriageIndex, localPos, tier);
            }
            if (ID_ITEM_FRAME.equals(id) || ID_GLOW_ITEM_FRAME.equals(id)) {
                return scaledFrame(entityNbt, registries, worldSeed, carriageIndex, localPos, tier);
            }
        } catch (RuntimeException e) {
            LOGGER.error("[DungeonTrain] Could not scale saved gear on {} at {} carriage {}: left as saved.",
                id, localPos, carriageIndex, e);
        }
        return entityNbt;
    }

    private static CompoundTag scaledStand(CompoundTag entityNbt, HolderLookup.Provider registries,
                                           long worldSeed, int carriageIndex, BlockPos localPos, int tier) {
        ListTag armor = entityNbt.getList(KEY_ARMOR_ITEMS, Tag.TAG_COMPOUND);
        ListTag hands = entityNbt.getList(KEY_HAND_ITEMS, Tag.TAG_COMPOUND);
        ListTag newArmor = scaledList(armor, FIRST_ARMOR_SLOT, registries, worldSeed, carriageIndex, localPos, tier);
        ListTag newHands = scaledList(hands, FIRST_HAND_SLOT, registries, worldSeed, carriageIndex, localPos, tier);
        if (newArmor == armor && newHands == hands) return entityNbt;
        CompoundTag out = entityNbt.copy();
        if (newArmor != armor) out.put(KEY_ARMOR_ITEMS, newArmor);
        if (newHands != hands) out.put(KEY_HAND_ITEMS, newHands);
        return out;
    }

    private static CompoundTag scaledFrame(CompoundTag entityNbt, HolderLookup.Provider registries,
                                           long worldSeed, int carriageIndex, BlockPos localPos, int tier) {
        if (!entityNbt.contains(KEY_FRAME_ITEM, Tag.TAG_COMPOUND)) return entityNbt;
        CompoundTag item = entityNbt.getCompound(KEY_FRAME_ITEM);
        CompoundTag rolled = scaledStack(item, registries, seedFor(worldSeed, carriageIndex, localPos, FRAME_SLOT), tier);
        if (rolled == item) return entityNbt;
        CompoundTag out = entityNbt.copy();
        out.put(KEY_FRAME_ITEM, rolled);
        return out;
    }

    /** {@code list} with each stack rolled, or {@code list} itself when none changed. */
    private static ListTag scaledList(ListTag list, int firstSlot, HolderLookup.Provider registries,
                                      long worldSeed, int carriageIndex, BlockPos localPos, int tier) {
        ListTag out = null;
        for (int i = 0; i < list.size(); i++) {
            CompoundTag item = list.getCompound(i);
            CompoundTag rolled = scaledStack(item, registries,
                seedFor(worldSeed, carriageIndex, localPos, firstSlot + i), tier);
            if (rolled == item) continue;
            if (out == null) out = list.copy();
            out.set(i, rolled);
        }
        return out == null ? list : out;
    }

    /**
     * One saved stack rolled for a carriage of level {@code tier}, or {@code itemTag} itself when it is empty, will not
     * load, or is not gear (nothing to wear down and no stats of its own).
     *
     * <p>The stats go back to the item's own first, as in {@link BakedItemStats#reroll}: AIS scales
     * from whatever the stack already carries, so gear saved with an editor roll on it would otherwise
     * be rolled on top of that roll.</p>
     */
    static CompoundTag scaledStack(CompoundTag itemTag, HolderLookup.Provider registries, long seed, int tier) {
        if (itemTag == null || itemTag.isEmpty() || tier <= 0) return itemTag;
        Optional<ItemStack> parsed = ItemStack.parse(registries, itemTag);
        if (parsed.isEmpty() || !isGear(parsed.get())) return itemTag;
        ItemStack stack = parsed.get();
        stack.set(DataComponents.ATTRIBUTE_MODIFIERS,
            stack.getItem().components().get(DataComponents.ATTRIBUTE_MODIFIERS));
        stack.set(DataComponents.MAX_DAMAGE, stack.getItem().components().get(DataComponents.MAX_DAMAGE));
        RandomSource rng = RandomSource.create(seed);
        int pieceTier = rolledTier(tier, rng.nextDouble());
        StatsModifier.applyStats(stack, rng, ItemStatLevelScaling.primaryStatBonus(stack, pieceTier));
        StatsModifier.applyMaxDurability(stack, rng, ItemStatLevelScaling.maxDurabilityFactor(stack, pieceTier));
        return stack.save(registries) instanceof CompoundTag saved ? saved : itemTag;
    }

    /**
     * The level one piece gets in a carriage of level {@code tier}, for a uniform draw {@code u} in
     * [0, 1): anywhere from 0 to {@code tier} itself, leaning low ({@link #LOW_SKEW}). Pure.
     */
    static int rolledTier(int tier, double u) {
        if (tier <= 0) return 0;
        return Math.min(tier, (int) Math.floor((tier + 1) * Math.pow(u, LOW_SKEW)));
    }

    /** Gear wears down: armour, weapons, tools, shields, bows. A diamond or a painting in a frame does not. */
    private static boolean isGear(ItemStack stack) {
        return !stack.isEmpty() && stack.getItem().components().has(DataComponents.MAX_DAMAGE);
    }

    /** Pure: the same carriage, cell and slot always seed the same roll. */
    static long seedFor(long worldSeed, int carriageIndex, BlockPos localPos, int slot) {
        return worldSeed
            ^ SALT
            ^ ((long) localPos.getX() * 0x9E3779B97F4A7C15L)
            ^ ((long) localPos.getY() * 0xBF58476D1CE4E5B9L)
            ^ ((long) localPos.getZ() * 0x94D049BB133111EBL)
            ^ ((long) carriageIndex * 0xCAFEBABE12345678L)
            ^ ((long) (slot + 1) * 0xC2B2AE3D27D4EB4FL);
    }
}
