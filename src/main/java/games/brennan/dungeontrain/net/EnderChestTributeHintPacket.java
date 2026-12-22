package games.brennan.dungeontrain.net;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.client.EnderChestTributeHintClient;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.List;

/**
 * Server → client: the Ender Chest menu {@code containerId} may show the "?" saying where the old contents
 * went ({@link games.brennan.dungeontrain.tribute.EnderChestTributeHint}), with what the Tribute Chest holds
 * ({@code tributeItems}, its non-empty stacks in slot order) for the tooltip. The client shows it only while
 * that chest is empty.
 */
public record EnderChestTributeHintPacket(int containerId, List<ItemStack> tributeItems) implements CustomPacketPayload {

    public static final Type<EnderChestTributeHintPacket> TYPE =
        new Type<>(ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, "ender_chest_tribute_hint"));

    public static final StreamCodec<RegistryFriendlyByteBuf, EnderChestTributeHintPacket> STREAM_CODEC = StreamCodec.composite(
        ByteBufCodecs.VAR_INT, EnderChestTributeHintPacket::containerId,
        ItemStack.OPTIONAL_LIST_STREAM_CODEC, EnderChestTributeHintPacket::tributeItems,
        EnderChestTributeHintPacket::new
    );

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    /** Client-bound handler: only ever runs on the physical client. */
    public static void handle(EnderChestTributeHintPacket packet, IPayloadContext ctx) {
        ctx.enqueueWork(() -> EnderChestTributeHintClient.show(packet.containerId(), packet.tributeItems()));
    }
}
