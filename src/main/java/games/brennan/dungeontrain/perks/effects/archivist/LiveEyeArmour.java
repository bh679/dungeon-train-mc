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
 * Live Armour: +1 armour per rank while a real (resolved) Live Eye or any Vista TV (on or off) is worn on
 * the head. A permanent
 * {@code ARMOR} modifier of its own id, so it stacks with Tank Armour; set when the rank changes, when the
 * player entity is fresh (login, respawn, dimension change) and whenever the head slot changes.
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class LiveEyeArmour implements PerkEffect {

    /** Armour each rank adds while the eye is worn. Balancing knob. */
    static final double ARMOUR_PER_RANK = 1.0;

    /** Armour for {@code rank} points: {@link #ARMOUR_PER_RANK} each while wearing the eye, else 0. */
    public static double bonus(int rank, boolean wearingEye) {
        if (!wearingEye || rank <= 0) return 0.0;
        return ARMOUR_PER_RANK * rank;
    }

    /** The per-rank figure the perk card shows. */
    public static double armourAtRank(int rank) {
        return bonus(rank, true);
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
        boolean wearing = countsAsWorn(player.getItemBySlot(EquipmentSlot.HEAD));
        PerkAttributeModifiers.apply(player, Attributes.ARMOR, ArchivistPerks.LIVE_EYE_ARMOUR,
            bonus(rank, wearing), AttributeModifier.Operation.ADD_VALUE);
    }

    /** A head item that turns the perk on: a real Live Eye, or a Vista TV worn as a hat. */
    static boolean countsAsWorn(ItemStack head) {
        return LiveEyeHoldings.isRealEye(head) || TvItems.isTv(head);
    }
}
