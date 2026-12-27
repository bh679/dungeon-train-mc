package games.brennan.dungeontrain.train;

import games.brennan.dungeontrain.item.LiveHeadpiecePendingTag;
import games.brennan.dungeontrain.registry.ModItems;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;

/**
 * Keeps one player's Live Eye decisions out of a drifting build's upload. A pending Live Eye aboard one is
 * decided for the player who sees it ({@code event.LiveEyeContainerEvents}); until somebody takes it, the
 * relay copy gets it back as pending, so the next world decides for its own players.
 */
public final class LiveEyeUploads {

    private static final String ID = "id";
    private static final String COMPONENTS = "components";
    private static final String CUSTOM_DATA = "minecraft:custom_data";

    private LiveEyeUploads() {}

    /**
     * Every item in {@code captured}, a build's fresh capture, that was pending before a player here saw it,
     * packed ones included, written back in place as pending.
     */
    public static void restorePending(CompoundTag captured) {
        restorePending(captured, ModItems.LIVE_HEADPIECE.getId().toString());
    }

    /** As {@link #restorePending(CompoundTag)}, with the Live Eye's item id given. Pure for the tests. */
    static void restorePending(CompoundTag tag, String liveEyeId) {
        CompoundTag custom = tag.getCompound(COMPONENTS).getCompound(CUSTOM_DATA);
        if (tag.contains(ID, Tag.TAG_STRING) && custom.getBoolean(LiveHeadpiecePendingTag.NBT_WAS_PENDING)) {
            tag.putString(ID, liveEyeId);
            tag.put(COMPONENTS, pendingComponents(custom.getBoolean(LiveHeadpiecePendingTag.NBT_BOOSTED)));
            return;
        }
        for (String key : tag.getAllKeys()) restoreIn(tag.get(key), liveEyeId);
    }

    private static void restoreIn(Tag tag, String liveEyeId) {
        if (tag instanceof CompoundTag compound) restorePending(compound, liveEyeId);
        else if (tag instanceof ListTag list) list.forEach(entry -> restoreIn(entry, liveEyeId));
    }

    private static CompoundTag pendingComponents(boolean boosted) {
        CompoundTag custom = new CompoundTag();
        custom.putBoolean(LiveHeadpiecePendingTag.NBT_PENDING, true);
        if (boosted) custom.putBoolean(LiveHeadpiecePendingTag.NBT_BOOSTED, true);
        CompoundTag components = new CompoundTag();
        components.put(CUSTOM_DATA, custom);
        return components;
    }
}
