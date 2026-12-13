package games.brennan.dungeontrain.perks.effects.crafter;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.item.CosmicAppleItem;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.UseAnim;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingEntityUseItemEvent;

/**
 * Eating Speed (Crafter tier 2, perk id {@code cooking-time}): eating and drinking take
 * {@link CrafterPerks#eatShare} of the use time. Food (stews and backpack apples included), potions,
 * milk and honey bottles: anything that uses with the eat or drink animation.
 *
 * <p>{@code LivingEntityUseItemEvent.Start} fires on both sides when the use begins, and the rank is the
 * synced one on the client, so the hand animation and the server's finish keep in step. Cosmic apples
 * keep their own time: their eat drives the perk sky's opening ({@code ConstellationEating}).</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class EatingSpeed {

    private EatingSpeed() {}

    @SubscribeEvent
    public static void onUseStart(LivingEntityUseItemEvent.Start event) {
        if (!(event.getEntity() instanceof Player player)) return;
        int rank = CrafterRank.eatingSpeed(player);
        if (rank <= 0) return;
        ItemStack item = event.getItem();
        if (!speedsUp(item.getUseAnimation(), CosmicAppleItem.isCosmicApple(item))) return;
        event.setDuration(CrafterPerks.eatTicks(event.getDuration(), rank));
    }

    /** Whether a use with animation {@code anim} is sped up: eating and drinking, but never a cosmic apple. */
    static boolean speedsUp(UseAnim anim, boolean cosmicApple) {
        return !cosmicApple && (anim == UseAnim.EAT || anim == UseAnim.DRINK);
    }
}
