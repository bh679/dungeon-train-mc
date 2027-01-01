package games.brennan.dungeontrain.trainperks;

import games.brennan.dungeonperks.perks.PerkAttributeModifiers;
import games.brennan.dungeonperks.perks.echo.EchoPerks;
import games.brennan.dungeonperks.perks.effects.archivist.ArchivistPerks;
import games.brennan.dungeonperks.perks.effects.archivist.LiveEyeArmour;
import games.brennan.dungeonperks.perks.host.PerksHost;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.playermob.entity.PlayerMobEntity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.living.LivingEquipmentChangeEvent;

/**
 * Live Armour for PlayerMobs, echoes included: Dungeon Perks gives the perk's armour to players only. Same
 * amounts and the same modifier id as a player's, so setting it again, here or there, never adds it twice.
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class MobLiveArmour {

    private MobLiveArmour() {}

    @SubscribeEvent
    public static void onJoin(EntityJoinLevelEvent event) {
        if (!event.getLevel().isClientSide() && event.getEntity() instanceof PlayerMobEntity mob) refresh(mob);
    }

    @SubscribeEvent
    public static void onEquipmentChange(LivingEquipmentChangeEvent event) {
        if (event.getSlot() == EquipmentSlot.HEAD && event.getEntity() instanceof PlayerMobEntity mob) refresh(mob);
    }

    /** Whether {@code mob} wears a Live Eye or a TV, the hats the perk works with. */
    static boolean wearsLiveHat(PlayerMobEntity mob) {
        return hatOf(mob) != LiveEyeArmour.Head.NONE;
    }

    private static void refresh(PlayerMobEntity mob) {
        double armour = LiveEyeArmour.bonus(EchoPerks.rank(mob, ArchivistPerks.LIVE_EYE_ARMOUR), hatOf(mob));
        PerkAttributeModifiers.apply(mob, Attributes.ARMOR, ArchivistPerks.LIVE_EYE_ARMOUR, armour,
            AttributeModifier.Operation.ADD_VALUE);
    }

    private static LiveEyeArmour.Head hatOf(PlayerMobEntity mob) {
        ItemStack hat = mob.getItemBySlot(EquipmentSlot.HEAD);
        if (PerksHost.get().isLiveEye(hat)) return LiveEyeArmour.Head.EYE;
        return PerksHost.get().isWornTv(hat) ? LiveEyeArmour.Head.TV : LiveEyeArmour.Head.NONE;
    }
}
