package games.brennan.dungeontrain.narrative.reply;

import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;

/**
 * Puts ONE Book and Quill in a hand for a reply. Blank ones can stack (Archivist perk): the rest of the
 * stack stays where it was whenever there is room, and is never part of the reply.
 *
 * <p>Items are placed by slot, never with {@link Inventory#add}: that fills the held slot first, so the
 * rest would merge straight back into the reply.</p>
 */
final class ReplyHandOff {

    /** Where the reply's Book and Quill is, and what found no slot ({@link ItemStack#EMPTY} if all fit). */
    record Placed(InteractionHand hand, ItemStack leftover) {}

    private ReplyHandOff() {}

    /** {@code slot} holds the Book and Quill to use ({@link ReplyStart#findWritable}). */
    static Placed place(Inventory inv, int slot) {
        return inv.getItem(slot).getCount() > 1 ? placeFromStack(inv, slot) : placeSingle(inv, slot);
    }

    private static Placed placeSingle(Inventory inv, int slot) {
        if (slot != Inventory.SLOT_OFFHAND && slot != inv.selected) swap(inv, slot, inv.selected);
        return new Placed(handOf(slot), ItemStack.EMPTY);
    }

    private static Placed placeFromStack(Inventory inv, int slot) {
        // A stack marked as a reply by mistake: only the one taken now is a reply.
        ItemStack stack = inv.getItem(slot);
        if (ReplyTag.readDraft(stack).isPresent()) ReplyTag.clearDraft(stack);

        // The usual case: the book just read has burned, so a hand is empty and the stack never moves.
        for (int handSlot : new int[] {inv.selected, Inventory.SLOT_OFFHAND}) {
            if (inv.getItem(handSlot).isEmpty()) {
                inv.setItem(handSlot, stack.split(1));
                return new Placed(handOf(handSlot), ItemStack.EMPTY);
            }
        }

        boolean stackInHand = slot == inv.selected || slot == Inventory.SLOT_OFFHAND;
        int free = inv.getFreeSlot();
        if (!stackInHand && free >= 0) {
            inv.setItem(free, inv.getItem(inv.selected));
            inv.setItem(inv.selected, stack.split(1));
            return new Placed(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        }

        ItemStack rest = stack.split(stack.getCount() - 1);
        if (!stackInHand) swap(inv, slot, inv.selected);
        if (free < 0) return new Placed(handOf(slot), rest);
        inv.setItem(free, rest);
        return new Placed(handOf(slot), ItemStack.EMPTY);
    }

    /** The hand a Book and Quill from {@code slot} ends up in. */
    private static InteractionHand handOf(int slot) {
        return slot == Inventory.SLOT_OFFHAND ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND;
    }

    private static void swap(Inventory inv, int a, int b) {
        ItemStack moving = inv.getItem(a);
        inv.setItem(a, inv.getItem(b));
        inv.setItem(b, moving);
    }
}
