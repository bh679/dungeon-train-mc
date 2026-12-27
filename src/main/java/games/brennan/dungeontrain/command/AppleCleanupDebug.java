package games.brennan.dungeontrain.command;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.trainperks.AppleCleanup;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;

/**
 * {@code /dungeontrain debug apples [report|seed]} (dev builds only): count the loaded train's cosmic apples,
 * shown, hidden and lying aboard ({@link AppleCleanup#report}), or put one in every container
 * ({@link AppleCleanup#seed}), so the leftover-apple cleanup can be tested over RCON, where carriage blocks
 * are out of vanilla commands' reach.
 */
final class AppleCleanupDebug {

    private AppleCleanupDebug() {}

    static LiteralArgumentBuilder<CommandSourceStack> build() {
        return Commands.literal("apples")
            .requires(src -> DungeonTrain.isDevBuild())
            .executes(ctx -> report(ctx.getSource()))
            .then(Commands.literal("report").executes(ctx -> report(ctx.getSource())))
            .then(Commands.literal("seed").executes(ctx -> {
                int n = AppleCleanup.seed(ctx.getSource().getServer());
                ctx.getSource().sendSuccess(() -> Component.literal("Seeded " + n + " apples"), false);
                return n;
            }));
    }

    private static int report(CommandSourceStack src) {
        AppleCleanup.Report r = AppleCleanup.report(src.getServer());
        src.sendSuccess(() -> Component.literal(r.toString()), false);
        return r.visible();
    }
}
