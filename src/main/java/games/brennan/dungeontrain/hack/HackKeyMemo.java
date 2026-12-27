package games.brennan.dungeontrain.hack;

import net.minecraft.world.item.ItemStack;

import java.util.HashMap;
import java.util.Map;
import java.util.function.Function;

/**
 * Item keys already worked out, by what the item is. {@link HackReports#incidentKey} reads only the item and its
 * components (never the count), so two stacks {@link ItemStack#isSameItemSameComponents alike in both} always have
 * the same key and one answer serves both. There is no "has it changed" guess: a stack whose components differ in
 * any way is a different entry and is worked out afresh.
 *
 * <p>Holds what the last finished pass saw and nothing older, so it never outgrows what one player can reach.
 * Entries keep their own copy of the stack, so changing the live one later cannot touch them. Server thread only.</p>
 */
final class HackKeyMemo {

    /** A stack compared by item and components. {@code hash} is worked out once. */
    private static final class Contents {
        private final ItemStack stack;
        private final int hash;

        Contents(ItemStack stack, int hash) {
            this.stack = stack;
            this.hash = hash;
        }

        @Override
        public boolean equals(Object o) {
            return o instanceof Contents c && hash == c.hash && ItemStack.isSameItemSameComponents(stack, c.stack);
        }

        @Override
        public int hashCode() {
            return hash;
        }
    }

    private record Known(Contents contents, String key) {}

    private final Function<ItemStack, String> keyOf;
    private Map<Contents, Known> last = new HashMap<>();
    private Map<Contents, Known> seen = new HashMap<>();

    HackKeyMemo() {
        this(HackReports::incidentKey);
    }

    /** With the key function given (tests count its calls). */
    HackKeyMemo(Function<ItemStack, String> keyOf) {
        this.keyOf = keyOf;
    }

    /** {@code stack}'s key: remembered when a stack just like it was seen this pass or the last, else worked out. */
    String keyOf(ItemStack stack) {
        Contents probe = new Contents(stack, ItemStack.hashItemAndComponents(stack));
        Known known = seen.get(probe);
        if (known != null) return known.key();
        known = last.get(probe);
        if (known == null) known = new Known(new Contents(stack.copy(), probe.hash), keyOf.apply(stack));
        seen.put(known.contents(), known);
        return known.key();
    }

    /** A pass over everything in reach is over: keep what it saw, drop the rest. */
    void endPass() {
        last = seen;
        seen = new HashMap<>();
    }

    /** How many different items are remembered from the last finished pass. */
    int size() {
        return last.size();
    }
}
