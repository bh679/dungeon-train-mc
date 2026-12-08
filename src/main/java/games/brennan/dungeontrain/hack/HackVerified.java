package games.brennan.dungeontrain.hack;

import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;

/**
 * "Hacked, Verified": Brennan approved a report of this item, so its holder may keep it (hack policy). Stored as
 * {@link #KEY} in the stack's {@code CUSTOM_DATA}, holding the relay incident id. The hacked-item label reads it
 * and turns green; trading, echoes and copies keep it because it is ordinary item data.
 */
public final class HackVerified {

    public static final String KEY = "dungeontrain_hack_verified";

    private HackVerified() {}

    public static boolean isVerified(ItemStack stack) {
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        return data != null && data.contains(KEY);
    }

    /** Mark {@code stack} verified for {@code incidentId}. No-op on an empty stack. */
    public static void mark(ItemStack stack, long incidentId) {
        if (stack == null || stack.isEmpty()) return;
        CustomData.update(DataComponents.CUSTOM_DATA, stack, tag -> tag.putLong(KEY, incidentId));
    }
}
