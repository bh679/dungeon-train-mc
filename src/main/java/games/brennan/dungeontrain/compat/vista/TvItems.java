package games.brennan.dungeontrain.compat.vista;

import games.brennan.dungeontrain.registry.ModDataComponents;
import net.mehvahdjukaar.vista.common.tv.TVBlock;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

/**
 * A Vista TV as an item in the hand: a portable set. Right-click switches it on and off
 * ({@code client/live/HeldTvToggleClient} → {@code net/TvHeldTogglePacket}); while on, the live feed
 * plays on its screen face ({@code mixin/vista/TvItemRendererMixin} → {@code client/live/HeldTvScreen}),
 * and placing it puts the block down switched on ({@code mixin/vista/TVBlockMixin}).
 *
 * <p>The on/off state is the {@link ModDataComponents#TV_ON} component; {@link #withOn} returns a
 * copy, the given stack is never changed.</p>
 */
public final class TvItems {

    private TvItems() {}

    /** Any Vista TV item (the block behind it is a {@link TVBlock}). */
    public static boolean isTv(ItemStack stack) {
        return !stack.isEmpty() && stack.getItem() instanceof BlockItem bi && bi.getBlock() instanceof TVBlock;
    }

    public static boolean isOn(ItemStack stack) {
        return isTv(stack) && Boolean.TRUE.equals(stack.get(ModDataComponents.TV_ON.get()));
    }

    /** The stream this TV remembers: 1 or 2, or 0 for none ({@link ModDataComponents#TV_STREAM}). */
    public static int stream(ItemStack stack) {
        Integer v = isTv(stack) ? stack.get(ModDataComponents.TV_STREAM.get()) : null;
        return v == null ? 0 : v;
    }

    /** A copy of {@code stack} remembering {@code stream} (1 or 2); 0 forgets. The given stack is never changed. */
    public static ItemStack withStream(ItemStack stack, int stream) {
        ItemStack copy = stack.copy();
        if (stream == 1 || stream == 2) copy.set(ModDataComponents.TV_STREAM.get(), stream);
        else copy.remove(ModDataComponents.TV_STREAM.get());
        return copy;
    }

    /** A copy of {@code stack} switched {@code on}; off is the absence of the component. */
    public static ItemStack withOn(ItemStack stack, boolean on) {
        ItemStack copy = stack.copy();
        if (on) copy.set(ModDataComponents.TV_ON.get(), Boolean.TRUE);
        else copy.remove(ModDataComponents.TV_ON.get());
        return copy;
    }

    /** Whether a shift-click ends here, leaving the rest of the stack in its slot: it just put a TV on a bare head. */
    public static boolean stopsAfterWearing(boolean isTv, boolean headWasEmpty, boolean headNowFilled) {
        return isTv && headWasEmpty && headNowFilled;
    }

    /**
     * Which hand a right-click toggles, or null when the click is an ordinary use: the main hand
     * when it holds a TV; the offhand when the main hand is empty and the offhand holds one. A sword
     * in the main hand with a TV in the offhand still does what the sword does.
     */
    @Nullable
    public static InteractionHand toggleHand(ItemStack main, ItemStack off) {
        return toggleHand(isTv(main), main.isEmpty(), isTv(off));
    }

    /** The rule of {@link #toggleHand(ItemStack, ItemStack)} on bare facts, for tests. */
    @Nullable
    static InteractionHand toggleHand(boolean mainIsTv, boolean mainEmpty, boolean offIsTv) {
        if (mainIsTv) return InteractionHand.MAIN_HAND;
        if (mainEmpty && offIsTv) return InteractionHand.OFF_HAND;
        return null;
    }
}
