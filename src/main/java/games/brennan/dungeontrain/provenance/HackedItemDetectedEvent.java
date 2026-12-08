package games.brennan.dungeontrain.provenance;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.Event;

import java.util.UUID;

/**
 * Posted on the NeoForge bus (server thread) when {@link HackSweep} first finds a hacked item in a
 * fair-play player's possession and has flagged it. Listeners (notices, reports) must not throw and
 * must not replace the stack.
 *
 * @see HackRule
 */
public final class HackedItemDetectedEvent extends Event {

    private final ServerPlayer holder;
    private final ItemStack stack;
    private final UUID itemId;
    private final HackRule.Verdict verdict;

    public HackedItemDetectedEvent(ServerPlayer holder, ItemStack stack, UUID itemId, HackRule.Verdict verdict) {
        this.holder = holder;
        this.stack = stack;
        this.itemId = itemId;
        this.verdict = verdict;
    }

    /** The fair-play player holding the item when it was found. */
    public ServerPlayer holder() {
        return holder;
    }

    /** The flagged stack, live in the holder's inventory or cursor; read only. */
    public ItemStack stack() {
        return stack;
    }

    /** The item's hacked id (its "drop once" and report key). */
    public UUID itemId() {
        return itemId;
    }

    /** Why it is hacked, whether it is absurd, and an internal detail line. */
    public HackRule.Verdict verdict() {
        return verdict;
    }
}
