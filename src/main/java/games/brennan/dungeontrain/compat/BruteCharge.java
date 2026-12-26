package games.brennan.dungeontrain.compat;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.monster.piglin.PiglinBrute;
import net.minecraft.world.item.ItemStack;
import tallestred.piglinproliferation.common.items.BucklerItem;
import tallestred.piglinproliferation.common.items.PPItems;

/**
 * Whether a piglin brute is in the middle of Piglin Proliferation's buckler charge, about a block a
 * tick for under a second.
 *
 * <p>A mob's position is sent every 3 ticks and smoothed over 3 more, so at that speed the brute was
 * still drawn 3 to 5 blocks away when its bash landed (4SCT0H65). While this is true the server sends
 * its position every tick ({@code event/BruteChargeSync}) and the client moves it there in one step
 * ({@code mixin/client/ClientPacketListenerBruteChargeMixin}). The buckler's state rides on the held item, which both
 * sides have.</p>
 */
public final class BruteCharge {

    /** Client smoothing steps while a brute charges (vanilla: 3). */
    public static final int CHARGE_LERP_STEPS = 1;

    private BruteCharge() {}

    public static boolean isCharging(Entity entity) {
        if (!(entity instanceof PiglinBrute brute)) return false;
        ItemStack buckler = PPItems.checkEachHandForBuckler(brute);
        return isCharging(BucklerItem.isReady(buckler), BucklerItem.getChargeTicks(buckler));
    }

    static boolean isCharging(boolean ready, int chargeTicks) {
        return ready && chargeTicks > 0;
    }

    /** Smoothing steps to use when {@code steps} were asked for; never more than asked. */
    public static int lerpSteps(boolean charging, int steps) {
        return charging ? Math.min(steps, CHARGE_LERP_STEPS) : steps;
    }
}
