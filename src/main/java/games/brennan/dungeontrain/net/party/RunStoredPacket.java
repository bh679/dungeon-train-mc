package games.brennan.dungeontrain.net.party;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.nap.party.GuestHandOver;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.UUID;

/** Client to server: this guest's game has run {@code napId} on disk, or could not keep it. */
public record RunStoredPacket(UUID napId, boolean stored) implements CustomPacketPayload {

    public static final Type<RunStoredPacket> TYPE =
        new Type<>(ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, "party_run_stored"));

    public static final StreamCodec<FriendlyByteBuf, RunStoredPacket> STREAM_CODEC = StreamCodec.of(
        (buf, p) -> {
            buf.writeUUID(p.napId);
            buf.writeBoolean(p.stored);
        },
        buf -> new RunStoredPacket(buf.readUUID(), buf.readBoolean()));

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(RunStoredPacket packet, IPayloadContext ctx) {
        ctx.enqueueWork(() -> {
            if (ctx.player() instanceof ServerPlayer player) GuestHandOver.onStored(player, packet.napId, packet.stored);
        });
    }
}
