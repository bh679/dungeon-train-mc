package games.brennan.dungeontrain.market;

import games.brennan.dungeontrain.trader.consign.Untradable;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentContents;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.contents.KeybindContents;
import net.minecraft.network.chat.contents.PlainTextContents;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.network.Filterable;
import net.minecraft.world.item.GameMasterBlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.BundleContents;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.item.component.WrittenBookContent;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;

/**
 * What a lot the relay handed back may bring into the world. The claim's signature says who a lot is for,
 * not what is in it, so every collected item is checked here before it is given.
 *
 * <ul>
 *   <li><b>Refused</b> (left on the relay, like a lot that can't be read): an operator-only item or an
 *       untradable one, anywhere inside it. The size cap is {@link MarketWire#decode}'s.</li>
 *   <li><b>Made harmless</b>: names, lore and written book pages keep their words and colours but lose
 *       click, hover and insertion actions, and any text the game would work out when read (selectors,
 *       scores, NBT) goes. A written book is marked resolved, so it is never worked out again.</li>
 *   <li><b>Checked</b>: every stack, and every stack inside a shulker box or bundle, goes to {@code flag}
 *       (the hacked-item check) on the copy that is given.</li>
 * </ul>
 *
 * <p>Pure apart from {@code flag}; never mutates the stack passed in.</p>
 */
public final class MarketLotCheck {

    /** The stack to give, or why the lot is refused. */
    public record Verdict(Optional<ItemStack> give, String refused) {
        static Verdict ok(ItemStack s) {
            return new Verdict(Optional.of(s), "");
        }

        static Verdict refuse(String why) {
            return new Verdict(Optional.empty(), why);
        }
    }

    private MarketLotCheck() {}

    public static Verdict screen(ItemStack stack, Consumer<ItemStack> flag) {
        if (stack == null || stack.isEmpty()) return Verdict.refuse("empty");
        Optional<String> why = refusal(stack);
        if (why.isPresent()) return Verdict.refuse(why.get());
        return Verdict.ok(clean(stack, 0, flag));
    }

    /**
     * Why {@code stack} can't be traded, or empty. Listing asks this too, so whatever lists can be
     * delivered (the size limit is shared the same way, through {@link MarketWire#encode}).
     */
    public static Optional<String> refusal(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return Optional.of("empty");
        if (Untradable.holds(stack)) return Optional.of("untradable");
        if (holdsOperatorOnly(stack, 0)) return Optional.of("operator_only");
        return Optional.empty();
    }

    /**
     * Items only an operator can get or use: command, structure and jigsaw blocks, the command block
     * minecart, the debug stick. Matches the relay's {@code OPERATOR_ONLY_IDS}.
     */
    public static boolean isOperatorOnly(ItemStack stack) {
        return stack.getItem() instanceof GameMasterBlockItem || stack.is(Items.DEBUG_STICK)
            || stack.is(Items.COMMAND_BLOCK_MINECART);
    }

    private static boolean holdsOperatorOnly(ItemStack stack, int depth) {
        if (stack.isEmpty()) return false;
        if (isOperatorOnly(stack)) return true;
        List<ItemStack> inside = MarketWire.contents(stack);
        if (inside.isEmpty()) return false;
        if (depth >= Untradable.MAX_DEPTH) return true;
        for (ItemStack s : inside) {
            if (holdsOperatorOnly(s, depth + 1)) return true;
        }
        return false;
    }

    /** A cleaned copy: text made harmless, contents cleaned, each stack handed to {@code flag}. */
    static ItemStack clean(ItemStack in, int depth, Consumer<ItemStack> flag) {
        ItemStack s = in.copy();
        Component name = s.get(DataComponents.CUSTOM_NAME);
        if (name != null) s.set(DataComponents.CUSTOM_NAME, plainText(name));
        Component itemName = s.get(DataComponents.ITEM_NAME);
        if (itemName != null) s.set(DataComponents.ITEM_NAME, plainText(itemName));
        ItemLore lore = s.get(DataComponents.LORE);
        if (lore != null) s.set(DataComponents.LORE, new ItemLore(lore.lines().stream().map(MarketLotCheck::plainText).toList()));
        WrittenBookContent book = s.get(DataComponents.WRITTEN_BOOK_CONTENT);
        if (book != null) s.set(DataComponents.WRITTEN_BOOK_CONTENT, cleanBook(book));
        ItemContainerContents container = s.get(DataComponents.CONTAINER);
        if (container != null) {
            List<ItemStack> items = container.stream()
                .map(i -> i.isEmpty() ? ItemStack.EMPTY : clean(i, depth + 1, flag)).toList();
            s.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(items));
        }
        BundleContents bundle = s.get(DataComponents.BUNDLE_CONTENTS);
        if (bundle != null) {
            List<ItemStack> items = new ArrayList<>();
            bundle.items().forEach(i -> items.add(clean(i, depth + 1, flag)));
            s.set(DataComponents.BUNDLE_CONTENTS, new BundleContents(items));
        }
        flag.accept(s);
        return s;
    }

    static WrittenBookContent cleanBook(WrittenBookContent book) {
        List<Filterable<Component>> pages = book.pages().stream().map(p -> p.map(MarketLotCheck::plainText)).toList();
        return new WrittenBookContent(book.title(), book.author(), book.generation(), pages, true);
    }

    /**
     * {@code c} with every click, hover and insertion action removed, at every depth, and any part the
     * game would work out when shown (selector, score, NBT) replaced by nothing. Words and colours stay.
     */
    public static Component plainText(Component c) {
        MutableComponent out = MutableComponent.create(contents(c.getContents()));
        out.setStyle(plainStyle(c.getStyle()));
        for (Component sibling : c.getSiblings()) out.append(plainText(sibling));
        return out;
    }

    private static ComponentContents contents(ComponentContents in) {
        if (in instanceof PlainTextContents || in instanceof KeybindContents) return in;
        if (in instanceof TranslatableContents t) {
            Object[] args = t.getArgs();
            Object[] clean = new Object[args.length];
            for (int i = 0; i < args.length; i++) {
                clean[i] = args[i] instanceof Component a ? plainText(a) : args[i];
            }
            return new TranslatableContents(t.getKey(), t.getFallback(), clean);
        }
        return PlainTextContents.EMPTY;
    }

    private static Style plainStyle(Style s) {
        return s.withClickEvent(null).withHoverEvent(null).withInsertion(null);
    }
}
