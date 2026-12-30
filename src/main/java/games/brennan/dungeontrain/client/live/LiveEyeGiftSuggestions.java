package games.brennan.dungeontrain.client.live;

import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import com.mojang.brigadier.tree.CommandNode;
import com.mojang.brigadier.tree.LiteralCommandNode;
import com.mojang.brigadier.tree.RootCommandNode;
import games.brennan.dungeontrain.cheat.HiddenCommands;

import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

/**
 * Tab completion for {@code /liveeye gift} ({@link LiveEyeGiftCommand}): typing the start of {@code liveeye}, of its
 * old name {@code offereye}, or of {@code gift} suggests the whole {@code liveeye gift}. Works on the client's
 * suggestion tree only, after NeoForge has merged the client commands into it, so what runs is unchanged.
 */
public final class LiveEyeGiftSuggestions {

    static final String SUGGESTION = LiveEyeGiftCommand.ROOT + " " + LiveEyeGiftCommand.GIFT;
    /** Words whose start suggests the command. */
    private static final List<String> WORDS =
        List.of(LiveEyeGiftCommand.ROOT, LiveEyeGiftCommand.OLD_ROOT, LiveEyeGiftCommand.GIFT);

    private LiveEyeGiftSuggestions() {}

    /**
     * Swap {@code root}'s plain {@code liveeye} for one that also answers to the other words, and stop suggesting
     * those. A server's own {@code /gift} (it has arguments, ours has none) stays. Does nothing when the command
     * isn't in the tree or Brigadier's internals can't be reached.
     */
    public static <S> void install(RootCommandNode<S> root) {
        CommandNode<S> plain = root.getChild(LiveEyeGiftCommand.ROOT);
        if (plain == null || HiddenCommands.prune(root, Set.of(LiveEyeGiftCommand.ROOT)) < 0) return;
        Node<S> node = new Node<>(plain);
        plain.getChildren().forEach(node::addChild);
        root.addChild(node);
        HiddenCommands.prune(root, Set.of(LiveEyeGiftCommand.OLD_ROOT));
        CommandNode<S> gift = root.getChild(LiveEyeGiftCommand.GIFT);
        if (gift != null && gift.getChildren().isEmpty()) HiddenCommands.prune(root, Set.of(LiveEyeGiftCommand.GIFT));
    }

    /** The {@code liveeye} literal: parses as itself, suggests {@link #SUGGESTION} for any of {@link #WORDS}. */
    private static final class Node<S> extends LiteralCommandNode<S> {

        Node(CommandNode<S> plain) {
            super(LiveEyeGiftCommand.ROOT, plain.getCommand(), plain.getRequirement(), plain.getRedirect(),
                plain.getRedirectModifier(), plain.isFork());
        }

        @Override
        public CompletableFuture<Suggestions> listSuggestions(CommandContext<S> context, SuggestionsBuilder builder) {
            String typed = builder.getRemainingLowerCase();
            return WORDS.stream().anyMatch(w -> w.startsWith(typed))
                ? builder.suggest(SUGGESTION).buildFuture() : Suggestions.empty();
        }
    }
}
