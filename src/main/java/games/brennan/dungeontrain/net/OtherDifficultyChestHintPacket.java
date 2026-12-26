package games.brennan.dungeontrain.net;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.client.OtherDifficultyChestHintClient;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.Difficulty;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.List;

/**
 * Server → client: the Dungeon or Tribute Chest open as menu {@code containerId} also holds something on each
 * of {@code difficulties} ({@link games.brennan.dungeontrain.tribute.OtherDifficultyChestHint}). The client
 * says so only while the open chest is empty.
 */
public record OtherDifficultyChestHintPacket(int containerId, List<Difficulty> difficulties) implements CustomPacketPayload {

    public static final Type<OtherDifficultyChestHintPacket> TYPE =
        new Type<>(ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, "other_difficulty_chest_hint"));

    public static final StreamCodec<RegistryFriendlyByteBuf, OtherDifficultyChestHintPacket> STREAM_CODEC = StreamCodec.composite(
        ByteBufCodecs.VAR_INT, OtherDifficultyChestHintPacket::containerId,
        ByteBufCodecs.idMapper(Difficulty::byId, Difficulty::getId).apply(ByteBufCodecs.list()),
        OtherDifficultyChestHintPacket::difficulties,
        OtherDifficultyChestHintPacket::new
    );

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    /** Client-bound handler: only ever runs on the physical client. */
    public static void handle(OtherDifficultyChestHintPacket packet, IPayloadContext ctx) {
        ctx.enqueueWork(() -> OtherDifficultyChestHintClient.show(packet.containerId(), packet.difficulties()));
    }
}
