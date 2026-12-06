package games.brennan.dungeontrain.net;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.client.DeathShotsShowScreen;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.List;

/**
 * Server → client: {@code /dt cinematic loop}, {@code /dt cinematic <shot>} or {@code /dt cinematic stop}.
 * Plays the death camera's shots on the living player (client {@code DeathCameraCycle#startShow}).
 * The server sends a {@link DeathScenePacket} first, so the feature shot has something to look at.
 */
public record DeathShotsShowPacket(String shot) implements CustomPacketPayload {

    public static final String LOOP = "loop";
    public static final String STOP = "stop";
    /** Max length of a shot name on the wire. */
    private static final int MAX_NAME = 32;

    /**
     * The shots {@code /dt cinematic <shot>} takes, as the client's {@code DeathCameraCycle.showShots()}
     * labels them (kept here so the server's command never loads a client class; a test keeps them equal).
     */
    public static final List<String> SHOT_NAMES = List.of(
        "spot", "carriage", "body-out",
        "W-5", "W-6", "W-7", "W-8", "W-9", "W-10",
        "side-rise", "above-back", "roof-skim", "window-out",
        "feature", "mob-arc", "eyes-forward"
    );

    public static final Type<DeathShotsShowPacket> TYPE =
        new Type<>(ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, "death_shots_show"));

    public static final StreamCodec<FriendlyByteBuf, DeathShotsShowPacket> STREAM_CODEC =
        StreamCodec.composite(ByteBufCodecs.stringUtf8(MAX_NAME), DeathShotsShowPacket::shot, DeathShotsShowPacket::new);

    /** The listed shot name in its own case, or null when {@code name} is not one. */
    public static String canonicalShot(String name) {
        for (String s : SHOT_NAMES) {
            if (s.equalsIgnoreCase(name)) return s;
        }
        return null;
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    /** Client-bound only, so the client screen reference is safe (as in {@link CinematicIntroPacket}). */
    public static void handle(DeathShotsShowPacket packet, IPayloadContext ctx) {
        ctx.enqueueWork(() -> {
            if (STOP.equals(packet.shot())) {
                DeathShotsShowScreen.close();
                return;
            }
            if (!DeathShotsShowScreen.open(packet.shot())) {
                ctx.player().displayClientMessage(
                    Component.literal("Can't play the cinematic now (dead, or no such shot)."), false);
            }
        });
    }
}
