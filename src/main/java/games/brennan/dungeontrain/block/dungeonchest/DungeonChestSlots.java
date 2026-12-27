package games.brennan.dungeontrain.block.dungeonchest;

import games.brennan.dungeontrain.editor.ContainerContentsPool;
import games.brennan.dungeontrain.editor.VaultLoot;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.ItemTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ArrowItem;
import net.minecraft.world.item.AxeItem;
import net.minecraft.world.item.ElytraItem;
import net.minecraft.world.item.Equipable;
import net.minecraft.world.item.HoeItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.MaceItem;
import net.minecraft.world.item.PickaxeItem;
import net.minecraft.world.item.ProjectileWeaponItem;
import net.minecraft.world.item.ShieldItem;
import net.minecraft.world.item.ShovelItem;
import net.minecraft.world.item.SwordItem;
import net.minecraft.world.item.TridentItem;
import net.neoforged.neoforge.common.ItemAbilities;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * What each of the Dungeon Chest's slots holds: the first set's nine in screen order (helmet, chestplate,
 * leggings, boots, two weapon slots, pickaxe, shovel, hoe), then one slot per key (trial, ominous trial,
 * dungeon trial), then nine more for each further set ({@link DungeonChestSets}). (The emerald slot, after
 * the player's, is {@link DungeonChestEmeralds}.)
 *
 * <p>Pure rules over items, no world: the menu's slots and shift-click routing both ask the same
 * {@link #accepts}.</p>
 */
public final class DungeonChestSlots {

    /** The kinds of slot, one per screen position. */
    public enum Kind { HELMET, CHESTPLATE, LEGGINGS, BOOTS, WEAPON, PICKAXE, SHOVEL, HOE, TRIAL_KEY, OMINOUS_KEY, DUNGEON_KEY }

    /** The kinds of the slots every chest has, by index: the first set's, then the keys'. */
    public static final List<Kind> LAYOUT = List.of(
        Kind.HELMET, Kind.CHESTPLATE, Kind.LEGGINGS, Kind.BOOTS,
        Kind.WEAPON, Kind.WEAPON, Kind.PICKAXE, Kind.SHOVEL, Kind.HOE,
        Kind.TRIAL_KEY, Kind.OMINOUS_KEY, Kind.DUNGEON_KEY);

    /** The slots every chest has: the first set and the keys. */
    public static final int BASE = LAYOUT.size();
    /** The gear slots in one set. */
    public static final int SET_SIZE = 9;
    /** Every slot, those of sets not bought yet included. */
    public static final int SIZE = BASE + (DungeonChestSets.MAX - 1) * SET_SIZE;
    /** The armour slots are 0..3, helmet first. */
    public static final int ARMOUR_COUNT = 4;
    /** The key slots come after the first set, one per key in {@link #KEY_IDS} order. */
    public static final int FIRST_KEY_SLOT = 9;

    /**
     * The key each key slot takes, in slot order: the vault keys, then the Tribute Key. A new key is
     * appended (a slot, a {@link Kind} and its id here), so saved chests keep their slot numbers.
     */
    public static final List<String> KEY_IDS = List.of(
        ContainerContentsPool.DEFAULT_VAULT_KEY, VaultLoot.OMINOUS_KEY, VaultLoot.GREEN_KEY);

    private static final String LABEL_PREFIX = "gui.dungeontrain.dungeon_chest.slot.";
    /** The emerald slot's hover label while nothing is banked. */
    public static final String EMERALD_LABEL_KEY = LABEL_PREFIX + "emeralds";

    private DungeonChestSlots() {}

    /** The lang key of the short label an empty slot of {@code kind} shows on hover. */
    public static String labelKey(Kind kind) {
        return LABEL_PREFIX + kind.name().toLowerCase(Locale.ROOT);
    }

    /** The kind of slot {@code index}. */
    public static Kind kind(int index) {
        return LAYOUT.get(column(index));
    }

    /** The set (0-based) slot {@code index} belongs to, or -1 for a key slot. */
    public static int set(int index) {
        if (isKeySlot(index)) return -1;
        return index < BASE ? 0 : 1 + (index - BASE) / SET_SIZE;
    }

    /** Slot {@code index}'s place in {@link #LAYOUT}: for a gear slot its column (0..8), whatever its set. */
    public static int column(int index) {
        return index < BASE ? index : (index - BASE) % SET_SIZE;
    }

    /** The slot at {@code column} (0..8) of set {@code set}. */
    public static int index(int set, int column) {
        return set == 0 ? column : BASE + (set - 1) * SET_SIZE + column;
    }

    /** Whether slot {@code index} takes {@code stack}. Empty stacks fit anywhere. */
    public static boolean accepts(int index, ItemStack stack) {
        return stack.isEmpty() || accepts(kind(index), stack);
    }

    /** Whether a slot of {@code kind} takes {@code stack}. None takes elytra, though they are worn like a chestplate. */
    public static boolean accepts(Kind kind, ItemStack stack) {
        if (stack.isEmpty()) return true;
        if (stack.getItem() instanceof ElytraItem) return false;
        return switch (kind) {
            case HELMET -> wornIn(stack, EquipmentSlot.HEAD);
            case CHESTPLATE -> wornIn(stack, EquipmentSlot.CHEST);
            case LEGGINGS -> wornIn(stack, EquipmentSlot.LEGS);
            case BOOTS -> wornIn(stack, EquipmentSlot.FEET);
            case WEAPON -> isWeapon(stack);
            case PICKAXE -> stack.getItem() instanceof PickaxeItem || stack.canPerformAction(ItemAbilities.PICKAXE_DIG);
            case SHOVEL -> stack.getItem() instanceof ShovelItem || stack.canPerformAction(ItemAbilities.SHOVEL_DIG);
            case HOE -> stack.getItem() instanceof HoeItem || stack.canPerformAction(ItemAbilities.HOE_DIG);
            case TRIAL_KEY -> isKey(stack, 0);
            case OMINOUS_KEY -> isKey(stack, 1);
            case DUNGEON_KEY -> isKey(stack, 2);
        };
    }

    /** The armour slot (0..3) that wears {@code slot}, or -1 for any other equipment slot. */
    public static int armourIndex(EquipmentSlot slot) {
        return switch (slot) {
            case HEAD -> 0;
            case CHEST -> 1;
            case LEGS -> 2;
            case FEET -> 3;
            default -> -1;
        };
    }

    /** The equipment slot armour slot {@code index} (0..3) stands for. */
    public static EquipmentSlot equipmentSlot(int index) {
        return switch (index) {
            case 0 -> EquipmentSlot.HEAD;
            case 1 -> EquipmentSlot.CHEST;
            case 2 -> EquipmentSlot.LEGS;
            case 3 -> EquipmentSlot.FEET;
            default -> throw new IllegalArgumentException("not an armour slot: " + index);
        };
    }

    /** Whether {@code stack} is worn in {@code slot}, elytra included. */
    public static boolean wornIn(ItemStack stack, EquipmentSlot slot) {
        Equipable equipable = Equipable.get(stack);
        return equipable != null && equipable.getEquipmentSlot() == slot;
    }

    /** Spears: VanillaBackport's (wooden to netherite) and any other mod's that joins the tag. */
    static final TagKey<Item> SPEARS = ItemTags.create(ResourceLocation.withDefaultNamespace("spears"));

    /** Swords, axes, spears, tridents, maces, bows, crossbows, arrows, shields and totems. */
    static boolean isWeapon(ItemStack stack) {
        Item item = stack.getItem();
        return item instanceof SwordItem
            || item instanceof AxeItem
            || item instanceof TridentItem
            || item instanceof MaceItem
            || item instanceof ProjectileWeaponItem
            || item instanceof ArrowItem
            || item instanceof ShieldItem
            || stack.is(SPEARS)
            || stack.canPerformAction(ItemAbilities.SWORD_SWEEP)
            || stack.canPerformAction(ItemAbilities.SHIELD_BLOCK)
            || isTotem(stack);
    }

    /** The Totem of Undying, and any mod's totem named {@code <something>_totem} (Dungeon Totems' are). */
    static boolean isTotem(ItemStack stack) {
        if (stack.is(Items.TOTEM_OF_UNDYING)) return true;
        ResourceLocation id = BuiltInRegistries.ITEM.getKey(stack.getItem());
        return id.getPath().endsWith("_totem");
    }

    /** Whether {@code stack} is any of {@link #KEY_IDS}. */
    static boolean isKey(ItemStack stack) {
        return KEY_IDS.contains(BuiltInRegistries.ITEM.getKey(stack.getItem()).toString());
    }

    /** Whether {@code stack} is key {@code key} of {@link #KEY_IDS}. */
    static boolean isKey(ItemStack stack, int key) {
        return KEY_IDS.get(key).equals(BuiltInRegistries.ITEM.getKey(stack.getItem()).toString());
    }

    /** Whether slot {@code index} is an armour slot, of any set. */
    static boolean isArmour(int index) {
        return kind(index).ordinal() < ARMOUR_COUNT;
    }

    /** Whether slot {@code index} is a key slot. */
    public static boolean isKeySlot(int index) {
        return index >= FIRST_KEY_SLOT && index < BASE;
    }

    /**
     * A copy of {@code items} with {@code held} in it: onto the same item where it all fits, else in the first
     * empty slot that takes it, the first {@code sets} sets only. {@code items} as they are when there is
     * nowhere for it.
     */
    static List<ItemStack> withHeld(List<ItemStack> items, ItemStack held, int sets) {
        List<ItemStack> out = new ArrayList<>(items);
        for (int i = 0; i < SIZE; i++) {
            ItemStack there = items.get(i);
            if (there.isEmpty() || !ItemStack.isSameItemSameComponents(there, held)) continue;
            int total = there.getCount() + held.getCount();
            if (total > there.getMaxStackSize()) continue;
            out.set(i, there.copyWithCount(total));
            return out;
        }
        for (int i = 0; i < SIZE; i++) {
            if (!items.get(i).isEmpty() || set(i) >= sets || !accepts(i, held)) continue;
            if (isArmour(i) && held.getCount() > 1) continue;
            out.set(i, held.copy());
            return out;
        }
        return out;
    }
}
