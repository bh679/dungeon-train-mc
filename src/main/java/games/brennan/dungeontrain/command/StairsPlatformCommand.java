package games.brennan.dungeontrain.command;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.ArgumentBuilder;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import games.brennan.dungeontrain.editor.StairsPlatformEditor;
import games.brennan.dungeontrain.editor.TrackPlotLocator;
import games.brennan.dungeontrain.track.variant.TrackKind;
import games.brennan.dungeontrain.track.variant.TrackVariantRegistry;
import games.brennan.dungeontrain.train.CarriageDims;
import games.brennan.dungeontrain.world.DungeonTrainWorldData;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.core.Vec3i;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

import java.util.Locale;

/**
 * {@code /dungeontrain editor tracks platform …} — resize a stairs platform plot.
 *
 * <p>Two spellings of the same settings, like the dimensional room's: bare, acting on the platform
 * plot the player is standing in, and under {@code platform variant <name>}, acting on a named one
 * (what the editor menu sends). Nothing is written to disk until {@code /dt save}.</p>
 */
final class StairsPlatformCommand {

    /** Loose parser bound; {@link TrackKind#clampSize} is the one authority, and says when it clamped. */
    private static final int ARG_MAX = 64;

    private static final SuggestionProvider<CommandSourceStack> NAMES = (ctx, builder) ->
        SharedSuggestionProvider.suggest(TrackVariantRegistry.namesFor(TrackKind.ADJUNCT_STAIRS_PLATFORM), builder);

    private StairsPlatformCommand() {}

    static LiteralArgumentBuilder<CommandSourceStack> node() {
        return settings(Commands.literal("platform"))
            .then(Commands.literal("variant")
                .then(settings(Commands.argument("platform", StringArgumentType.word()).suggests(NAMES))));
    }

    private static <T extends ArgumentBuilder<CommandSourceStack, T>> T settings(T root) {
        return root
            .then(axisNode("length", StairsPlatformEditor.Axis.LENGTH))
            .then(axisNode("width", StairsPlatformEditor.Axis.WIDTH))
            .then(axisNode("height", StairsPlatformEditor.Axis.HEIGHT))
            .then(Commands.literal("size")
                .then(Commands.argument("length", IntegerArgumentType.integer(1, ARG_MAX))
                    .then(Commands.argument("width", IntegerArgumentType.integer(1, ARG_MAX))
                        .then(Commands.argument("height", IntegerArgumentType.integer(1, ARG_MAX))
                            .executes(ctx -> runSize(ctx, new Vec3i(
                                IntegerArgumentType.getInteger(ctx, "length"),
                                IntegerArgumentType.getInteger(ctx, "height"),
                                IntegerArgumentType.getInteger(ctx, "width"))))))));
    }

    private static LiteralArgumentBuilder<CommandSourceStack> axisNode(String literal, StairsPlatformEditor.Axis axis) {
        return Commands.literal(literal)
            .then(Commands.literal("inc").executes(ctx -> runStep(ctx, axis, +1)))
            .then(Commands.literal("dec").executes(ctx -> runStep(ctx, axis, -1)))
            .then(Commands.argument("blocks", IntegerArgumentType.integer(1, ARG_MAX))
                .executes(ctx -> runAxis(ctx, axis, IntegerArgumentType.getInteger(ctx, "blocks"))));
    }

    private static int runStep(CommandContext<CommandSourceStack> ctx, StairsPlatformEditor.Axis axis, int delta) {
        CarriageDims dims = dims(ctx.getSource());
        String name = platformOf(ctx, dims);
        if (name == null) return 0;
        return runAxis(ctx, axis, axis.of(StairsPlatformEditor.sizeOf(name, dims)) + delta);
    }

    private static int runAxis(CommandContext<CommandSourceStack> ctx, StairsPlatformEditor.Axis axis, int blocks) {
        CarriageDims dims = dims(ctx.getSource());
        String name = platformOf(ctx, dims);
        if (name == null) return 0;
        Vec3i wanted = axis.with(StairsPlatformEditor.sizeOf(name, dims), blocks);
        return apply(ctx.getSource(), name, wanted, dims);
    }

    private static int runSize(CommandContext<CommandSourceStack> ctx, Vec3i wanted) {
        CarriageDims dims = dims(ctx.getSource());
        String name = platformOf(ctx, dims);
        if (name == null) return 0;
        return apply(ctx.getSource(), name, wanted, dims);
    }

    private static int apply(CommandSourceStack source, String name, Vec3i wanted, CarriageDims dims) {
        ServerLevel overworld = source.getServer().overworld();
        Vec3i applied = StairsPlatformEditor.setSize(overworld, name, wanted, dims);
        boolean clamped = !applied.equals(wanted);
        Component note = clamped
            ? Component.translatable("chat.dungeontrain.editor.stairs_platform_clamped",
                TrackKind.STAIRS_PLATFORM_MIN.getX(), TrackKind.STAIRS_PLATFORM_MAX.getX(),
                TrackKind.STAIRS_PLATFORM_MIN.getZ(), TrackKind.STAIRS_PLATFORM_MAX.getZ(),
                TrackKind.STAIRS_PLATFORM_MIN.getY(), TrackKind.STAIRS_PLATFORM_MAX.getY())
            : Component.empty();
        source.sendSuccess(() -> Component.translatable("chat.dungeontrain.editor.stairs_platform_now",
            name, applied.getX(), applied.getZ(), applied.getY(), note).withStyle(ChatFormatting.GREEN), true);
        return 1;
    }

    /** The named platform, else the platform plot the player stands in; null (with a reply) when neither. */
    private static String platformOf(CommandContext<CommandSourceStack> ctx, CarriageDims dims) {
        CommandSourceStack source = ctx.getSource();
        String named = namedArgument(ctx);
        if (named != null) {
            String lc = named.toLowerCase(Locale.ROOT);
            if (StairsPlatformEditor.exists(lc)) return lc;
            source.sendFailure(Component.translatable("chat.dungeontrain.editor.stairs_platform_unknown", named));
            return null;
        }
        if (source.getEntity() instanceof ServerPlayer player) {
            TrackPlotLocator.PlotInfo plot = TrackPlotLocator.locate(player, dims);
            if (plot != null && plot.kind() == TrackKind.ADJUNCT_STAIRS_PLATFORM) return plot.name();
        }
        source.sendFailure(Component.translatable("chat.dungeontrain.editor.stairs_platform_not_in_plot"));
        return null;
    }

    private static String namedArgument(CommandContext<CommandSourceStack> ctx) {
        try {
            return StringArgumentType.getString(ctx, "platform");
        } catch (IllegalArgumentException absent) {
            return null;
        }
    }

    private static CarriageDims dims(CommandSourceStack source) {
        return DungeonTrainWorldData.get(source.getServer().overworld()).dims();
    }
}
