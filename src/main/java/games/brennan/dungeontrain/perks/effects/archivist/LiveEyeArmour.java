package games.brennan.dungeontrain.perks.effects.archivist;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.compat.vista.TvItems;
import games.brennan.dungeontrain.event.LiveEyeHoldings;
import games.brennan.dungeontrain.perks.PerkAttributeModifiers;
import games.brennan.dungeontrain.perks.PerkEffect;
import games.brennan.dungeontrain.perks.Perks;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingEquipmentChangeEvent;

/**
 * Live Armour: +{@value #EYE_ARMOUR_PER_RANK} armour per rank while a real (resolved) Live Eye is worn on the
 * head, +{@value #TV_ARMOUR_PER_RANK} while any Vista TV (on or off) is. A permanent
 * {@code ARMOR} modifier of its own id, so it stacks with Tank Armour; set when the rank changes, when the
 * player entity is fresh (login, respawn, dimension change) and whenever the head slot changes.
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class LiveEyeArmour implements PerkEffect {

    /** Armour each rank adds while a Live Eye is worn. Balancing knob. */
    static final double EYE_ARMOUR_PER_RANK = 5.0;
    /** Armour each rank adds while a TV is worn. Balancing knob. */
    static final double TV_ARMOUR_PER_RANK = 3.0;

    /** What is on the head, as far as this perk cares. */
    public enum Head { NONE, TV, EYE }

    /** Armour for {@code rank} points with {@code head} worn; 0 without points or a qualifying hat. */
    public static double bonus(int rank, Head head) {
        if (rank <= 0) return 0.0;
        return switch (head) {
            case EYE -> EYE_ARMOUR_PER_RANK * rank;
            case TV -> TV_ARMOUR_PER_RANK * rank;
            case NONE -> 0.0;
        };
    }

    @Override
    public void onRankChanged(ServerPlayer player, String perkId, int oldRank, int newRank) {
        if (ArchivistPerks.LIVE_EYE_ARMOUR.equals(perkId)) apply(player, newRank);
    }

    @Override
    public void onPlayerReady(ServerPlayer player) {
        refresh(player);
    }

    @SubscribeEvent
    public static void onEquipmentChange(LivingEquipmentChangeEvent event) {
        if (event.getSlot() != EquipmentSlot.HEAD) return;
        if (event.getEntity() instanceof ServerPlayer player) refresh(player);
    }

    private static void refresh(ServerPlayer player) {
        apply(player, Perks.rank(player, ArchivistPerks.LIVE_EYE_ARMOUR));
    }

    private static void apply(ServerPlayer player, int rank) {
        PerkAttributeModifiers.apply(player, Attributes.ARMOR, ArchivistPerks.LIVE_EYE_ARMOUR,
            bonus(rank, headOf(player.getItemBySlot(EquipmentSlot.HEAD))), AttributeModifier.Operation.ADD_VALUE);
    }

    /** Which head item turns the perk on: a real Live Eye, a Vista TV worn as a hat, or neither. */
    static Head headOf(ItemStack head) {
        if (LiveEyeHoldings.isRealEye(head)) return Head.EYE;
        if (TvItems.isTv(head)) return Head.TV;
        return Head.NONE;
    }
}
