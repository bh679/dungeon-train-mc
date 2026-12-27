package games.brennan.dungeontrain.mixin.journeymap;

import games.brennan.dungeontrain.compat.journeymap.JourneyMapRadarLock;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * The server's save guard for JourneyMap's Server Admin screen. Settings that turn the entity radar
 * on are applied only from a player who just answered DT's "Turn on (Free Play)" question (or on a
 * world that already did); anything else is re-sent to JourneyMap with the radar at None. Covers
 * every route around the client's question — see {@code cheat.JourneyMapRadarIntegrity}.
 *
 * <p>Target signature (JourneyMap 6.0.9): {@code onServerAdminSave(ServerPlayer, Integer type,
 * String json, String dimension)}.</p>
 */
@Pseudo
@Mixin(targets = "journeymap.common.network.handler.PacketHandler", remap = false)
public abstract class JmServerAdminSaveMixin {

    /** Set while the guarded copy runs, so it is not guarded twice. Server thread only. */
    @Unique
    private static boolean dungeontrain$resaving;

    @Inject(method = "onServerAdminSave", at = @At("HEAD"), cancellable = true, require = 0, remap = false)
    private void dungeontrain$guardRadar(ServerPlayer player, Integer type, String json, String dimension,
                                         CallbackInfo ci) {
        if (dungeontrain$resaving || player == null || type == null || json == null) return;
        String guarded = JourneyMapRadarLock.guardSave(player, type, json, dimension);
        if (guarded == null) return;
        ci.cancel();
        dungeontrain$resaving = true;
        try {
            ((journeymap.common.network.handler.PacketHandler) (Object) this)
                .onServerAdminSave(player, type, guarded, dimension);
        } finally {
            dungeontrain$resaving = false;
        }
    }
}
