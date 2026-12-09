package games.brennan.dungeontrain.command;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.provenance.HackedItem;
import games.brennan.dungeontrain.provenance.HackedRegistry;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;

/**
 * {@code /dungeontrain debug hacked <mark|info|registry>}: flag the held item as hacked (dev builds
 * only), print its flag, fingerprint and id, or refetch the relay's hacked-item registry. For testing the
 * flag ({@link HackedItem}) without the detector.
 */
final class HackedDebug {

    private HackedDebug() {}

    static LiteralArgumentBuilder<CommandSourceStack> node() {
        return Commands.literal("hacked")
            .then(Commands.literal("mark").executes(ctx -> mark(ctx.getSource())))
            .then(Commands.literal("info").executes(ctx -> info(ctx.getSource())))
            .then(Commands.literal("registry").executes(ctx -> registry(ctx.getSource())));
    }

    private static int mark(CommandSourceStack source) throws CommandSyntaxException {
        if (!DungeonTrain.isDevBuild()) {
            source.sendFailure(Component.literal("dev builds only"));
            return 0;
        }
        ItemStack held = source.getPlayerOrException().getMainHandItem();
        String id = HackedItem.markHacked(held, "manual");
        source.sendSuccess(() -> Component.literal("[DT-hacked] mark id=" + id), false);
        return id == null ? 0 : 1;
    }

    private static int info(CommandSourceStack source) throws CommandSyntaxException {
        ServerPlayer player = source.getPlayerOrException();
        ItemStack held = player.getMainHandItem();
        String line = "[DT-hacked] info hacked=" + HackedItem.isHacked(held)
            + " cleared=" + HackedItem.isCleared(held)
            + " signal=" + HackedItem.hasSignal(held)
            + " fp=" + HackedItem.fingerprint(held).orElse("-")
            + " id=" + HackedItem.hackedId(held).orElse("-")
            + " flag=" + HackedItem.flag(held).map(Object::toString).orElse("-");
        source.sendSuccess(() -> Component.literal(line), false);
        return 1;
    }

    private static int registry(CommandSourceStack source) {
        HackedRegistry.refreshAsync();
        source.sendSuccess(() -> Component.literal("[DT-hacked] registry refetch started, " + HackedRegistry.size() + " cached"), false);
        return 1;
    }
}
