package games.brennan.dungeontrain.market;

import games.brennan.dungeontrain.hack.HackContainerCheck;
import games.brennan.dungeontrain.hack.HackVerified;
import games.brennan.dungeontrain.provenance.HackCheck;
import games.brennan.dungeontrain.provenance.HackedItem;
import net.minecraft.world.item.ItemStack;

/**
 * Hacked items are not traded unless Brennan verified them (hack policy). Listing, paying and offering on the
 * market ask {@link #holdsUnverifiedHack}; delivery does not, so a lot escrowed before this check still arrives
 * (and is flagged on arrival as before) rather than sticking on the relay.
 *
 * <p>Read-only: never changes the stack or anything inside it.</p>
 */
public final class HackedTradeCheck {

    /** Refusal code, with its own text ({@code gui.dungeontrain.broker.error.hacked}). */
    public static final String HACKED = "hacked";

    private HackedTradeCheck() {}

    /** True when {@code stack}, or anything inside it at any depth, is hacked and not verified. */
    public static boolean holdsUnverifiedHack(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return false;
        if (isUnverifiedHack(stack)) return true;
        boolean[] found = {false};
        HackContainerCheck.forEachInside(stack, inner -> {
            if (!found[0] && isUnverifiedHack(inner)) found[0] = true;
            return false;
        });
        return found[0];
    }

    /** {@code stack} itself (not its contents) is flagged or reads as hacked, and carries no verified mark. */
    static boolean isUnverifiedHack(ItemStack stack) {
        if (stack == null || stack.isEmpty() || HackVerified.isVerified(stack)) return false;
        return HackedItem.isHacked(stack) || HackCheck.verdict(stack).isPresent();
    }
}
