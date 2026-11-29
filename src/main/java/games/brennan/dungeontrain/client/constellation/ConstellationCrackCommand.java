package games.brennan.dungeontrain.client.constellation;

import games.brennan.dungeontrain.DungeonTrain;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterClientCommandsEvent;

/**
 * Dev builds only: {@code /dungeontrain-debug-constellation-crack <dust|stars>} picks how the glowing
 * crack bits leave once the constellation patch has opened ({@link ConstellationCrack.Exit}); with no
 * argument it says the current one. Client-side, not persisted; a restart is back on dust.
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID, value = Dist.CLIENT)
public final class ConstellationCrackCommand {

    public static final String ROOT = "dungeontrain-debug-constellation-crack";

    private ConstellationCrackCommand() {}

    @SubscribeEvent
    public static void onRegisterClientCommands(RegisterClientCommandsEvent event) {
        if (!DungeonTrain.isDevBuild()) return;
        var root = Commands.literal(ROOT).executes(ctx -> report(ctx.getSource()));
        for (ConstellationCrack.Exit exit : ConstellationCrack.Exit.values()) {
            root.then(Commands.literal(exit.name().toLowerCase(java.util.Locale.ROOT)).executes(ctx -> {
                ConstellationCrack.setExit(exit);
                return report(ctx.getSource());
            }));
        }
        event.getDispatcher().register(root);
    }

    private static int report(CommandSourceStack source) {
        source.sendSystemMessage(Component.literal("Constellation crack exit: "
            + ConstellationCrack.exit().name().toLowerCase(java.util.Locale.ROOT)).withStyle(ChatFormatting.AQUA));
        return 1;
    }
}
