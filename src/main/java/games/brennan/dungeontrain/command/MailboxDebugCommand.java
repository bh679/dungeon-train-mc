package games.brennan.dungeontrain.command;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.mail.DevStubMailSource;
import games.brennan.dungeontrain.mail.MailSources;
import games.brennan.dungeontrain.mail.MailboxDelivery;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

/**
 * {@code /dungeontrain debug mailbox …}: test the mailbox without the book Reply feature.
 * <ul>
 *   <li>{@code mail add <n>}: queue n made-up letters for you (dev builds: installs the stub source).</li>
 *   <li>{@code mail clear}: drop them.</li>
 *   <li>{@code place}: deliver your mailbox now (needs mail and a carriage).</li>
 *   <li>{@code clear}: take your mailbox away.</li>
 *   <li>{@code status}: the source, your unheld count and your mailbox spot.</li>
 * </ul>
 */
final class MailboxDebugCommand {

    private MailboxDebugCommand() {}

    static LiteralArgumentBuilder<CommandSourceStack> build() {
        return Commands.literal("mailbox")
            .then(Commands.literal("mail")
                .then(Commands.literal("add")
                    .then(Commands.argument("count", IntegerArgumentType.integer(1, 64))
                        .executes(ctx -> addMail(ctx.getSource(), IntegerArgumentType.getInteger(ctx, "count")))))
                .then(Commands.literal("clear").executes(ctx -> clearMail(ctx.getSource()))))
            .then(Commands.literal("place").executes(ctx -> place(ctx.getSource())))
            .then(Commands.literal("clear").executes(ctx -> clear(ctx.getSource())))
            .then(Commands.literal("status").executes(ctx -> status(ctx.getSource())));
    }

    private static int addMail(CommandSourceStack source, int count) throws CommandSyntaxException {
        ServerPlayer player = source.getPlayerOrException();
        if (!DungeonTrain.isDevBuild()) {
            source.sendFailure(Component.literal("Test mail is for dev builds only."));
            return 0;
        }
        if (MailSources.current().orElse(null) != DevStubMailSource.INSTANCE) MailSources.register(DevStubMailSource.INSTANCE);
        DevStubMailSource.INSTANCE.add(player.getUUID(), count);
        int now = DevStubMailSource.INSTANCE.count(player.getUUID());
        source.sendSuccess(() -> Component.literal("Queued " + count + " test letters (" + now + " waiting)."), false);
        return now;
    }

    private static int clearMail(CommandSourceStack source) throws CommandSyntaxException {
        ServerPlayer player = source.getPlayerOrException();
        DevStubMailSource.INSTANCE.clear(player.getUUID());
        source.sendSuccess(() -> Component.literal("Test letters cleared."), false);
        return 1;
    }

    private static int place(CommandSourceStack source) throws CommandSyntaxException {
        ServerPlayer player = source.getPlayerOrException();
        MailboxDelivery.remove(player);
        boolean ok = MailboxDelivery.deliver(player, true);
        if (ok) source.sendSuccess(() -> Component.literal("Mailbox delivered."), false);
        else source.sendFailure(Component.literal("No mailbox: not on a carriage, or no room nearby."));
        return ok ? 1 : 0;
    }

    private static int clear(CommandSourceStack source) throws CommandSyntaxException {
        MailboxDelivery.remove(source.getPlayerOrException());
        source.sendSuccess(() -> Component.literal("Mailbox removed."), false);
        return 1;
    }

    private static int status(CommandSourceStack source) throws CommandSyntaxException {
        ServerPlayer player = source.getPlayerOrException();
        String src = MailSources.current().map(s -> s.getClass().getSimpleName()).orElse("none");
        boolean has = MailSources.hasUnheldMail(player);
        String spot = MailboxDelivery.describe(player);
        source.sendSuccess(() -> Component.literal("Mail source: " + src + ", unheld mail: " + has + ", mailbox: " + spot), false);
        return has ? 1 : 0;
    }
}
