package games.brennan.dungeontrain.net.party;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.nap.NapSnapshot;
import games.brennan.dungeontrain.nap.party.GuestArrivals;
import games.brennan.dungeontrain.nap.party.PartySave;
import games.brennan.dungeontrain.nap.party.RunParts;
import net.minecraft.network.Connection;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerCommonPacketListenerImpl;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.server.ServerLifecycleHooks;
import org.slf4j.Logger;

import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;

/**
 * Client to server, answering a {@link RunAskPacket}: one part of the run this guest saved here, or a single
 * empty part when there is none. The last one lets the login go on ({@link RunAskTask}).
 */
public record RunOfferPacket(boolean first, boolean last, byte[] bytes) implements CustomPacketPayload {

    private static final Logger LOGGER = LogUtils.getLogger();

    public static final Type<RunOfferPacket> TYPE =
        new Type<>(ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, "party_run_offer"));

    public static final StreamCodec<FriendlyByteBuf, RunOfferPacket> STREAM_CODEC = StreamCodec.of(
        (buf, p) -> {
            buf.writeBoolean(p.first);
            buf.writeBoolean(p.last);
            buf.writeByteArray(p.bytes);
        },
        buf -> new RunOfferPacket(buf.readBoolean(), buf.readBoolean(), buf.readByteArray(RunParts.PART_BYTES)));

    /** Half-received runs, dropped with their connection. Server thread only. */
    private static final Map<Connection, RunParts.Incoming> PENDING = new WeakHashMap<>();

    public static RunOfferPacket none() {
        return new RunOfferPacket(true, true, new byte[0]);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(RunOfferPacket packet, IPayloadContext ctx) {
        ctx.enqueueWork(() -> {
            MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
            if (server == null || !(ctx.listener() instanceof ServerCommonPacketListenerImpl listener)) return;
            Connection connection = ctx.connection();
            if (packet.first) PENDING.put(connection, new RunParts.Incoming());
            RunParts.Incoming incoming = PENDING.get(connection);
            if (incoming == null || !incoming.add(packet.bytes)) {
                PENDING.remove(connection);
                ctx.disconnect(net.minecraft.network.chat.Component.translatable("multiplayer.disconnect.invalid_packet"));
                return;
            }
            if (!packet.last) return;
            PENDING.remove(connection);
            if (PartySave.worldClosed()) {
                ctx.disconnect(PartySave.closedReason());
                return;
            }
            UUID player = listener.getOwner().getId();
            boolean offered = !(packet.first && packet.bytes.length == 0);
            NapSnapshot run = offered ? incoming.finish() : null;
            if (offered && run == null) LOGGER.warn("[DungeonTrain] LAN run offered by {} did not read", player);
            GuestArrivals.prepare(server, player, run);
            ctx.finishCurrentTask(RunAskTask.TYPE);
        }).exceptionally(e -> {
            LOGGER.error("[DungeonTrain] LAN run could not be taken in", e);
            ctx.disconnect(net.minecraft.network.chat.Component.translatable("multiplayer.disconnect.generic"));
            return null;
        });
    }
}
