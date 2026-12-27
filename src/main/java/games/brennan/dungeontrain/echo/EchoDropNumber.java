package games.brennan.dungeontrain.echo;

import games.brennan.dungeontrain.provenance.ItemProvenance;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;

import java.util.Optional;
import java.util.OptionalInt;
import java.util.UUID;

/**
 * The number on a piece of gear an echo dropped: 1 from the first drop of that echo anywhere, 2 from the
 * next copy of it, and so on. Kept in the item's data and shown under Shift ({@code ProvenanceTooltip}).
 *
 * <p>Like a vault find's number, it is the relay's count and arrives after the drop, so the item leaves
 * with a claim id and is numbered when the answer is in ({@link EchoDropClaims}). An item an echo drops
 * again forgets its old number first; without an answer it has none, never a guessed one.</p>
 */
public final class EchoDropNumber {

    /** {@code CUSTOM_DATA} key: {@code {claim: uuid}} while waiting, {@code {serial: int}} once numbered. */
    static final String TAG = "dungeontrain_echo_drop";
    private static final String TAG_CLAIM = "claim";
    private static final String TAG_SERIAL = "serial";

    private EchoDropNumber() {}

    /** Gear that doesn't stack: a number on anything else would stop it merging with plain copies. */
    static boolean eligible(ItemStack stack) {
        return stack.getMaxStackSize() == 1 && ItemProvenance.eligible(stack);
    }

    /** Takes the number (or the wait for one) off {@code stack}. */
    static void clear(ItemStack stack) {
        if (read(stack).isEmpty()) return;
        CustomData.update(DataComponents.CUSTOM_DATA, stack, tag -> tag.remove(TAG));
    }

    /** Marks {@code stack} as waiting for the number of {@code claim}, in place of any older one. */
    static void await(ItemStack stack, UUID claim) {
        CompoundTag drop = new CompoundTag();
        drop.putUUID(TAG_CLAIM, claim);
        write(stack, drop);
    }

    public static void stamp(ItemStack stack, int serial) {
        CompoundTag drop = new CompoundTag();
        drop.putInt(TAG_SERIAL, serial);
        write(stack, drop);
    }

    /** The claim whose number {@code stack} waits for. */
    public static Optional<UUID> pendingClaim(ItemStack stack) {
        return read(stack).filter(drop -> drop.hasUUID(TAG_CLAIM)).map(drop -> drop.getUUID(TAG_CLAIM));
    }

    public static OptionalInt serialOf(ItemStack stack) {
        return read(stack).filter(drop -> drop.contains(TAG_SERIAL))
            .map(drop -> OptionalInt.of(drop.getInt(TAG_SERIAL))).orElseGet(OptionalInt::empty);
    }

    private static Optional<CompoundTag> read(ItemStack stack) {
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        if (data == null || !data.contains(TAG)) return Optional.empty();
        return Optional.of(data.copyTag().getCompound(TAG));
    }

    private static void write(ItemStack stack, CompoundTag drop) {
        CustomData.update(DataComponents.CUSTOM_DATA, stack, tag -> tag.put(TAG, drop));
    }
}
