package games.brennan.dungeontrain.client.version;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.net.DungeonTrainNet;
import games.brennan.dungeontrain.net.handshake.HelloPacket;
import games.brennan.dungeontrain.net.handshake.HelloReplyPacket;
import games.brennan.dungeontrain.net.handshake.VersionHandshake;
import games.brennan.dungeontrain.net.handshake.VersionVerdict;
import net.minecraft.client.gui.screens.DisconnectedScreen;
import net.minecraft.client.gui.screens.Screen;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.client.gui.ModMismatchDisconnectedScreen;
import org.slf4j.Logger;

import java.util.List;

/**
 * Client half of the version handshake: answers the host's hello, and when the two builds differ
 * swaps the disconnect screen that follows for {@link VersionMismatchScreen}.
 *
 * <p>The hello arrives before anything else in the login, so the host's version is known whichever
 * way the refusal then comes: from Dungeon Train's own check, or from NeoForge's registry sync
 * when the newer build also added a block or an item. Either way the fix is the same version.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID, value = Dist.CLIENT)
public final class VersionMismatchClient {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** A refusal that comes later than this after the hello is about something else. */
    private static final long FRESH_MS = 60_000L;

    private record Pending(VersionVerdict verdict, long at) {}

    private static volatile Pending pending;

    private VersionMismatchClient() {}

    /** The host said what it runs. Returns our answer; remembers the verdict if we are about to be refused. */
    public static HelloReplyPacket onHello(HelloPacket hello) {
        String mine = VersionHandshake.localModVersion();
        VersionVerdict verdict = VersionVerdict.of(mine, DungeonTrainNet.PROTOCOL_VERSION, hello.modVersion(), hello.protocol());
        List<String> differing = List.of();
        if (verdict.matches()) {
            pending = null;
        } else {
            pending = new Pending(verdict, System.currentTimeMillis());
            differing = VersionVerdict.differing(VersionHandshake.localFingerprints(), hello.fingerprints());
            LOGGER.warn("[DungeonTrain] The host runs Dungeon Train {} and this game {}: {}. Packet files that differ: {}",
                verdict.hostVersion(), verdict.joinerVersion(), verdict.outcome(), differing);
        }
        List<String> sent = differing.size() > HelloReplyPacket.MAX_DIFFERING
            ? differing.subList(0, HelloReplyPacket.MAX_DIFFERING) : differing;
        return new HelloReplyPacket(mine, DungeonTrainNet.PROTOCOL_VERSION, List.copyOf(sent), new byte[0]);
    }

    @SubscribeEvent
    public static void onScreenOpening(ScreenEvent.Opening event) {
        Pending p = pending;
        if (p == null) return;
        Screen next = event.getNewScreen();
        if (!(next instanceof DisconnectedScreen) && !(next instanceof ModMismatchDisconnectedScreen)) return;
        pending = null;
        if (System.currentTimeMillis() - p.at() > FRESH_MS) return;
        event.setNewScreen(new VersionMismatchScreen(p.verdict()));
    }

    /** We got in after all (it cannot happen on a mismatch, but a stale verdict must not outlive a good join). */
    @SubscribeEvent
    public static void onLoggedIn(ClientPlayerNetworkEvent.LoggingIn event) {
        pending = null;
    }
}
