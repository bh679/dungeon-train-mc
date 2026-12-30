package games.brennan.dungeontrain.trainperks.builder;

import games.brennan.dungeontrain.compat.BackpackContents;
import games.brennan.dungeontrain.registry.ModDataAttachments;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.BundleContents;
import net.minecraft.world.item.component.ItemContainerContents;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.items.IItemHandler;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * Drift Gift Repaid's checks on what a player holds: whether an offered stack is a container with
 * something in it, and the backstop that settles any paid stack its payer ended up holding by a
 * route no slot hook saw (a cursor swap, a hopper under the chest, a bundle). Run after every click
 * in {@link DriftGiftMenu}, on every container close, and after a floor pickup; never per tick.
 */
final class DriftGiftHoldings {

    private DriftGiftHoldings() {}

    /** True when {@code stack} can hold items: a shulker box, a bundle, or a modded container. */
    static boolean isContainer(ItemStack stack) {
        if (stack.isEmpty()) return false;
        return stack.has(DataComponents.CONTAINER) || stack.has(DataComponents.BUNDLE_CONTENTS)
                || itemHandler(stack) != null;
    }

    /** True when {@code stack} is a container with at least one item inside. */
    static boolean holdsContents(ItemStack stack) {
        if (stack.isEmpty()) return false;
        ItemContainerContents box = stack.get(DataComponents.CONTAINER);
        if (box != null && box.nonEmptyItems().iterator().hasNext()) return true;
        BundleContents bundle = stack.get(DataComponents.BUNDLE_CONTENTS);
        if (bundle != null && !bundle.isEmpty()) return true;
        IItemHandler handler = itemHandler(stack);
        if (handler != null) {
            for (int slot = 0; slot < handler.getSlots(); slot++) {
                if (!handler.getStackInSlot(slot).isEmpty()) return true;
            }
        }
        return false;
    }

    @Nullable
    private static IItemHandler itemHandler(ItemStack stack) {
        return stack.getCapability(Capabilities.ItemHandler.ITEM);
    }

    // ---------------- Per-life cap ----------------

    static long paidThisLife(Player p) {
        return p.getData(ModDataAttachments.DRIFT_GIFT_PAID_LIFE.get());
    }

    static void recordPaid(Player p, long sixteenths) {
        p.setData(ModDataAttachments.DRIFT_GIFT_PAID_LIFE.get(), DriftGiftRules.afterPay(paidThisLife(p), sixteenths));
    }

    static void recordCharged(Player p, long sixteenths) {
        p.setData(ModDataAttachments.DRIFT_GIFT_PAID_LIFE.get(), DriftGiftRules.afterCharge(paidThisLife(p), sixteenths));
    }

    // ---------------- Backstop ----------------

    /**
     * Settle every stack paid to {@code player} that sits in their cursor ({@code menu}'s carried
     * stack, when given), their inventory or their backpack: charge it back and clear the mark, or, when they cannot
     * cover it, drop it at their feet still marked.
     */
    static void settleHeld(ServerPlayer player, @Nullable AbstractContainerMenu menu) {
        if (menu != null) {
            ItemStack carried = menu.getCarried();
            if (settleOne(player, carried) == DriftGiftRules.Settle.DROP) {
                menu.setCarried(ItemStack.EMPTY);
                player.drop(carried, false);
            }
        }
        settleList(player, player.getInventory().items);
        settleList(player, player.getInventory().armor);
        settleList(player, player.getInventory().offhand);
        BackpackContents.edit(player, stack -> settlePacked(player, stack));
    }

    private static void settleList(ServerPlayer player, List<ItemStack> stacks) {
        for (int i = 0; i < stacks.size(); i++) {
            ItemStack stack = stacks.get(i);
            if (settleOne(player, stack) == DriftGiftRules.Settle.DROP) {
                stacks.set(i, ItemStack.EMPTY);
                player.drop(stack, false);
            }
        }
    }

    /** {@link #settleOne} for a backpack stack, changed in place; whether it changed. */
    private static boolean settlePacked(ServerPlayer player, ItemStack stack) {
        DriftGiftRules.Settle outcome = settleOne(player, stack);
        if (outcome == DriftGiftRules.Settle.KEEP) return false;
        if (outcome == DriftGiftRules.Settle.DROP) {
            player.drop(stack.copy(), false);
            stack.setCount(0);
        }
        return true;
    }

    /** Charge for {@code stack} if it is paid to {@code player}; says what was done. */
    private static DriftGiftRules.Settle settleOne(ServerPlayer player, ItemStack stack) {
        DriftGiftTag tag = DriftGiftTag.of(stack);
        if (tag == null) return DriftGiftRules.Settle.KEEP;
        boolean mine = tag.paidTo(player.getUUID());
        long charge = tag.chargeFor(stack.getCount());
        DriftGiftRules.Settle outcome = DriftGiftRules.settle(mine, mine && DriftGiftMenu.canRepay(player, charge));
        if (outcome == DriftGiftRules.Settle.CHARGE) {
            DriftGiftMenu.chargeBack(player, charge);
            DriftGiftTag.clear(stack);
        }
        return outcome;
    }
}
