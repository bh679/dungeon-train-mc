package games.brennan.dungeontrain.difficulty;

import games.brennan.dungeontrain.block.VaultGreen;
import games.brennan.adventureitemstats.api.StatsModifier;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemAttributeModifiers;
import net.minecraft.world.level.block.VaultBlock;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.List;

/**
 * Vault rewards carry stronger stats than other loot, by vault type: damage and armor take the full
 * boost, attack speed and toughness half of it, and max durability the full boost on the part it
 * rolled above vanilla. A Dungeon Trial (green) vault's reward is also rolled
 * {@code VaultLoot#GREEN_CARRIAGE_BONUS} carriages further on before its multiplier applies.
 *
 * <p>Applied to the finished reward as the vault hands it over ({@code VaultServerMixin}), so it covers
 * DT pool rolls and vanilla loot tables alike, and includes AIS's roll and DT's tier bonus. Each stat
 * scales by its <em>effective</em> value, as AIS's own roll does: a sword's attack speed modifier is
 * negative, so multiplying the raw amount would slow it down.</p>
 */
public final class VaultStatBoost {

    /** Attack damage and attack speed a player has with nothing held; private in AIS's {@code StatsModifier}. */
    private static final double PLAYER_BASE_ATTACK_DAMAGE = 1.0;
    private static final double PLAYER_BASE_ATTACK_SPEED = 4.0;

    /** A vault type's multipliers: {@code primary} for damage and armor, {@code secondary} for speed and toughness. */
    public enum Tier {
        REGULAR(1.1, 1.05),
        OMINOUS(1.25, 1.125),
        /**
         * The same multipliers as {@link #OMINOUS}, on a reward already rolled further along the train
         * ({@code VaultLoot#greenDiff}) — so green always beats ominous at the same spot.
         */
        GREEN(1.25, 1.125);

        final double primary;
        final double secondary;

        Tier(double primary, double secondary) {
            this.primary = primary;
            this.secondary = secondary;
        }
    }

    private VaultStatBoost() {}

    /** The tier a vault in {@code state} rewards at. */
    public static Tier tierOf(BlockState state) {
        if (VaultGreen.isGreen(state)) return Tier.GREEN;
        return state.getValue(VaultBlock.OMINOUS) ? Tier.OMINOUS : Tier.REGULAR;
    }

    /** {@code rewards} at {@code tier}, as a new list. The input stacks are left untouched. */
    public static List<ItemStack> boosted(List<ItemStack> rewards, Tier tier) {
        List<ItemStack> out = new ArrayList<>(rewards.size());
        for (ItemStack stack : rewards) out.add(boosted(stack, tier));
        return out;
    }

    /** A copy of {@code stack} with its stats at {@code tier}; the stack itself when there is nothing to boost. */
    public static ItemStack boosted(ItemStack stack, Tier tier) {
        if (tier.primary == 1.0 && tier.secondary == 1.0) return stack;
        ItemAttributeModifiers current = stack.getOrDefault(
            DataComponents.ATTRIBUTE_MODIFIERS, ItemAttributeModifiers.EMPTY);
        // Armor that never went through AIS keeps its stats on the item, not the component.
        if (current.modifiers().isEmpty()) current = stack.getItem().getDefaultAttributeModifiers();

        boolean changed = false;
        List<ItemAttributeModifiers.Entry> rebuilt = new ArrayList<>(current.modifiers().size());
        for (ItemAttributeModifiers.Entry entry : current.modifiers()) {
            ItemAttributeModifiers.Entry next = boosted(entry, tier);
            changed |= next != entry;
            rebuilt.add(next);
        }
        int max = stack.getMaxDamage();
        int boostedMax = boostedMaxDurability(
            stack.getItem().components().getOrDefault(DataComponents.MAX_DAMAGE, 0), max, tier.primary);
        if (!changed && boostedMax == max) return stack;

        ItemStack out = stack.copy();
        if (changed) {
            out.set(DataComponents.ATTRIBUTE_MODIFIERS, new ItemAttributeModifiers(rebuilt, current.showInTooltip()));
        }
        if (boostedMax != max) {
            out.set(DataComponents.MAX_DAMAGE, boostedMax);
            // Same wear percentage on the bigger max.
            if (stack.getDamageValue() > 0) {
                out.setDamageValue((int) ((long) stack.getDamageValue() * boostedMax / max));
            }
        }
        return out;
    }

    /** {@code max} with the part above {@code vanilla} multiplied; unchanged when nothing was rolled on top. Pure. */
    static int boostedMaxDurability(int vanilla, int max, double multiplier) {
        if (vanilla <= 0 || max <= vanilla) return max;
        return (int) Math.min(Integer.MAX_VALUE, vanilla + Math.round((max - vanilla) * multiplier));
    }

    /** {@code entry} at {@code tier}; the entry itself unless it is an added amount of one of the combat stats. */
    private static ItemAttributeModifiers.Entry boosted(ItemAttributeModifiers.Entry entry, Tier tier) {
        AttributeModifier modifier = entry.modifier();
        if (modifier.operation() != AttributeModifier.Operation.ADD_VALUE) return entry;
        Holder<Attribute> attribute = entry.attribute();
        double amount;
        if (attribute.equals(Attributes.ATTACK_DAMAGE)) {
            amount = boostedAmount(PLAYER_BASE_ATTACK_DAMAGE, modifier.amount(), tier.primary);
        } else if (attribute.equals(Attributes.ARMOR)) {
            amount = boostedAmount(0.0, modifier.amount(), tier.primary);
        } else if (isRangedDamage(attribute)) {
            amount = boostedAmount(0.0, modifier.amount(), tier.primary);
        } else if (attribute.equals(Attributes.ATTACK_SPEED)) {
            amount = boostedAmount(PLAYER_BASE_ATTACK_SPEED, modifier.amount(), tier.secondary);
        } else if (attribute.equals(Attributes.ARMOR_TOUGHNESS)) {
            amount = boostedAmount(0.0, modifier.amount(), tier.secondary);
        } else {
            return entry;
        }
        AttributeModifier scaled = new AttributeModifier(modifier.id(), amount, modifier.operation());
        return new ItemAttributeModifiers.Entry(attribute, scaled, entry.slot());
    }

    private static boolean isRangedDamage(Holder<Attribute> attribute) {
        return StatsModifier.rangedDamageAttribute()
            .filter(ranged -> ranged.value() == attribute.value())
            .isPresent();
    }

    /** The modifier amount that makes {@code playerBase + amount} worth {@code multiplier} times as much. Pure. */
    static double boostedAmount(double playerBase, double amount, double multiplier) {
        return (playerBase + amount) * multiplier - playerBase;
    }
}
