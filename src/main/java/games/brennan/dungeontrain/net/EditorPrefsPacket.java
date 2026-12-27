package games.brennan.dungeontrain.net;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.editor.EditorPrefs;
import games.brennan.dungeontrain.editor.EditorPrefsService;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * Client → server, once at login: the player's saved editor Settings choices as {@link EditorPrefs}
 * text, so they follow the player into this world. The choices live in a client-scope config only
 * the client can read, so a login sync is the only way the server learns them.
 *
 * <p>Sent even when empty: the server's answer ({@link EditorPrefsAckPacket}) is what tells the
 * client it may start recording changes.</p>
 */
public record EditorPrefsPacket(String text) implements CustomPacketPayload {

    public static final Type<EditorPrefsPacket> TYPE =
        new Type<>(ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, "editor_prefs"));

    public static final StreamCodec<FriendlyByteBuf, EditorPrefsPacket> STREAM_CODEC =
        StreamCodec.of(EditorPrefsPacket::encode, EditorPrefsPacket::decode);

    private static void encode(FriendlyByteBuf buf, EditorPrefsPacket pkt) {
        String text = pkt.text() == null || pkt.text().length() > EditorPrefs.MAX_LENGTH ? "" : pkt.text();
        buf.writeUtf(text, EditorPrefs.MAX_LENGTH);
    }

    private static EditorPrefsPacket decode(FriendlyByteBuf buf) {
        return new EditorPrefsPacket(buf.readUtf(EditorPrefs.MAX_LENGTH));
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(EditorPrefsPacket packet, IPayloadContext ctx) {
        ctx.enqueueWork(() -> {
            if (!(ctx.player() instanceof ServerPlayer player)) return;
            EditorPrefsService.apply(player, EditorPrefs.parse(packet.text()));
        });
    }
}
