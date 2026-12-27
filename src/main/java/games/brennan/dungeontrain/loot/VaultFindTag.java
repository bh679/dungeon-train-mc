package games.brennan.dungeontrain.loot;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CollectionTag;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.item.ItemStack;

import java.util.LinkedHashSet;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/** Which number 1 vault find an item is, read from a stack or from anything saved that holds stacks. */
final class VaultFindTag {

    /** A number 1: its item, and the claim that names it. */
    record Find(String itemId, UUID claim) {}

    /** Deeper than any saved room or player; a guard, not a limit anything reaches. */
    private static final int MAX_DEPTH = 64;

    private VaultFindTag() {}

    static Optional<Find> of(ItemStack stack) {
        if (stack.isEmpty()) return Optional.empty();
        var serial = VaultFinds.serialOf(stack);
        if (serial.isEmpty() || serial.getAsInt() != 1) return Optional.empty();
        String itemId = BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
        return VaultFinds.claimOf(stack).map(claim -> new Find(itemId, claim));
    }

    /** Every number 1 saved anywhere in {@code saved}: a player's or a room's blocks and boxes. */
    static Set<Find> in(CompoundTag saved) {
        Set<Find> out = new LinkedHashSet<>();
        walk(saved, "", 0, out);
        return out;
    }

    /** {@code itemId} is the item the tags being walked belong to. */
    private static void walk(Tag tag, String itemId, int depth, Set<Find> out) {
        if (depth > MAX_DEPTH) return;
        if (tag instanceof CompoundTag c) {
            String id = c.contains("components", Tag.TAG_COMPOUND) && c.contains("id", Tag.TAG_STRING) ? c.getString("id") : itemId;
            CompoundTag find = c.getCompound(VaultFinds.TAG);
            if (!id.isEmpty() && find.getInt(VaultFinds.TAG_SERIAL) == 1 && find.hasUUID(VaultFinds.TAG_CLAIM)) {
                out.add(new Find(id, find.getUUID(VaultFinds.TAG_CLAIM)));
            }
            for (String key : c.getAllKeys()) walk(c.get(key), id, depth + 1, out);
        } else if (tag instanceof CollectionTag<?> list && (list.getElementType() == Tag.TAG_COMPOUND || list.getElementType() == Tag.TAG_LIST)) {
            for (Tag each : list) walk(each, itemId, depth + 1, out);
        }
    }
}
