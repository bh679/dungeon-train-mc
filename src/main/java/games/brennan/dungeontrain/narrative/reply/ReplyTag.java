package games.brennan.dungeontrain.narrative.reply;

import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;

import java.util.Optional;

/**
 * The two {@code CUSTOM_DATA} markers book replies need.
 *
 * <ul>
 *   <li><b>Chain source</b> ({@code dt_reply_root}, {@code dt_reply_root_title}) on a FOUND reply: which
 *       book its chain started from, so replying to a reply names the original, never "Re:Re:".
 *       A found book without it is a chain root itself.</li>
 *   <li><b>Draft</b> ({@code dt_reply}) on the Book and Quill the Reply button handed over: what it is
 *       a reply to. It lives on the item, so closing the editor and signing later is still a reply.
 *       The sign hook clears it from the written copy ({@link #clearDraft}).</li>
 * </ul>
 */
public final class ReplyTag {

    static final String ROOT_KEY = "dt_reply_root";
    static final String ROOT_TITLE_KEY = "dt_reply_root_title";
    static final String DRAFT_KEY = "dt_reply";

    /** What a Book and Quill is a reply to; {@code number} is the reply's place in this player's replies. */
    public record Draft(int parentId, int rootId, String rootTitle, String author, int number) {
        public Draft {
            rootTitle = rootTitle == null ? "" : rootTitle;
            author = author == null ? "" : author;
            number = Math.max(1, number);
        }

        public String title() {
            return ReplyTitle.format(rootTitle, number);
        }
    }

    /** Root of a found reply's chain. */
    public record Source(int rootId, String rootTitle) {}

    private ReplyTag() {}

    public static void stampSource(ItemStack stack, int rootId, String rootTitle) {
        if (stack == null || stack.isEmpty()) return;
        CustomData.update(DataComponents.CUSTOM_DATA, stack, tag -> {
            tag.putInt(ROOT_KEY, rootId);
            tag.putString(ROOT_TITLE_KEY, rootTitle == null ? "" : rootTitle);
        });
    }

    public static Optional<Source> readSource(ItemStack stack) {
        CompoundTag tag = tagOf(stack);
        if (tag == null || !tag.contains(ROOT_KEY, Tag.TAG_INT)) return Optional.empty();
        return Optional.of(new Source(tag.getInt(ROOT_KEY), tag.getString(ROOT_TITLE_KEY)));
    }

    public static void stampDraft(ItemStack stack, Draft draft) {
        if (stack == null || stack.isEmpty() || draft == null) return;
        CustomData.update(DataComponents.CUSTOM_DATA, stack, tag -> {
            CompoundTag d = new CompoundTag();
            d.putInt("parent", draft.parentId());
            d.putInt("root", draft.rootId());
            d.putString("rootTitle", draft.rootTitle());
            d.putString("author", draft.author());
            d.putInt("n", draft.number());
            tag.put(DRAFT_KEY, d);
        });
    }

    public static Optional<Draft> readDraft(ItemStack stack) {
        CompoundTag tag = tagOf(stack);
        if (tag == null || !tag.contains(DRAFT_KEY, Tag.TAG_COMPOUND)) return Optional.empty();
        CompoundTag d = tag.getCompound(DRAFT_KEY);
        if (!d.contains("parent", Tag.TAG_INT) || !d.contains("root", Tag.TAG_INT)) return Optional.empty();
        return Optional.of(new Draft(d.getInt("parent"), d.getInt("root"), d.getString("rootTitle"),
                d.getString("author"), d.getInt("n")));
    }

    /** The name a reply-draft Book and Quill carries: "Reply to <original>". */
    public static net.minecraft.network.chat.Component draftName(Draft draft) {
        return net.minecraft.network.chat.Component.translatable(DRAFT_NAME_KEY, draft.rootTitle());
    }

    static final String DRAFT_NAME_KEY = "item.dungeontrain.reply_draft";

    public static void clearDraft(ItemStack stack) {
        if (tagOf(stack) == null) return;
        CustomData.update(DataComponents.CUSTOM_DATA, stack, tag -> tag.remove(DRAFT_KEY));
        stack.remove(DataComponents.CUSTOM_NAME);
    }

    private static CompoundTag tagOf(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return null;
        CustomData cd = stack.get(DataComponents.CUSTOM_DATA);
        return cd == null || cd.isEmpty() ? null : cd.copyTag();
    }
}
