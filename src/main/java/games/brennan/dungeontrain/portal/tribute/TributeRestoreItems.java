package games.brennan.dungeontrain.portal.tribute;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Leaves out of a room being put back what its owner already has, so nothing taken out of it since the copy
 * was made is there twice ({@link TributeRoomRestore}).
 *
 * <p>Works on saved tags: every {@code {id, count, components?}} at any depth is a stack, in a chest, a box in a
 * chest, a frame or on a stand. Two are the same item when their id and components match, wear apart; what a box
 * holds is matched on its own, so a box emptied into a chest still matches. Count for count: 40 held of a room's
 * 64 leaves 24. A box goes only once nothing is left in it. An item renamed or enchanted since looks like
 * another one and stays. Pure.</p>
 */
final class TributeRestoreItems {

    /** The room's blocks without them, and how many items that was. */
    record Result(CompoundTag snapshot, int leftOut) {}

    /** Components that change by using an item, not by making it another one. */
    private static final Set<String> WEAR = Set.of("minecraft:damage", "minecraft:repair_cost");
    /** Tags whose stacks are nobody's to take: what a villager trades, what a vault or spawner is set to. */
    private static final Set<String> NOT_HELD = Set.of("Offers", "config", "normal_config", "ominous_config",
        "shared_data", "spawn_data", "SpawnData", "SpawnPotentials");
    /** Lists read by position: an emptied place stays, as an empty tag. */
    private static final Set<String> BY_POSITION = Set.of("ArmorItems", "HandItems");

    private final Map<CompoundTag, Integer> held = new HashMap<>();
    private int leftOut;

    private TributeRestoreItems() {}

    /** {@code snapshot} without what is in {@code holdings} (any saved tags). Neither is changed. */
    static Result leaveOut(CompoundTag snapshot, List<? extends Tag> holdings) {
        TributeRestoreItems items = new TributeRestoreItems();
        holdings.forEach(items::collect);
        CompoundTag out = snapshot.copy();
        if (!items.held.isEmpty()) {
            items.strip(out, "cells");
            items.strip(out, "ents");
        }
        return new Result(out, items.leftOut);
    }

    private static boolean isStack(Tag tag) {
        return tag instanceof CompoundTag c && c.contains("id", Tag.TAG_STRING) && c.contains("count", Tag.TAG_ANY_NUMERIC);
    }

    // ---- what they have --------------------------------------------------------

    private void collect(Tag tag) {
        if (isStack(tag) && ((CompoundTag) tag).getInt("count") > 0) {
            held.merge(kind((CompoundTag) tag), ((CompoundTag) tag).getInt("count"), Integer::sum);
        }
        if (tag instanceof ListTag list) {
            list.forEach(this::collect);
        } else if (tag instanceof CompoundTag c) {
            for (String key : c.getAllKeys()) if (!NOT_HELD.contains(key)) collect(c.get(key));
        }
    }

    /** What item a stack is: its id and components, without its wear and without any stack it holds. */
    private static CompoundTag kind(CompoundTag stack) {
        CompoundTag out = new CompoundTag();
        out.putString("id", stack.getString("id"));
        CompoundTag components = stack.getCompound("components").copy();
        WEAR.forEach(components::remove);
        dropStacks(components);
        if (!components.isEmpty()) out.put("components", components);
        return out;
    }

    /** Take out every stack, and every list or tag that held nothing else: an emptied box is an empty box. */
    private static void dropStacks(CompoundTag tag) {
        for (String key : List.copyOf(tag.getAllKeys())) {
            Tag child = tag.get(key);
            if (holdsStack(child) && emptied(child)) tag.remove(key);
        }
    }

    private static boolean emptied(Tag tag) {
        if (isStack(tag)) return true;
        if (tag instanceof ListTag list) {
            list.removeIf(child -> holdsStack(child) && emptied(child));
            return list.isEmpty();
        }
        CompoundTag c = (CompoundTag) tag;
        dropStacks(c);
        return c.isEmpty() || isEmptySlot(c);
    }

    private static boolean holdsStack(Tag tag) {
        if (isStack(tag)) return true;
        if (tag instanceof ListTag list) return list.stream().anyMatch(TributeRestoreItems::holdsStack);
        return tag instanceof CompoundTag c && c.getAllKeys().stream().anyMatch(k -> holdsStack(c.get(k)));
    }

    /** {@code {slot: n}}: a place in a box whose item is gone. */
    private static boolean isEmptySlot(CompoundTag c) {
        return c.size() == 1 && c.contains("slot", Tag.TAG_ANY_NUMERIC);
    }

    // ---- the room, less that ---------------------------------------------------

    /** Take what is held out of {@code parent}'s child {@code key}, and the child itself when it was all of it. */
    private void strip(CompoundTag parent, String key) {
        if (NOT_HELD.contains(key)) return;
        Tag child = parent.get(key);
        if (child instanceof ListTag list) {
            boolean had = !list.isEmpty();
            strip(list, BY_POSITION.contains(key));
            // A component may not be an empty list where the game wants something in it; a chest's Items may.
            if (had && list.isEmpty() && key.indexOf(':') >= 0) parent.remove(key);
        } else if (child instanceof CompoundTag c && isGone(c)) {
            parent.remove(key);
        }
    }

    private void strip(ListTag list, boolean byPosition) {
        for (int i = list.size() - 1; i >= 0; i--) {
            if (list.get(i) instanceof ListTag inner) {
                strip(inner, false);
            } else if (list.get(i) instanceof CompoundTag c && isGone(c)) {
                if (byPosition) list.set(i, new CompoundTag());
                else list.remove(i);
            }
        }
    }

    /** Whether nothing of {@code c} is left: a stack held in full, or a box's place whose item went. */
    private boolean isGone(CompoundTag c) {
        boolean full = isStack(c);
        for (String key : List.copyOf(c.getAllKeys())) strip(c, key);
        if (!full) return isEmptySlot(c);
        if (c.getCompound("components").isEmpty()) c.remove("components");
        if (holdsStack(c.getCompound("components"))) return false;
        int count = c.getInt("count");
        CompoundTag kind = kind(c);
        int have = Math.min(held.getOrDefault(kind, 0), count);
        if (have <= 0) return false;
        held.merge(kind, -have, Integer::sum);
        leftOut += have;
        // The same width it was saved in: a count is a byte in some tags, an int in others.
        if (have < count) c.put("count", c.get("count").getId() == Tag.TAG_BYTE
            ? net.minecraft.nbt.ByteTag.valueOf((byte) (count - have)) : net.minecraft.nbt.IntTag.valueOf(count - have));
        return have >= count;
    }
}
