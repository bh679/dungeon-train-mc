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
 * Dev builds only: {@code /dungeontrain-debug-constellation-clouds <day|night|off|fade|night_fade>} picks how clouds over
 * the constellation look ({@link ConstellationClouds.Look}); with no argument it says the current one.
 * Client-side, not persisted; a restart is back on night_fade.
 */
@EventBusSubscriber(modid = PerksMod.MOD_ID, value = Dist.CLIENT)
public final class ConstellationCloudsCommand {

    public static final String ROOT = "dungeontrain-debug-constellation-clouds";

    private ConstellationCloudsCommand() {}

    @SubscribeEvent
    public static void onRegisterClientCommands(RegisterClientCommandsEvent event) {
        if (!PerksHost.get().isDevBuild()) return;
        var root = Commands.literal(ROOT).executes(ctx -> report(ctx.getSource()));
        for (ConstellationClouds.Look look : ConstellationClouds.Look.values()) {
            root.then(Commands.literal(look.name().toLowerCase(Locale.ROOT)).executes(ctx -> {
                ConstellationClouds.setLook(look);
                return report(ctx.getSource());
            }));
        }
        event.getDispatcher().register(root);
    }

    private static int report(CommandSourceStack source) {
        source.sendSystemMessage(Component.literal("Constellation clouds: "
            + ConstellationClouds.look().name().toLowerCase(Locale.ROOT)).withStyle(ChatFormatting.AQUA));
        return 1;
    }
}
