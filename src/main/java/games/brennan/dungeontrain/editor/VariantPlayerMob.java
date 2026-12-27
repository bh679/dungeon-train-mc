package games.brennan.dungeontrain.editor;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * Player mob rows of a block variant: the one mob row an author edits in the PlayerMob mod's own
 * screen ({@link PlayerMobRowEditSession}), and the one that may sit in a cell more than once.
 *
 * <p>A row never edited carries no data and spawns a freshly rolled player mob. An edited row
 * carries the mob as the screen left it: name, skin, gear, backpack and traits, minus everything
 * that belongs to the one stand-in the screen was opened on ({@link #cleanForRow}).</p>
 *
 * <p>No PlayerMob classes here, so the rules unit-test without the mod.</p>
 */
public final class VariantPlayerMob {

    public static final String ID = "playermob:player_mob";

    /** Marks the stand-in mob an open edit screen is attached to. Never saved into a row. */
    public static final String EDIT_TAG = "dungeontrain_row_edit";

    private static final String NBT_TAGS = "Tags";
    private static final String NBT_CUSTOM_NAME = "CustomName";

    /**
     * Saved fields that belong to one entity in one place, not to the mob an author designed:
     * identity, position, transient state, the freeze, and what it feels about mobs that only
     * existed in the editor.
     */
    private static final List<String> INSTANCE_KEYS = List.of(
        "id", "UUID", "Pos", "Motion", "Rotation", "FallDistance", "Fire", "Air", "OnGround",
        "PortalCooldown", "HurtTime", "HurtByTimestamp", "DeathTime", "Passengers", "leash",
        "SleepingX", "SleepingY", "SleepingZ", "Brain",
        "NoAI", "Silent", "Invulnerable", "PersistenceRequired",
        "Feelings");

    private VariantPlayerMob() {}

    public static boolean isPlayerMob(@Nullable ResourceLocation entityId) {
        return entityId != null && isPlayerMob(entityId.toString());
    }

    public static boolean isPlayerMob(@Nullable String entityId) {
        return ID.equals(entityId);
    }

    /**
     * The row data for a mob saved out of the edit screen: a copy of {@code saved} without the
     * {@link #INSTANCE_KEYS} and without the editor's own tags. {@code saved} is left untouched.
     */
    public static CompoundTag cleanForRow(CompoundTag saved) {
        CompoundTag out = saved.copy();
        for (String key : INSTANCE_KEYS) {
            out.remove(key);
        }
        if (out.contains(NBT_TAGS, Tag.TAG_LIST)) {
            ListTag kept = new ListTag();
            for (Tag t : out.getList(NBT_TAGS, Tag.TAG_STRING)) {
                String tag = t.getAsString();
                if (!EDIT_TAG.equals(tag) && !FrozenMobs.TAG.equals(tag)) {
                    kept.add(StringTag.valueOf(tag));
                }
            }
            if (kept.isEmpty()) out.remove(NBT_TAGS); else out.put(NBT_TAGS, kept);
        }
        return out;
    }

    /** True when saved entity data carries the {@link #EDIT_TAG}: a stand-in, never a real mob. */
    public static boolean isEditStandIn(@Nullable CompoundTag nbt) {
        if (nbt == null || !nbt.contains(NBT_TAGS, Tag.TAG_LIST)) return false;
        for (Tag t : nbt.getList(NBT_TAGS, Tag.TAG_STRING)) {
            if (EDIT_TAG.equals(t.getAsString())) return true;
        }
        return false;
    }

    /**
     * The raw {@code CustomName} of row data (a text component as JSON), or {@code null} when the
     * row has no data or no name. Parsing it into text needs registries, so callers do that.
     */
    @Nullable
    public static String customNameJson(@Nullable CompoundTag rowData) {
        if (rowData == null || !rowData.contains(NBT_CUSTOM_NAME, Tag.TAG_STRING)) return null;
        String json = rowData.getString(NBT_CUSTOM_NAME);
        return json.isEmpty() ? null : json;
    }
}
