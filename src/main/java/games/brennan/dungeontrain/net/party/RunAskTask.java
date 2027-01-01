package games.brennan.dungeontrain.net.party;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.nap.NapSlot;
import games.brennan.dungeontrain.nap.party.LanRun;
import games.brennan.dungeontrain.nap.party.PartySave;
import games.brennan.dungeontrain.player.restart.PartyRestart;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ConfigurationTask;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.network.configuration.ICustomConfigurationTask;
import net.neoforged.neoforge.network.event.RegisterConfigurationTasksEvent;
import net.neoforged.neoforge.server.ServerLifecycleHooks;

import java.util.function.Consumer;

/**
 * The last login step on a LAN world, after {@code net/join/JoinConfigurationTask}: ask the guest's game for
 * the run it saved here, before their player is made. Not on a dedicated server, nor for the host.
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public record RunAskTask(RunAskPacket ask) implements ICustomConfigurationTask {

    public static final ConfigurationTask.Type TYPE = new ConfigurationTask.Type(DungeonTrain.MOD_ID + ":party_run");

    @Override
    public void run(Consumer<CustomPacketPayload> sender) {
        sender.accept(ask);
    }

    @Override
    public ConfigurationTask.Type type() {
        return TYPE;
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onRegisterTasks(RegisterConfigurationTasksEvent event) {
        if (event.getListener().getConnection().isMemoryConnection()) return;
        if (!event.getListener().hasChannel(RunAskPacket.TYPE) || !event.getListener().hasChannel(RunOfferPacket.TYPE)) return;
        if (PartySave.worldClosed()) {
            event.getListener().disconnect(PartySave.closedReason());
            return;
        }
        if (PartyRestart.closing()) {
            event.getListener().disconnect(PartyRestart.closingReason());
            return;
        }
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        LanRun run = LanRun.current();
        if (server == null || run == null) return;
        event.register(new RunAskTask(new RunAskPacket(run.runId(), NapSlot.forJoining(server))));
    }
}
