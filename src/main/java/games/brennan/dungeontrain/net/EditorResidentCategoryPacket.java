package games.brennan.dungeontrain.net;

import games.brennan.dungeontrain.DungeonTrain;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * Server → client: the editor's resident category ({@code editor.EditorStampedCategoryState}) by id,
 * {@code ""} when no category's plots stand. Sent to everyone when it changes and to each player on
 * login. The client gates the Track Stage Blocks creative tab and the Stages tab's track palette pages
 * on it being {@code "tracks"} (Tracks &amp; Tunnels).
 */
public record EditorResidentCategoryPacket(String categoryId) implements CustomPacketPayload {

    private static final int ID_MAX = 32;

    public static final Type<EditorResidentCategoryPacket> TYPE =
        new Type<>(ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, "editor_resident_category"));

    public static final StreamCodec<FriendlyByteBuf, EditorResidentCategoryPacket> STREAM_CODEC =
        StreamCodec.of((buf, packet) -> packet.encode(buf), EditorResidentCategoryPacket::decode);

    public EditorResidentCategoryPacket {
        categoryId = categoryId == null ? "" : categoryId;
    }

    public void encode(FriendlyByteBuf buf) {
        buf.writeUtf(categoryId, ID_MAX);
    }

    public static EditorResidentCategoryPacket decode(FriendlyByteBuf buf) {
        return new EditorResidentCategoryPacket(buf.readUtf(ID_MAX));
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(EditorResidentCategoryPacket packet, IPayloadContext ctx) {
        ctx.enqueueWork(() -> games.brennan.dungeontrain.client.ClientEditorCategory.set(packet.categoryId()));
    }
}
