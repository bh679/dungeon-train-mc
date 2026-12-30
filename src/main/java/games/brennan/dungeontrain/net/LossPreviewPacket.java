package games.brennan.dungeontrain.net;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.client.menu.RemoteLossPreview;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.List;

/**
 * S2C: the answer to {@link LossPreviewRequestPacket}.
 *
 * @param rule       death takes everything from this player here
 * @param carried    what they carry
 * @param enderChest what their Ender Chest would lose
 * @param safe       how many older Ender Chest items stay
 */
public record LossPreviewPacket(boolean rule, List<ItemStack> carried, List<ItemStack> enderChest, int safe)
        implements CustomPacketPayload {

    public static final Type<LossPreviewPacket> TYPE =
        new Type<>(ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, "loss_preview"));

    public static final StreamCodec<RegistryFriendlyByteBuf, LossPreviewPacket> STREAM_CODEC = StreamCodec.composite(
        ByteBufCodecs.BOOL, LossPreviewPacket::rule,
        ItemStack.OPTIONAL_LIST_STREAM_CODEC, LossPreviewPacket::carried,
        ItemStack.OPTIONAL_LIST_STREAM_CODEC, LossPreviewPacket::enderChest,
        ByteBufCodecs.VAR_INT, LossPreviewPacket::safe,
        LossPreviewPacket::new
    );

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    /** Client-bound handler: only ever runs on the physical client. */
    public static void handle(LossPreviewPacket packet, IPayloadContext ctx) {
        ctx.enqueueWork(() -> RemoteLossPreview.answer(packet));
    }
}
