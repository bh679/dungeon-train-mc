package games.brennan.dungeontrain.net;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.nap.NapService;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * Client → server: Try Save on the nap prompt's confirmation, so back the player up to the relay once
 * more. Answered with {@link NapBackupResultPacket}.
 */
public record NapTrySavePacket() implements CustomPacketPayload {

    public static final Type<NapTrySavePacket> TYPE =
        new Type<>(ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, "nap_try_save"));

    public static final StreamCodec<FriendlyByteBuf, NapTrySavePacket> STREAM_CODEC =
        StreamCodec.unit(new NapTrySavePacket());

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(NapTrySavePacket packet, IPayloadContext ctx) {
        ctx.enqueueWork(() -> {
            if (ctx.player() instanceof ServerPlayer player) NapService.onTrySave(player);
        });
    }
}
