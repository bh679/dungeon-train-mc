package games.brennan.dungeontrain.item;

import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;

/**
 * Per-stack "rolled from loot, not yet checked against its finder" marker on a live headpiece.
 *
 * <p>{@code ContainerContentsRoller} bakes chest contents per carriage from the world seed, with no
 * player in sight, so it cannot know who will open the chest. It stamps this marker on a headpiece
 * it rolls; {@code event/LiveHeadpieceLootGate} resolves it the first time the stack reaches a
 * player's hand or inventory: a Kid with Livestreaming off gets the book the slot would otherwise
 * have held, everyone else keeps the headpiece and the marker is cleared. Same shape as
 * {@code narrative/PlayerBookPendingTag}.</p>
 */
public final class LiveHeadpiecePendingTag {

    public static final String NBT_PENDING = "dt_live_headpiece_pending";
    /**
     * A loot Live Eye that resolved to a real one but no player has taken yet. It is re-checked each
     * time a player sees it, so it turns into a TV for anyone who already holds a Live Eye. Cleared
     * once it reaches an inventory; eyes a player stores themselves never carry it.
     */
    public static final String NBT_UNCLAIMED = "dt_live_eye_unclaimed";

    private LiveHeadpiecePendingTag() {}

    /** Idempotently flag {@code stack} as awaiting its finder check. No-op on empty/null stacks. */
    public static void markPending(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return;
        CustomData.update(DataComponents.CUSTOM_DATA, stack, tag -> tag.putBoolean(NBT_PENDING, true));
    }

    /** True when {@code stack} still carries the marker. Safe on any stack. */
    public static boolean isPending(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return false;
        CustomData cd = stack.get(DataComponents.CUSTOM_DATA);
        if (cd == null || cd.isEmpty()) return false;
        CompoundTag tag = cd.copyTag();
        return tag.contains(NBT_PENDING, Tag.TAG_BYTE) && tag.getBoolean(NBT_PENDING);
    }

    /** Remove the marker once the finder check has run. No-op on empty/null stacks. */
    public static void clear(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return;
        CustomData.update(DataComponents.CUSTOM_DATA, stack, tag -> tag.remove(NBT_PENDING));
    }

    /**
     * A pending Live Eye baked while the Live Eye boost was on ({@code event/LiveEyeBoost}). Seen after the
     * boost has ended, it is a "boosted spare" and usually becomes a TV.
     */
    public static final String NBT_BOOSTED = "dt_live_eye_boosted";

    /** Flag a pending Live Eye as baked while boosted. No-op on empty/null stacks. */
    public static void markBoosted(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return;
        CustomData.update(DataComponents.CUSTOM_DATA, stack, tag -> tag.putBoolean(NBT_BOOSTED, true));
    }

    /** True when {@code stack} was baked while boosted. Safe on any stack. */
    public static boolean isBoosted(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return false;
        CustomData cd = stack.get(DataComponents.CUSTOM_DATA);
        if (cd == null || cd.isEmpty()) return false;
        CompoundTag tag = cd.copyTag();
        return tag.contains(NBT_BOOSTED, Tag.TAG_BYTE) && tag.getBoolean(NBT_BOOSTED);
    }

    /** Flag a freshly resolved loot Live Eye as not yet taken by anyone. */
    public static void markUnclaimed(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return;
        CustomData.update(DataComponents.CUSTOM_DATA, stack, tag -> tag.putBoolean(NBT_UNCLAIMED, true));
    }

    /** True when {@code stack} is a loot Live Eye no player has taken yet. Safe on any stack. */
    public static boolean isUnclaimed(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return false;
        CustomData cd = stack.get(DataComponents.CUSTOM_DATA);
        if (cd == null || cd.isEmpty()) return false;
        CompoundTag tag = cd.copyTag();
        return tag.contains(NBT_UNCLAIMED, Tag.TAG_BYTE) && tag.getBoolean(NBT_UNCLAIMED);
    }

    /**
     * A TV that a pending Live Eye aboard a drifting build became for the player who saw it. The decision
     * is only that player's, so an upload of the build writes it back as pending
     * ({@link games.brennan.dungeontrain.train.LiveEyeUploads}).
     */
    public static final String NBT_WAS_PENDING = "dt_live_eye_was_pending";

    /**
     * Note on {@code decided}, what the pending Live Eye {@code pending} became aboard a drifting build,
     * everything an upload needs to write it back as it was.
     */
    public static void rememberPending(ItemStack decided, boolean boosted) {
        if (decided == null || decided.isEmpty()) return;
        CustomData.update(DataComponents.CUSTOM_DATA, decided, tag -> {
            tag.putBoolean(NBT_WAS_PENDING, true);
            if (boosted) tag.putBoolean(NBT_BOOSTED, true);
        });
    }

    /** True when no player has taken {@code stack} since it was decided. Safe on any stack. */
    public static boolean isUntaken(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return false;
        CustomData cd = stack.get(DataComponents.CUSTOM_DATA);
        return cd != null && (cd.contains(NBT_UNCLAIMED) || cd.contains(NBT_WAS_PENDING));
    }

    /** A player took it: drop every marker of the decision, so a TV stacks. No-op on empty/null stacks. */
    public static void clearUntaken(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return;
        CustomData.update(DataComponents.CUSTOM_DATA, stack, tag -> {
            tag.remove(NBT_UNCLAIMED);
            tag.remove(NBT_WAS_PENDING);
            tag.remove(NBT_BOOSTED);
        });
    }

    /** A pending Live Eye sold by a trader to a player who may have it: real from the shelf on. */
    public static void makeReal(ItemStack stack) {
        clear(stack);
        markUnclaimed(stack);
    }
}
