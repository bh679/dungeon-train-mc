package games.brennan.dungeontrain.item;

import games.brennan.dungeonperks.perks.item.CosmicAppleItem;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;

import java.util.Set;
import java.util.function.Predicate;

/**
 * A saved tag with every Cosmic Apple (any {@link CosmicAppleItem} tier) taken out of it, wherever it sits:
 * chest and barrel slots, a shulker or bundle inside them, a decorated pot, an item frame, an armour stand's
 * hands, a mob's gear. Drifting carriages go through this on the way to the relay and again on the way back
 * ({@code train.CarriageBlockSnapshot#encode} / {@code #decode}), so an apple left aboard one never reaches
 * another world. The {@link CosmicAppleStrip} rule for echoes, read off saved NBT instead of live stacks.
 *
 * <p>An item is any compound with a string {@code id} naming an apple. It goes from where it sits: a key
 * holding it is removed, a list entry holding it (or the {@code {slot, item}} wrapper a container component
 * keeps it in) is removed, except in the positional equipment lists, where it becomes the empty {@code {}}
 * vanilla writes for an empty slot so the other slots don't move.</p>
 */
public final class CosmicAppleNbtStrip {

    /** Lists whose entries are slots by position, not by a {@code Slot} key. */
    private static final Set<String> POSITIONAL = Set.of("ArmorItems", "HandItems");

    private CosmicAppleNbtStrip() {}

    /**
     * {@code tag} without its Cosmic Apples: {@code tag} itself when it holds none, so callers can tell by
     * identity; otherwise a changed deep copy. Never mutates {@code tag}.
     */
    public static CompoundTag withoutApples(CompoundTag tag) {
        return without(tag, CosmicAppleNbtStrip::isAppleId);
    }

    /** {@link #withoutApples} for any item-id test (tests). */
    static CompoundTag without(CompoundTag tag, Predicate<String> isApple) {
        if (tag == null || !holds(tag, isApple)) return tag;
        CompoundTag copy = tag.copy();
        stripCompound(copy, isApple);
        return copy;
    }

    /**
     * The ids of every {@link CosmicAppleItem} tier ({@code registry.ModItems}). Matched by id, not by a
     * registry lookup, so the strip also runs where Minecraft never started: the release's
     * {@code bundledFingerprints} tool hashes shipped templates through {@code CarriageBlockSnapshot#encode}.
     * {@code CosmicAppleNbtStripTest} fails if a tier is registered without being listed here.
     */
    static final Set<String> APPLE_IDS = Set.of(
        "dungeontrain:cosmic_apple", "dungeontrain:celestial_bite", "dungeontrain:violet_core");

    /** Whether {@code item}, a saved item tag, is itself a Cosmic Apple (not one inside it). */
    public static boolean isApple(CompoundTag item) {
        return isApple(item, CosmicAppleNbtStrip::isAppleId);
    }

    private static boolean isAppleId(String id) {
        ResourceLocation key = ResourceLocation.tryParse(id);
        return key != null && APPLE_IDS.contains(key.toString());
    }

    private static boolean isApple(Tag tag, Predicate<String> isApple) {
        return tag instanceof CompoundTag c && c.contains("id", Tag.TAG_STRING) && isApple.test(c.getString("id"));
    }

    /** A container-component entry, {@code {slot, item:<apple>}}. */
    private static boolean wrapsApple(Tag tag, Predicate<String> isApple) {
        return tag instanceof CompoundTag c && c.contains("item", Tag.TAG_COMPOUND) && isApple(c.get("item"), isApple);
    }

    private static boolean holds(Tag tag, Predicate<String> isApple) {
        if (isApple(tag, isApple)) return true;
        if (tag instanceof CompoundTag c) {
            for (String key : c.getAllKeys()) if (holds(c.get(key), isApple)) return true;
        } else if (tag instanceof ListTag list) {
            for (Tag t : list) if (holds(t, isApple)) return true;
        }
        return false;
    }

    private static void stripCompound(CompoundTag tag, Predicate<String> isApple) {
        for (String key : Set.copyOf(tag.getAllKeys())) {
            Tag value = tag.get(key);
            if (isApple(value, isApple)) {
                tag.remove(key);
            } else if (value instanceof CompoundTag c) {
                stripCompound(c, isApple);
            } else if (value instanceof ListTag list) {
                stripList(list, POSITIONAL.contains(key), isApple);
            }
        }
    }

    private static void stripList(ListTag list, boolean positional, Predicate<String> isApple) {
        for (int i = list.size() - 1; i >= 0; i--) {
            Tag entry = list.get(i);
            if (isApple(entry, isApple) || wrapsApple(entry, isApple)) {
                if (positional) list.set(i, new CompoundTag());
                else list.remove(i);
            } else if (entry instanceof CompoundTag c) {
                stripCompound(c, isApple);
            } else if (entry instanceof ListTag inner) {
                stripList(inner, false, isApple);
            }
        }
    }
}
