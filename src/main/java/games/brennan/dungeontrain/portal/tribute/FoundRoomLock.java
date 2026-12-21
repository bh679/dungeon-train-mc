package games.brennan.dungeontrain.portal.tribute;

import games.brennan.dungeontrain.item.CosmicAppleNbtStrip;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;

import java.util.List;
import java.util.Set;

/**
 * The second lock on a stranger's tribute room. The relay already sends an emptied copy ({@code tribute-room-clean.js});
 * this takes the same things out again as it arrives, so a fault there can't fill a chest here. Pure: works on tags.
 *
 * <ul>
 *   <li>Block data only for blocks that show something: signs, lecterns, banners, pots, frames, paintings, TVs.</li>
 *   <li>Entities: frames, paintings and armour stands only.</li>
 *   <li>Items lose everything they could hold or do.</li>
 *   <li>A photo stays only when its picture may be shown; without one its frame is empty.</li>
 * </ul>
 */
final class FoundRoomLock {

    private static final Set<String> BLOCK_DATA = Set.of("minecraft:sign", "minecraft:hanging_sign", "minecraft:lectern",
        "minecraft:banner", "minecraft:decorated_pot", "dungeontrain:photograph_frame", "fastpaintings:painting", "vista:television");
    private static final Set<String> ENTITIES = Set.of("minecraft:item_frame", "minecraft:glow_item_frame", "minecraft:painting",
        "minecraft:armor_stand", "exposure:photograph_frame", "exposure:glass_photograph_frame");
    /** What may be on an item: how it looks, and what is written on it. */
    private static final Set<String> COMPONENTS = Set.of("minecraft:custom_name", "minecraft:item_name", "minecraft:lore",
        "minecraft:written_book_content", "minecraft:writable_book_content", "minecraft:potion_contents", "minecraft:enchantments",
        "minecraft:stored_enchantments", "minecraft:enchantment_glint_override", "minecraft:trim", "minecraft:dyed_color",
        "minecraft:banner_patterns", "minecraft:base_color", "minecraft:pot_decorations", "minecraft:custom_model_data",
        "minecraft:damage", "exposure:photograph_type", "exposure:photograph_frame");
    private static final String PHOTO = "exposure:photograph_frame";
    private static final String PICTURE = "dt_album_";

    private FoundRoomLock() {}

    /** {@code snapshot} with only what a visitor may see; {@code pictures}: the hashes that may be shown. Not changed itself. */
    static CompoundTag lock(CompoundTag snapshot, Set<String> pictures) {
        CompoundTag out = CosmicAppleNbtStrip.withoutApples(snapshot).copy();
        for (Tag t : out.getList("cells", Tag.TAG_COMPOUND)) {
            CompoundTag cell = (CompoundTag) t;
            if (!cell.contains("b")) continue;
            CompoundTag data = cell.getCompound("b");
            if (!BLOCK_DATA.contains(data.getString("id"))) cell.remove("b");
            else clean(data, pictures);
        }
        ListTag ents = new ListTag();
        for (Tag t : out.getList("ents", Tag.TAG_COMPOUND)) {
            CompoundTag entity = (CompoundTag) t;
            CompoundTag data = entity.getCompound("n");
            if (!ENTITIES.contains(data.getString("id"))) continue;
            data.remove("Passengers");
            clean(data, pictures);
            ents.add(entity);
        }
        out.put("ents", ents);
        return out;
    }

    /** What is written on an item: left out of a recap, where it would be new words to check at every death. */
    private static final Set<String> WRITTEN = Set.of("minecraft:custom_name", "minecraft:item_name", "minecraft:lore",
        "minecraft:written_book_content", "minecraft:writable_book_content");

    /** {@code gear} (a recap's) with the same done to its items, and nothing written on them. */
    static CompoundTag lockGear(CompoundTag gear) {
        CompoundTag out = CosmicAppleNbtStrip.withoutApples(gear).copy();
        clean(out, Set.of());
        for (String slot : out.getAllKeys()) {
            CompoundTag parts = out.getCompound(slot).getCompound("components");
            WRITTEN.forEach(parts::remove);
        }
        return out;
    }

    /** Every item directly under {@code holder}, and in its worn and held lists. {@code Items} is always somebody's storage. */
    private static void clean(CompoundTag holder, Set<String> pictures) {
        holder.remove("Items");
        for (String key : List.copyOf(holder.getAllKeys())) {
            if (holder.get(key) instanceof CompoundTag item && isItem(item)) {
                if (!allowed(item, pictures)) holder.remove(key);
                else trim(item);
            } else if (holder.get(key) instanceof ListTag list && list.getElementType() == Tag.TAG_COMPOUND) {
                for (int i = 0; i < list.size(); i++) {
                    CompoundTag item = list.getCompound(i);
                    if (!isItem(item)) continue;
                    if (allowed(item, pictures)) trim(item);
                    else list.set(i, new CompoundTag()); // a worn or held slot keeps its place
                }
            }
        }
    }

    private static boolean isItem(CompoundTag tag) {
        return tag.contains("id", Tag.TAG_STRING) && tag.contains("count", Tag.TAG_ANY_NUMERIC);
    }

    private static boolean allowed(CompoundTag item, Set<String> pictures) {
        String id = item.getString("id");
        if (!id.equals("exposure:photograph") && !id.equals("exposure:aged_photograph")) return true;
        String picture = item.getCompound("components").getCompound(PHOTO).getString("identifier");
        return picture.startsWith(PICTURE) && pictures.contains(picture.substring(PICTURE.length()));
    }

    private static void trim(CompoundTag item) {
        if (!item.contains("components")) return;
        CompoundTag parts = item.getCompound("components");
        List.copyOf(parts.getAllKeys()).stream().filter(k -> !COMPONENTS.contains(k)).forEach(parts::remove);
    }
}
