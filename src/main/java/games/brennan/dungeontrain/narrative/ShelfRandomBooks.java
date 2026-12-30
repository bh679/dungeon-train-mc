package games.brennan.dungeontrain.narrative;

import games.brennan.dungeontrain.advancement.GlobalRandomBookProgress;
import games.brennan.dungeontrain.player.RunBooks;
import games.brennan.dungeontrain.registry.ModDataAttachments;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;

import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Settles the mod's own books on a chiseled bookshelf before anyone takes them.
 *
 * <p>A built-in random book a player has seen before is swapped for an unseen one when it reaches
 * their inventory ({@code NarrativeBookEvents.armHeld}). On a shelf that swap would happen after the
 * player read the title off the shelf. So {@link ShelfBookLoader} makes the same swap when the shelf
 * loads, for the nearest player, and marks the book settled; a settled book is taken as it is.</p>
 *
 * <p>Nothing is recorded as seen here. That still happens when the book is taken.</p>
 */
public final class ShelfRandomBooks {

    /** "A shelf already chose this book for its reader; do not swap it at take." */
    public static final String NBT_SETTLED = "dt_shelf_settled";

    private ShelfRandomBooks() {}

    public static void markSettled(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return;
        CustomData.update(DataComponents.CUSTOM_DATA, stack, tag -> tag.putBoolean(NBT_SETTLED, true));
    }

    /** True when a shelf has settled {@code stack}. Safe on any stack. */
    public static boolean isSettled(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return false;
        CustomData cd = stack.get(DataComponents.CUSTOM_DATA);
        if (cd == null || cd.isEmpty()) return false;
        CompoundTag tag = cd.copyTag();
        return tag.contains(NBT_SETTLED, Tag.TAG_BYTE) && tag.getBoolean(NBT_SETTLED);
    }

    /** Remove the mark. No-op on empty/null stacks and on stacks without it. */
    public static void clear(ItemStack stack) {
        if (!isSettled(stack)) return;
        CustomData.update(DataComponents.CUSTOM_DATA, stack, tag -> tag.remove(NBT_SETTLED));
    }

    /** The name a book and variant go by in a shelf's "already here" set. */
    static String key(String basename, int variantIndex) {
        return basename + "#" + variantIndex;
    }

    /**
     * Make the random book {@code stack} one {@code player} has not seen, if it is not already, and
     * mark it settled. Books already on the same shelf ({@code onShelf}, added to here) count as seen,
     * so one shelf does not show a book twice. When the player has seen everything the book stays.
     *
     * @return whether the book's content changed
     */
    static boolean settle(ServerPlayer player, ItemStack stack, Set<String> onShelf, long seed) {
        Optional<RandomBookTag.RandomBookIdentity> identity = RandomBookTag.read(stack);
        if (identity.isEmpty() || RandomBookTag.isHeld(stack)) return false;
        ServerLevel overworld = player.getServer() == null ? null : player.getServer().overworld();
        if (overworld == null) return false;
        NarrativeProgressData data = NarrativeProgressData.get(overworld);
        UUID uuid = player.getUUID();
        RunBooks met = player.getData(ModDataAttachments.PLAYER_RUN_STATE.get()).books();
        RandomBookFactory.SeenTest seenByPlayerOrShelf = (basename, variant) ->
                GlobalRandomBookProgress.hasSeen(uuid, basename, variant) || met.isNamed(basename, variant)
                        || onShelf.contains(key(basename, variant));

        RandomBookTag.RandomBookIdentity id = identity.get();
        boolean changed = false;
        if (data.hasSeenRandomBook(id.basename(), id.variantIndex())
                || seenByPlayerOrShelf.seen(id.basename(), id.variantIndex())) {
            Optional<RandomBookFactory.PickedBook> unseen =
                    RandomBookFactory.pickUnseenForPlayer(data, seenByPlayerOrShelf, seed);
            if (unseen.isPresent()) {
                RandomBookFactory.replaceStackContent(stack, unseen.get());
                id = new RandomBookTag.RandomBookIdentity(unseen.get().book().basename(), unseen.get().variantIndex());
                changed = true;
            }
        }
        onShelf.add(key(id.basename(), id.variantIndex()));
        markSettled(stack);
        return changed;
    }
}
