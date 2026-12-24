package games.brennan.dungeontrain.narrative;

import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;

import java.util.Optional;

/**
 * Marks a pending book whose community book a chiseled bookshelf has already chosen and is showing,
 * stamped via {@link DataComponents#CUSTOM_DATA}.
 *
 * <p>A marked stack already carries the chosen book's pages and title, so what a player reads off the
 * shelf is what they take. It is still pending ({@link PlayerBookPendingTag}): nobody has found it
 * yet. Two things can happen to it:</p>
 * <ul>
 *   <li>a player takes it, and it becomes theirs ({@link PendingBookPicker#claim}) unless it breaks
 *       their Kid mode or political filter ({@link #suits});</li>
 *   <li>the shelf unloads and loads again, and {@link ShelfBookLoader} picks a new book for it.</li>
 * </ul>
 *
 * <p>The mark carries everything a claim needs, because the book may have left the relay's current
 * window by the time it is taken.</p>
 */
public final class ShelfPickTag {

    /** The relay id of the book the shelf chose. Its presence is the mark. */
    public static final String NBT_ID = "dt_shelf_pick";
    public static final String NBT_KID_SAFE = "dt_shelf_pick_kid_safe";
    public static final String NBT_POLITICAL = "dt_shelf_pick_political";
    public static final String NBT_AUTHOR = "dt_shelf_pick_author";
    public static final String NBT_AUTHOR_TOKEN = "dt_shelf_pick_author_token";

    private ShelfPickTag() {}

    /** What the shelf chose: enough to judge it against a taker and to record it as found. */
    public record Pick(int id, boolean kidSafe, boolean political, String author, String authorToken) {

        public static Pick of(SharedBookPool.PoolBook book) {
            return new Pick(book.id(), book.kidSafe(), book.political(), book.author(), book.authorToken());
        }
    }

    /**
     * Whether a player may keep {@code pick}: it must be kid safe for a player in Kid mode, and not
     * political for a player with the political filter on. Nothing else is asked, so a taker other
     * than the one the shelf chose for keeps it even when it is a repeat for them.
     */
    public static boolean suits(Pick pick, boolean kidMode, boolean politicalFilter) {
        if (kidMode && !pick.kidSafe()) return false;
        return !(politicalFilter && pick.political());
    }

    /** Mark {@code stack} as showing {@code pick}, replacing any earlier mark. No-op on empty/null stacks. */
    public static void stamp(ItemStack stack, Pick pick) {
        if (stack == null || stack.isEmpty()) return;
        CustomData.update(DataComponents.CUSTOM_DATA, stack, tag -> {
            tag.putInt(NBT_ID, pick.id());
            tag.putBoolean(NBT_KID_SAFE, pick.kidSafe());
            tag.putBoolean(NBT_POLITICAL, pick.political());
            tag.putString(NBT_AUTHOR, pick.author() == null ? "" : pick.author());
            tag.putString(NBT_AUTHOR_TOKEN, pick.authorToken() == null ? "" : pick.authorToken());
        });
    }

    /** The shelf's choice on {@code stack}, or empty when it carries no mark. Safe on any stack. */
    public static Optional<Pick> read(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return Optional.empty();
        CustomData cd = stack.get(DataComponents.CUSTOM_DATA);
        if (cd == null || cd.isEmpty()) return Optional.empty();
        CompoundTag tag = cd.copyTag();
        if (!tag.contains(NBT_ID, Tag.TAG_INT)) return Optional.empty();
        return Optional.of(new Pick(tag.getInt(NBT_ID), tag.getBoolean(NBT_KID_SAFE),
                tag.getBoolean(NBT_POLITICAL), tag.getString(NBT_AUTHOR), tag.getString(NBT_AUTHOR_TOKEN)));
    }

    /** True when a shelf has chosen a book for {@code stack}. Safe on any stack. */
    public static boolean is(ItemStack stack) {
        return read(stack).isPresent();
    }

    /** Remove the mark. No-op on empty/null stacks and on stacks without it. */
    public static void clear(ItemStack stack) {
        if (stack == null || stack.isEmpty() || !is(stack)) return;
        CustomData.update(DataComponents.CUSTOM_DATA, stack, tag -> {
            tag.remove(NBT_ID);
            tag.remove(NBT_KID_SAFE);
            tag.remove(NBT_POLITICAL);
            tag.remove(NBT_AUTHOR);
            tag.remove(NBT_AUTHOR_TOKEN);
        });
    }
}
