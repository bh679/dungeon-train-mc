package games.brennan.dungeontrain.client.nap.party;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.nap.party.LanRun;
import net.minecraft.client.Minecraft;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.server.commands.PublishCommand;
import net.minecraft.network.chat.Component;
import net.minecraft.util.HttpUtil;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import org.slf4j.Logger;

/**
 * The host reboarded a run they shared: open its new world to LAN by itself, cheats off, on the port it had
 * before when that is free, so their friends can come back.
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID, value = Dist.CLIENT)
public final class HostLanOpener {

    private static final Logger LOGGER = LogUtils.getLogger();

    private HostLanOpener() {}

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        IntegratedServer server = mc.getSingleplayerServer();
        if (server == null || mc.player == null || mc.level == null) return;
        int wanted = LanRun.takeOpening();
        if (wanted == LanRun.NOT_OPENING || server.isPublished()) return;
        int port = wanted > 0 && HttpUtil.isPortAvailable(wanted) ? wanted : HttpUtil.getAvailablePort();
        boolean open = server.publishServer(null, false, port);
        LOGGER.info("[DungeonTrain] Shared run reopened to LAN on port {}: {}", port, open);
        mc.gui.getChat().addMessage(open ? PublishCommand.getSuccessMessage(port)
            : Component.translatable("commands.publish.failed"));
        mc.updateTitle();
    }
}
