package games.brennan.dungeontrain.net;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.client.TributeChestAvailabilityTooltip;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * Server → client: for each slot of the open Tribute Chest ({@code containerId}), the first carriage whose
 * Tribute Vault pays its item out without a key, 0 for none to show. The chest borrows vanilla's chest
 * screen, which can't carry extra data slots, so this rides beside it. Sent only when it changes.
 */
public record TributeChestAvailabilityPacket(int containerId, int[] carriages) implements CustomPacketPayload {

    /** The most slots one packet carries: the chest's 27, with room to spare. */
    private static final int MAX_SLOTS = 54;

    public static final Type<TributeChestAvailabilityPacket> TYPE =
        new Type<>(ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, "tribute_chest_availability"));

    public static final StreamCodec<FriendlyByteBuf, TributeChestAvailabilityPacket> STREAM_CODEC =
        StreamCodec.of((buf, packet) -> packet.encode(buf), TributeChestAvailabilityPacket::decode);

    public TributeChestAvailabilityPacket {
        carriages = carriages.clone();
    }

    private void encode(FriendlyByteBuf buf) {
        buf.writeVarInt(containerId);
        buf.writeVarInt(carriages.length);
        for (int carriage : carriages) buf.writeVarInt(carriage);
    }

    private static TributeChestAvailabilityPacket decode(FriendlyByteBuf buf) {
        int id = buf.readVarInt();
        int size = buf.readVarInt();
        if (size < 0 || size > MAX_SLOTS) throw new IllegalArgumentException("Bad slot count " + size);
        int[] carriages = new int[size];
        for (int i = 0; i < size; i++) carriages[i] = Math.max(0, buf.readVarInt());
        return new TributeChestAvailabilityPacket(id, carriages);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(TributeChestAvailabilityPacket packet, IPayloadContext ctx) {
        ctx.enqueueWork(() -> TributeChestAvailabilityTooltip.receive(packet.containerId, packet.carriages));
    }
}
