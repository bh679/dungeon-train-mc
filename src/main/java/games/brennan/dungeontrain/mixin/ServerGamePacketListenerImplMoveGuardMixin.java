package games.brennan.dungeontrain.mixin;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.util.ThrottledLog;
import games.brennan.dungeontrain.world.MoveSweepGuard;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Refuses a move packet whose collision sweep would make the server thread load or generate a
 * chunk, and puts the client back where the server has the player: what a dedicated server
 * already does for "moved too quickly". See {@link MoveSweepGuard} for the two player freezes
 * (17 s and 58 s) behind it.
 *
 * <p>Injected just before {@code player.move}, after vanilla's own checks. The move is worked out
 * again from the packet and the shadowed {@code lastGood} fields, with no captured locals:
 * Sable, Lithium and VanillaBackport all change this method. Both owners of the {@code move} call
 * are listed because the call compiles against {@code ServerPlayer} while the method is
 * {@code Entity}'s; exactly one matches.</p>
 *
 * <p>A packet that asks for no move (the position echo after a teleport) is dropped without a new
 * teleport, or a player sent into a chunk that is still loading would loop teleports until it
 * arrives.</p>
 */
@Mixin(ServerGamePacketListenerImpl.class)
public abstract class ServerGamePacketListenerImplMoveGuardMixin {

    @Unique
    private static final Logger DUNGEONTRAIN$LOGGER = LogUtils.getLogger();
    @Unique
    private static final ThrottledLog DUNGEONTRAIN$REFUSED_LOG = new ThrottledLog(5_000);

    @Shadow
    public ServerPlayer player;
    @Shadow
    private double lastGoodX;
    @Shadow
    private double lastGoodY;
    @Shadow
    private double lastGoodZ;

    @Shadow
    public abstract void teleport(double x, double y, double z, float yaw, float pitch);

    @Inject(
        method = "handleMovePlayer",
        at = {
            @At(value = "INVOKE",
                target = "Lnet/minecraft/server/level/ServerPlayer;move(Lnet/minecraft/world/entity/MoverType;Lnet/minecraft/world/phys/Vec3;)V"),
            @At(value = "INVOKE",
                target = "Lnet/minecraft/world/entity/Entity;move(Lnet/minecraft/world/entity/MoverType;Lnet/minecraft/world/phys/Vec3;)V")
        },
        cancellable = true)
    private void dungeontrain$refuseUnloadedSweep(ServerboundMovePlayerPacket packet, CallbackInfo ci) {
        if (!MoveSweepGuard.ENABLED) return;
        ServerPlayer mover = this.player;
        double toX = Mth.clamp(packet.getX(mover.getX()), -3.0E7, 3.0E7);
        double toY = Mth.clamp(packet.getY(mover.getY()), -2.0E7, 2.0E7);
        double toZ = Mth.clamp(packet.getZ(mover.getZ()), -3.0E7, 3.0E7);
        Vec3 delta = new Vec3(toX - this.lastGoodX, toY - this.lastGoodY, toZ - this.lastGoodZ);
        ServerChunkCache chunks = mover.serverLevel().getChunkSource();
        MoveSweepGuard.Verdict verdict = MoveSweepGuard.check(mover.getBoundingBox(), delta,
            key -> chunks.getChunkNow(ChunkPos.getX(key), ChunkPos.getZ(key)) != null);
        if (verdict == MoveSweepGuard.Verdict.ALLOW) return;

        ci.cancel();
        if (MoveSweepGuard.isStill(delta)) return;
        this.teleport(mover.getX(), mover.getY(), mover.getZ(), mover.getYRot(), mover.getXRot());
        DUNGEONTRAIN$REFUSED_LOG.record().ifPresent(count -> DUNGEONTRAIN$LOGGER.warn(
            "[DungeonTrain] Refused move for {}: {} from ({}, {}, {}) to ({}, {}, {}) in {}, sent back ({} in the last {}s)",
            mover.getName().getString(), verdict,
            dungeontrain$round(mover.getX()), dungeontrain$round(mover.getY()), dungeontrain$round(mover.getZ()),
            dungeontrain$round(toX), dungeontrain$round(toY), dungeontrain$round(toZ),
            mover.serverLevel().dimension().location(), count, DUNGEONTRAIN$REFUSED_LOG.intervalSeconds()));
    }

    @Unique
    private static String dungeontrain$round(double value) {
        return String.format(java.util.Locale.ROOT, "%.1f", value);
    }
}
