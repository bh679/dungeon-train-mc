package games.brennan.dungeontrain.net.join;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.event.ServerProfiles;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ConfigurationTask;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.network.configuration.ICustomConfigurationTask;
import net.neoforged.neoforge.network.event.RegisterConfigurationTasksEvent;
import net.neoforged.neoforge.server.ServerLifecycleHooks;

import java.util.function.Consumer;

/**
 * The join handshake: before a player enters the world, the server sends its {@link ServerProfile} and
 * waits for the client's {@link JoinAnswerPacket}. Not run for the host's own connection to their own
 * world, where both sides are the same player.
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public record JoinConfigurationTask(ServerProfile profile) implements ICustomConfigurationTask {

    public static final ConfigurationTask.Type TYPE =
            new ConfigurationTask.Type(DungeonTrain.MOD_ID + ":join_profile");

    @Override
    public void run(Consumer<CustomPacketPayload> sender) {
        sender.accept(new ServerProfilePacket(profile));
    }

    @Override
    public ConfigurationTask.Type type() {
        return TYPE;
    }

    @SubscribeEvent
    public static void onRegisterTasks(RegisterConfigurationTasksEvent event) {
        if (event.getListener().getConnection().isMemoryConnection()) return;
        // Another build may not know these packets; VersionHandshake, which runs first, is refusing it.
        if (!event.getListener().hasChannel(ServerProfilePacket.TYPE)
                || !event.getListener().hasChannel(JoinAnswerPacket.TYPE)) return;
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        if (server == null) return;
        event.register(new JoinConfigurationTask(ServerProfiles.of(server)));
    }
}
