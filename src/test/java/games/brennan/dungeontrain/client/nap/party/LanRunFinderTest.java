package games.brennan.dungeontrain.client.nap.party;

import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.server.LanServerPinger;
import net.minecraft.network.chat.Component;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.MulticastSocket;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LanRunFinderTest {

    @Test
    void theRunInTheAnnouncementIsFoundAndVanillaStillReadsTheRest() {
        UUID run = UUID.randomUUID();
        String said = LanServerPinger.createPingString("Sam - World", "5000") + LanRunFinder.mark(run);
        assertTrue(LanRunFinder.announces(said, run));
        assertFalse(LanRunFinder.announces(said, UUID.randomUUID()));
        assertEquals("5000", LanServerPinger.parseAddress(said));
        assertEquals("Sam - World", LanServerPinger.parseMotd(said));
    }

    @Test
    void anAnswerAtTheLastAddressCutsTheListeningShort() {
        assertTrue(LanRunFinder.keepListening(1_900_000_000L, true));
        assertFalse(LanRunFinder.keepListening(2_100_000_000L, true));
        assertTrue(LanRunFinder.keepListening(4_900_000_000L, false));
        assertFalse(LanRunFinder.keepListening(5_100_000_000L, false));
    }

    /** Over the real network calls; skipped on a computer that can't send to its own LAN (some Macs block it). */
    @Test
    void anAnnouncedRunIsFoundOverTheNetworkAndAnotherIsNot() throws Exception {
        UUID run = UUID.randomUUID();
        InetAddress group = InetAddress.getByName(LanServerPinger.MULTICAST_GROUP);
        AtomicBoolean cancelled = new AtomicBoolean();
        CompletableFuture<String> found = new CompletableFuture<>();
        try (DatagramSocket socket = new DatagramSocket(); MulticastSocket ears = new MulticastSocket(4445)) {
            ears.setSoTimeout(1_000);
            ears.joinGroup(group);
            try {
                say(socket, group, "[MOTD]check[/MOTD]");
                ears.receive(new DatagramPacket(new byte[1024], 1024));
            } catch (IOException e) {
                Assumptions.abort("No LAN announcements here: " + e);
            }
            LanRunFinder.search(run, "", cancelled, found::complete);
            for (int i = 0; i < 20 && !found.isDone(); i++) {
                say(socket, group, LanServerPinger.createPingString("Other", "4000") + LanRunFinder.mark(UUID.randomUUID()));
                say(socket, group, LanServerPinger.createPingString("Sam", "5000") + LanRunFinder.mark(run));
                Thread.sleep(200);
            }
        }
        assertTrue(found.get(6, TimeUnit.SECONDS).endsWith(":5000"), "found " + found.getNow(null));
    }

    @Test
    void anEssentialWorldIsJoinedWithoutTestingItsAddress() throws Exception {
        String friend = UUID.randomUUID() + ".essential-sps";
        CompletableFuture<String> found = new CompletableFuture<>();
        LanRunFinder.search(UUID.randomUUID(), friend, new AtomicBoolean(), found::complete);
        assertEquals(friend, found.get(10, TimeUnit.SECONDS));
        assertFalse(LanRunFinder.isEssential("192.168.1.4:25565"));
        assertFalse(LanRunFinder.isEssential(""));
    }

    @Test
    void onlyAJoinNobodyAnsweredCountsAsUnreachable() {
        assertTrue(FriendReboard.isNoAnswer(Component.translatable("disconnect.genericReason", "ICE setup failed")));
        assertTrue(FriendReboard.isNoAnswer(ConnectScreen.UNKNOWN_HOST_MESSAGE));
        assertFalse(FriendReboard.isNoAnswer(Component.translatable("multiplayer.disconnect.not_whitelisted")));
        assertFalse(FriendReboard.isNoAnswer(Component.literal("Banned")));
    }

    private static void say(DatagramSocket socket, InetAddress group, String text) throws IOException {
        byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
        socket.send(new DatagramPacket(bytes, bytes.length, group, 4445));
    }
}
