package games.brennan.dungeontrain.command;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.ArgumentBuilder;
import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.event.DeathSceneTargets;
import games.brennan.dungeontrain.net.DeathScenePacket;
import games.brennan.dungeontrain.net.DeathShotsShowPacket;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;
import org.slf4j.Logger;

import java.util.List;

/**
 * {@code /dt cinematic loop}, {@code /dt cinematic <shot>} and {@code /dt cinematic stop}: the death
 * camera's shots played on the living player, the loop as it ran after a death or one shot on repeat.
 * Sits beside the intro replay ({@code spawn} / {@code current}) under the same {@code cinematic} word.
 */
final class DeathShotsCommand {

    private static final Logger LOGGER = LogUtils.getLogger();

    private DeathShotsCommand() {}

    static ArgumentBuilder<CommandSourceStack, ?> loop() {
        return Commands.literal(DeathShotsShowPacket.LOOP).executes(ctx -> play(ctx.getSource(), DeathShotsShowPacket.LOOP));
    }

    static ArgumentBuilder<CommandSourceStack, ?> stop() {
        return Commands.literal(DeathShotsShowPacket.STOP).executes(ctx -> play(ctx.getSource(), DeathShotsShowPacket.STOP));
    }

    static ArgumentBuilder<CommandSourceStack, ?> shot() {
        return Commands.argument("shot", StringArgumentType.word())
            .suggests((ctx, builder) -> SharedSuggestionProvider.suggest(DeathShotsShowPacket.SHOT_NAMES, builder))
            .executes(ctx -> {
                String asked = StringArgumentType.getString(ctx, "shot");
                String shot = DeathShotsShowPacket.canonicalShot(asked);
                if (shot == null) {
                    ctx.getSource().sendFailure(Component.literal("No shot called " + asked + ". Shots: "
                        + String.join(", ", DeathShotsShowPacket.SHOT_NAMES)));
                    return 0;
                }
                return play(ctx.getSource(), shot);
            });
    }

    private static int play(CommandSourceStack source, String shot) {
        ServerPlayer player = source.getPlayer();
        if (player == null) {
            source.sendFailure(Component.translatable("chat.dungeontrain.save.command_must_be_run"));
            return 0;
        }
        if (!DeathShotsShowPacket.STOP.equals(shot)) {
            // The feature shot needs the carriage contents and groups near the player, as at a death.
            List<DeathScenePacket.Target> targets = DeathSceneTargets.near(player.serverLevel(), player.position());
            PacketDistributor.sendToPlayer(player,
                new DeathScenePacket(false, DeathScenePacket.NONE, DeathScenePacket.NONE, targets, null));
        }
        PacketDistributor.sendToPlayer(player, new DeathShotsShowPacket(shot));
        LOGGER.info("[DungeonTrain] /dungeontrain cinematic {} by {}", shot, player.getGameProfile().getName());
        String said = switch (shot) {
            case DeathShotsShowPacket.STOP -> "Cinematic stopped.";
            case DeathShotsShowPacket.LOOP -> "Playing the death cinematic loop. Left/Right change shot, Esc ends.";
            default -> "Playing " + shot + " on repeat. Esc ends.";
        };
        source.sendSuccess(() -> Component.literal(said), false);
        return 1;
    }
}
