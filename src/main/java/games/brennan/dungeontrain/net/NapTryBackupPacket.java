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
 * Client → server: Try Online Backup on the nap prompt's confirmation, so back the player up to the relay once
 * more. Answered with {@link NapBackupResultPacket}.
 */
public record NapTryBackupPacket() implements CustomPacketPayload {

    public static final Type<NapTryBackupPacket> TYPE =
        new Type<>(ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, "nap_try_backup"));

    public static final StreamCodec<FriendlyByteBuf, NapTryBackupPacket> STREAM_CODEC =
        StreamCodec.unit(new NapTryBackupPacket());

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(NapTryBackupPacket packet, IPayloadContext ctx) {
        ctx.enqueueWork(() -> {
            if (ctx.player() instanceof ServerPlayer player) NapService.onTryBackup(player);
        });
    }
}
