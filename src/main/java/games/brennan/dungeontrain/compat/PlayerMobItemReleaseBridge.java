package games.brennan.dungeontrain.compat;

import games.brennan.dungeontrain.echo.HackedDropClaims;
import games.brennan.dungeontrain.echo.EchoDropCredit;
import games.brennan.dungeontrain.echo.EchoMending;
import games.brennan.dungeontrain.echo.HackedEchoItems;
import games.brennan.dungeontrain.echo.EchoDropClaims;
import games.brennan.dungeontrain.echo.LocalEchoDrops;
import games.brennan.playermob.compat.PlayerMobItemReleaseHooks;
import games.brennan.playermob.compat.PlayerMobItemReleaseHooks.Decision;
import games.brennan.playermob.compat.PlayerMobItemReleaseHooks.Exit;
import games.brennan.playermob.entity.PlayerMobEntity;
import games.brennan.dungeontrain.cheat.RunIntegrity;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.EnchantmentEffectComponents;
import net.minecraft.world.item.enchantment.EnchantmentHelper;

import java.util.Optional;

/**
 * Bridges PlayerMob's item-release seam ({@link PlayerMobItemReleaseHooks}, playermob 0.145.0+) to the
 * one-drop rule for flagged items in echoes ({@link HackedEchoItems#verdict}):
 * <ul>
 *   <li>an unflagged item leaves the mob as it always has;</li>
 *   <li>a flagged item never leaves a living echo (gift, trade, menu, floor drop, chest swap), nor
 *       does a shulker box or bundle holding one (that one is destroyed at death, never claimed);</li>
 *   <li>at death, a relay echo's flagged item is handed to {@link HackedDropClaims}, which drops it only
 *       on the relay's one-time yes; any other echo's copy is destroyed with it;</li>
 *   <li>an echo keeps the Mending gear it came back with until it dies, and only the echo's first
 *       death anywhere drops it with Mending still on ({@link EchoDropClaims});</li>
 *   <li>a local echo a player has killed before takes some of its stacks with it ({@link LocalEchoDrops}).</li>
 * </ul>
 *
 * <p>Mirrors {@link PlayerMobSocialBridge}: the seam type is referenced only from {@link #install()},
 * and {@code DungeonTrain.commonSetup} gates on {@code ModList.isLoaded} and catches {@link Throwable},
 * so a PlayerMob build without the seam does not crash; {@link games.brennan.dungeontrain.echo.HackedEchoDropFallback}
 * then strips flagged items from PlayerMob death drops instead (no one-time release).</p>
 */
public final class PlayerMobItemReleaseBridge {

    private PlayerMobItemReleaseBridge() {}

    public static void install() {
        PlayerMobItemReleaseHooks.install(PlayerMobItemReleaseBridge::decide);
        HackedEchoItems.markSeamInstalled();
    }

    static Decision decide(PlayerMobEntity mob, ItemStack stack, Exit exit) {
        if (mob != null && mob.level().isClientSide()) {
            return Decision.ALLOW;   // the server's answer is the one that counts
        }
        Optional<String> key = HackedEchoItems.key(stack);
        Optional<HackedEchoItems.RelayEcho> echo = HackedEchoItems.relayEcho(mob);
        boolean death = exit == Exit.DEATH;
        // A shulker box or bundle holding a flagged item is held like one, but never claimed.
        boolean nested = key.isEmpty() && HackedEchoItems.holdsFlagged(stack);
        switch (HackedEchoItems.verdict(key.isPresent() || nested, death, echo.isPresent() && !nested)) {
            case ALLOW:
                if (death && mob != null && LocalEchoDrops.holdsBack(mob, mob.getInventory().getItems(), stack)) {
                    return Decision.KEEP;
                }
                return decideMending(mob, stack, exit);
            case CLAIM:
                HackedDropClaims.submit(mob, stack, key.get(), echo.get());
                return Decision.HANDED_OFF;
            case KEEP:
            default:
                return Decision.KEEP;
        }
    }

    /** The one-Mending-drop rule for a stack the flagged-item rule lets go. */
    private static Decision decideMending(PlayerMobEntity mob, ItemStack stack, Exit exit) {
        if (mob == null || RunIntegrity.isOffRecordWorld() || !EchoMending.holdsOwn(mob, stack)) {
            return Decision.ALLOW;
        }
        if (exit == Exit.DEATH) {
            // Curse of Vanishing: vanilla destroys it, so there is nothing to settle.
            if (EnchantmentHelper.has(stack, EnchantmentEffectComponents.PREVENT_EQUIPMENT_DROP)) {
                return Decision.ALLOW;
            }
            EchoDropCredit.onDrop(mob, stack);   // while the stack is still in its slot
            EchoDropClaims.onDeathDrop(mob, stack);
            return Decision.HANDED_OFF;
        }
        // PlayerMob would destroy a kept drop its pack has no room for. A worn piece is only being asked about.
        if (exit == Exit.DROP && !isWorn(mob, stack) && !hasRoom(mob.getInventory())) {
            EchoDropClaims.dropPlain(mob, stack);
            return Decision.HANDED_OFF;
        }
        return Decision.KEEP;
    }

    private static boolean isWorn(PlayerMobEntity mob, ItemStack stack) {
        for (EquipmentSlot slot : EquipmentSlot.values()) {
            if (mob.getItemBySlot(slot) == stack) return true;
        }
        return false;
    }

    private static boolean hasRoom(SimpleContainer pack) {
        for (int i = 0; i < pack.getContainerSize(); i++) {
            if (pack.getItem(i).isEmpty()) return true;
        }
        return false;
    }
}
