package games.brennan.dungeontrain.command;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import games.brennan.dungeontrain.editor.review.ReviewAnswers;
import games.brennan.dungeontrain.editor.review.ReviewService;
import games.brennan.dungeontrain.editor.review.ReviewVote;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.server.level.ServerPlayer;

import java.util.function.Predicate;

/**
 * {@code /dungeontrain editor review …}: Review Builds, what its Nav tile, panels and menu run.
 *
 * <ul>
 *   <li>{@code review} starts reviewing: into a test copy of the first build awaiting approval.</li>
 *   <li>{@code review next} moves this build to the back of the queue and goes to the next.</li>
 *   <li>{@code review jump <id>} goes to one build by its relay id.</li>
 *   <li>{@code review vote up|down|super} votes on the build.</li>
 *   <li>{@code review reroll} rolls it again.</li>
 *   <li>{@code review see} and {@code review back}: to the saved template in its frame, and back.</li>
 *   <li>{@code review exit} goes back to where the player came in from.</li>
 * </ul>
 *
 * <p>A comment is free text, so it goes by {@code ReviewCommentPacket} instead.</p>
 */
public final class ReviewCommand {

    private ReviewCommand() {}

    static LiteralArgumentBuilder<CommandSourceStack> build() {
        LiteralArgumentBuilder<CommandSourceStack> vote = Commands.literal("vote");
        for (ReviewVote choice : ReviewVote.values()) {
            if (choice != ReviewVote.NONE) vote.then(step(choice.id(), player -> ReviewAnswers.vote(player, choice)));
        }
        return step("review", ReviewService::enter)
            .then(step("next", ReviewService::next))
            .then(Commands.literal("jump")
                .then(Commands.argument("id", IntegerArgumentType.integer(1))
                    .executes(ctx -> run(ctx, player ->
                        ReviewService.jump(player, IntegerArgumentType.getInteger(ctx, "id"))))))
            .then(vote)
            .then(step("reroll", ReviewService::reroll))
            .then(step("see", ReviewService::seeBuild))
            .then(step("back", ReviewService::backToTest))
            .then(step("exit", ReviewService::exit));
    }

    private static LiteralArgumentBuilder<CommandSourceStack> step(String word, Predicate<ServerPlayer> action) {
        return Commands.literal(word).executes(ctx -> run(ctx, action));
    }

    private static int run(CommandContext<CommandSourceStack> ctx, Predicate<ServerPlayer> action) {
        ServerPlayer player = EditorCommand.playerOrNull(ctx.getSource());
        return player != null && action.test(player) ? 1 : 0;
    }
}
