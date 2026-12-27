package games.brennan.dungeontrain.net.handshake;

import games.brennan.dungeontrain.net.DungeonTrainNet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.negotiation.NegotiableNetworkComponent;
import net.neoforged.neoforge.network.negotiation.NegotiatedNetworkComponent;
import net.neoforged.neoforge.network.negotiation.NegotiationResult;
import net.neoforged.neoforge.network.negotiation.NetworkComponentNegotiator;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Two builds where one has a packet type the other lacks must both get past NeoForge, so that
 * {@link VersionHandshake} is the one to refuse and can name both versions. Run against NeoForge's own
 * negotiator; that the registrar really is optional is checked by {@code protocol-version.py --check}.
 */
final class ExtraPacketNegotiationTest {

    private static final NegotiableNetworkComponent HELLO = component("version_hello", false);
    private static final NegotiableNetworkComponent SHARED = component("shared", true);
    private static final NegotiableNetworkComponent NEW = component("brand_new", true);

    private static NegotiableNetworkComponent component(String path, boolean optional) {
        return new NegotiableNetworkComponent(ResourceLocation.fromNamespaceAndPath("dungeontrain", path),
            DungeonTrainNet.WIRE_VERSION, Optional.of(PacketFlow.CLIENTBOUND), optional);
    }

    private static Set<String> agreed(NegotiationResult result) {
        return result.components().stream().map(NegotiatedNetworkComponent::id)
            .map(ResourceLocation::getPath).collect(Collectors.toSet());
    }

    @Test
    @DisplayName("a packet only one side has does not stop the join before the version check")
    void extraPacketOnEitherSide() {
        for (NegotiationResult result : List.of(
                NetworkComponentNegotiator.negotiate(List.of(HELLO, SHARED, NEW), List.of(HELLO, SHARED)),
                NetworkComponentNegotiator.negotiate(List.of(HELLO, SHARED), List.of(HELLO, SHARED, NEW)))) {
            assertTrue(result.success());
            assertEquals(Set.of("version_hello", "shared"), agreed(result));
        }
    }

    @Test
    @DisplayName("a client without the hello packet is still refused by NeoForge")
    void helloIsRequired() {
        assertFalse(NetworkComponentNegotiator.negotiate(List.of(HELLO, SHARED), List.of(SHARED)).success());
    }
}
