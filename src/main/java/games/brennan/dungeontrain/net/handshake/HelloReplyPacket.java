package games.brennan.dungeontrain.net.handshake;

import games.brennan.dungeontrain.DungeonTrain;
import io.netty.handler.codec.DecoderException;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.ArrayList;
import java.util.List;

/**
 * Client → server, the answer to {@link HelloPacket}: which Dungeon Train the joining player runs.
 *
 * <p><strong>Frozen</strong>, like the hello: {@code HelloPacketTest} holds its bytes, and anything
 * new goes in {@link #spare}.</p>
 *
 * @param modVersion the joiner's mod version
 * @param protocol   the joiner's {@code DungeonTrainNet.PROTOCOL_VERSION}; the server compares it
 * @param differing  names of the packet files whose fingerprints differ from the host's (capped);
 *                   only ever logged, since the client could say anything
 * @param spare      room for later additions; empty today
 */
public record HelloReplyPacket(String modVersion, String protocol, List<String> differing, byte[] spare)
        implements CustomPacketPayload {

    public static final Type<HelloReplyPacket> TYPE =
        new Type<>(ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, "hello_reply"));

    static final int FORMAT = 1;
    /** How many differing names a reply carries: enough to diagnose, small enough to log. */
    public static final int MAX_DIFFERING = 32;

    public static final StreamCodec<FriendlyByteBuf, HelloReplyPacket> STREAM_CODEC =
        StreamCodec.of(HelloReplyPacket::write, HelloReplyPacket::read);

    private static void write(FriendlyByteBuf buf, HelloReplyPacket p) {
        buf.writeVarInt(FORMAT);
        buf.writeUtf(p.modVersion, HelloPacket.MAX_VERSION);
        buf.writeUtf(p.protocol, HelloPacket.MAX_VERSION);
        List<String> names = p.differing.size() > MAX_DIFFERING ? p.differing.subList(0, MAX_DIFFERING) : p.differing;
        buf.writeVarInt(names.size());
        names.forEach(name -> buf.writeUtf(name, HelloPacket.MAX_NAME));
        buf.writeByteArray(p.spare);
    }

    private static HelloReplyPacket read(FriendlyByteBuf buf) {
        buf.readVarInt(); // format: every format so far reads the same way
        String modVersion = buf.readUtf(HelloPacket.MAX_VERSION);
        String protocol = buf.readUtf(HelloPacket.MAX_VERSION);
        int count = buf.readVarInt();
        if (count < 0 || count > MAX_DIFFERING) {
            throw new DecoderException("Dungeon Train hello reply: " + count + " names");
        }
        List<String> differing = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            differing.add(buf.readUtf(HelloPacket.MAX_NAME));
        }
        return new HelloReplyPacket(modVersion, protocol, List.copyOf(differing), buf.readByteArray(HelloPacket.MAX_SPARE));
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(HelloReplyPacket packet, IPayloadContext ctx) {
        VersionHandshake.onReply(packet, ctx);
    }
}
