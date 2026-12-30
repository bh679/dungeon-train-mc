package games.brennan.dungeontrain.net;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.chat.ChatSpawn;
import games.brennan.dungeontrain.train.chatplant.ChatPlantGrower;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * Client → server, from a streamer: someone in their Live chat sent {@code spawn}. {@code sender} tells one person
 * from another, {@code name} is shown over it (empty for no name). The server checks the player is streaming and
 * filters the name again ({@link ChatPlantGrower#onChat}).
 */
public record LiveChatSpawnPacket(String sender, String name, ChatSpawn spawn) implements CustomPacketPayload {

    public static final int MAX_TEXT = 64;

    public static final Type<LiveChatSpawnPacket> TYPE =
        new Type<>(ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, "live_chat_spawn"));

    private static final StreamCodec<ByteBuf, ChatSpawn> SPAWN = ByteBufCodecs.VAR_INT.map(
        i -> ChatSpawn.values()[Math.floorMod(i, ChatSpawn.values().length)], ChatSpawn::ordinal);

    public static final StreamCodec<ByteBuf, LiveChatSpawnPacket> STREAM_CODEC = StreamCodec.composite(
        ByteBufCodecs.stringUtf8(MAX_TEXT), LiveChatSpawnPacket::sender,
        ByteBufCodecs.stringUtf8(MAX_TEXT), LiveChatSpawnPacket::name,
        SPAWN, LiveChatSpawnPacket::spawn,
        LiveChatSpawnPacket::new);

    /** {@code text} cut to what fits, never through a surrogate pair. */
    public static String clip(String text) {
        if (text.length() <= MAX_TEXT) return text;
        return text.substring(0, Character.isHighSurrogate(text.charAt(MAX_TEXT - 1)) ? MAX_TEXT - 1 : MAX_TEXT);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(LiveChatSpawnPacket packet, IPayloadContext ctx) {
        ctx.enqueueWork(() -> {
            if (ctx.player() instanceof ServerPlayer player) ChatPlantGrower.onChat(player, packet);
        });
    }
}
