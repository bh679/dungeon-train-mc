package games.brennan.dungeontrain.client.constellation;

import games.brennan.dungeontrain.perks.host.PerksHost;
import games.brennan.dungeontrain.perks.PerksMod;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterClientCommandsEvent;

import java.util.Locale;

/**
 * Dev builds only: {@code /dungeontrain-debug-constellation-sparks <still|inward|outward>} picks how
 * the sparks along the constellation's tear move ({@link ConstellationCrack.Flow}); with no argument
 * it says the current one. Client-side, not persisted; a restart is back on outward.
 */
@EventBusSubscriber(modid = PerksMod.MOD_ID, value = Dist.CLIENT)
public final class ConstellationSparksCommand {

    public static final String ROOT = "dungeontrain-debug-constellation-sparks";

    private ConstellationSparksCommand() {}

    @SubscribeEvent
    public static void onRegisterClientCommands(RegisterClientCommandsEvent event) {
        if (!PerksHost.get().isDevBuild()) return;
        var root = Commands.literal(ROOT).executes(ctx -> report(ctx.getSource()));
        for (ConstellationCrack.Flow flow : ConstellationCrack.Flow.values()) {
            root.then(Commands.literal(flow.name().toLowerCase(Locale.ROOT)).executes(ctx -> {
                ConstellationCrack.setFlow(flow);
                return report(ctx.getSource());
            }));
        }
        event.getDispatcher().register(root);
    }

    private static int report(CommandSourceStack source) {
        source.sendSystemMessage(Component.literal("Constellation sparks: "
            + ConstellationCrack.flow().name().toLowerCase(Locale.ROOT)).withStyle(ChatFormatting.AQUA));
        return 1;
    }
}
