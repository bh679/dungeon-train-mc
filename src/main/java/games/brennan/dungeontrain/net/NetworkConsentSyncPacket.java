package games.brennan.dungeontrain.net;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.event.NetworkConsentMirror;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * Client → server: seed the server's per-player network-consent mirror from the client's persisted
 * Discord Presence "use the internet?" consent, sent on login (and again if the client's consent
 * changes while connected).
 *
 * <p>The client is authoritative — the consent is a CLIENT-scope config on Discord Presence
 * ({@code DiscordPresenceClientConfig.isGranted()}), so the server can only know it if the client
 * tells it. The server keeps a per-session mirror ({@link NetworkConsentMirror}) so the community
 * shared-books contribution gate ({@link games.brennan.dungeontrain.event.SharedBookGate}) can decide,
 * when a player signs a book, whether uploading their text to the relay is permitted.</p>
 *
 * <p>Mirror of {@link ConsentSyncPacket}'s shape — a single {@code boolean} payload, its own
 * {@link Type} id under the mod namespace, and a {@link StreamCodec} built from encode/decode.</p>
 */
public record NetworkConsentSyncPacket(boolean granted) implements CustomPacketPayload {

    public static final Type<NetworkConsentSyncPacket> TYPE =
        new Type<>(ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, "network_consent_sync"));

    public static final StreamCodec<FriendlyByteBuf, NetworkConsentSyncPacket> STREAM_CODEC =
        StreamCodec.of(NetworkConsentSyncPacket::encode, NetworkConsentSyncPacket::decode);

    private static void encode(FriendlyByteBuf buf, NetworkConsentSyncPacket pkt) {
        buf.writeBoolean(pkt.granted());
    }

    private static NetworkConsentSyncPacket decode(FriendlyByteBuf buf) {
        return new NetworkConsentSyncPacket(buf.readBoolean());
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(NetworkConsentSyncPacket packet, IPayloadContext ctx) {
        ctx.enqueueWork(() -> {
            if (!(ctx.player() instanceof ServerPlayer player)) return;
            boolean wasGranted = NetworkConsentMirror.isGranted(player);
            NetworkConsentMirror.set(player, packet.granted());
            // The answer always counts, and a "no" always takes full effect. What a "yes" sets going (relay
            // calls, a look through the backups) is limited, so flipping the answer cannot repeat it for ever.
            if (packet.granted() && !PacketLimits.CONSENT_GRANTED.allow(player.getUUID())) return;
            // Login ran before this answer was known, so what it held back for it goes now, once.
            if (packet.granted() && !wasGranted) {
                games.brennan.dungeontrain.discord.WorldInfoReporter.onConsent(player);
                games.brennan.dungeontrain.advancement.AdvancementVouch.onLogin(player);
                games.brennan.dungeontrain.advancement.KeptAdvancements.recoverOnLogin(player);
            }
            games.brennan.dungeontrain.backup.RoomBackupEvents.onConsent(player, packet.granted());
            // Consent is what lets their own shelf be asked for, so warm it now: the first author
            // room planned near them can then be fitted to their own count rather than guessed.
            if (packet.granted()) {
                // Naps that woke before this was known, or while it was off, can be reported now.
                games.brennan.dungeontrain.backup.PlayerBackupSpool.napWakes().drain();
                games.brennan.dungeontrain.portal.PortalRoomAuthorLocks.prefetchSelf(player, false);
                games.brennan.dungeontrain.compat.photo.album.PlayerAlbums.onConsentSynced(player);
                // Favourite Author: login came before consent, so the follows are read from the relay now.
                games.brennan.dungeontrain.trainperks.follow.FollowService.refresh(player);
            }
        });
    }
}
