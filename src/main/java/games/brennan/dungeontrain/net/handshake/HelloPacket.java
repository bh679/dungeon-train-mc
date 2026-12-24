package games.brennan.dungeontrain.net.handshake;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.client.version.VersionMismatchClient;
import io.netty.handler.codec.DecoderException;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Server → client, first thing in the login (configuration) phase: which Dungeon Train the host
 * runs. The client answers with {@link HelloReplyPacket}; the server lets it in only when the two
 * protocol versions are equal (see {@link VersionHandshake}).
 *
 * <p><strong>This layout is frozen.</strong> It is the one packet two different builds must both be
 * able to read, so it can never gain, lose or reorder a field: {@code HelloPacketTest} holds its
 * bytes. Anything new goes in {@link #spare}, which every build reads and skips.</p>
 *
 * @param modVersion   the host's mod version, as in {@code mods.toml} ({@code 0.2792.0})
 * @param protocol     the host's {@code DungeonTrainNet.PROTOCOL_VERSION}
 * @param fingerprints file name → hash, one per packet file; lets a refusal name what differed
 * @param spare        room for later additions; empty today
 */
public record HelloPacket(String modVersion, String protocol, Map<String, String> fingerprints, byte[] spare)
        implements CustomPacketPayload {

    public static final Type<HelloPacket> TYPE =
        new Type<>(ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, "hello"));

    static final int FORMAT = 1;
    static final int MAX_VERSION = 64;
    static final int MAX_NAME = 128;
    static final int MAX_FINGERPRINT = 16;
    static final int MAX_FINGERPRINTS = 4096;
    static final int MAX_SPARE = 8192;

    public static final StreamCodec<FriendlyByteBuf, HelloPacket> STREAM_CODEC =
        StreamCodec.of(HelloPacket::write, HelloPacket::read);

    private static void write(FriendlyByteBuf buf, HelloPacket p) {
        buf.writeVarInt(FORMAT);
        buf.writeUtf(p.modVersion, MAX_VERSION);
        buf.writeUtf(p.protocol, MAX_VERSION);
        buf.writeVarInt(p.fingerprints.size());
        p.fingerprints.forEach((name, print) -> {
            buf.writeUtf(name, MAX_NAME);
            buf.writeUtf(print, MAX_FINGERPRINT);
        });
        buf.writeByteArray(p.spare);
    }

    private static HelloPacket read(FriendlyByteBuf buf) {
        buf.readVarInt(); // format: every format so far reads the same way
        String modVersion = buf.readUtf(MAX_VERSION);
        String protocol = buf.readUtf(MAX_VERSION);
        int count = buf.readVarInt();
        if (count < 0 || count > MAX_FINGERPRINTS) {
            throw new DecoderException("Dungeon Train hello: " + count + " fingerprints");
        }
        Map<String, String> fingerprints = new LinkedHashMap<>();
        for (int i = 0; i < count; i++) {
            String name = buf.readUtf(MAX_NAME);
            fingerprints.put(name, buf.readUtf(MAX_FINGERPRINT));
        }
        return new HelloPacket(modVersion, protocol, Map.copyOf(fingerprints), buf.readByteArray(MAX_SPARE));
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    /** Client: remember what the host runs (the refusal screen needs it), then say what we run. */
    public static void handle(HelloPacket packet, IPayloadContext ctx) {
        ctx.reply(VersionMismatchClient.onHello(packet));
    }
}
