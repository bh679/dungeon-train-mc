package games.brennan.dungeontrain.archivebot;

import dev.ryanhcode.sable.sublevel.SubLevel;
import games.brennan.dungeontrain.ship.sable.CarriageFrame;
import games.brennan.dungeontrain.ship.sable.OnPosFallback;
import games.brennan.dungeontrain.ship.sable.SableEntityCarry;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.lang.ref.WeakReference;

/**
 * The block space an Archive Bot reads: its carriage's plot when Sable carries it, otherwise the
 * world. On a moving carriage the world block beside a mob is the air above the track (the deck
 * lives in the plot), so every block the bot looks for is found and kept in plot coordinates and only
 * turned into a world point when it walks or looks there.
 *
 * <p>Holds its carriage weakly: once the carriage retires the frame reports itself gone and the bot
 * drops whatever it was heading for.</p>
 */
final class ArchiveBotFrame {

    @Nullable
    private final WeakReference<SubLevel> carriage;

    private ArchiveBotFrame(@Nullable SubLevel carriage) {
        this.carriage = carriage == null ? null : new WeakReference<>(carriage);
    }

    /** The frame {@code entity} stands in right now. */
    static ArchiveBotFrame of(Entity entity) {
        SubLevel sub = SableEntityCarry.carrier(entity);
        return new ArchiveBotFrame(sub == null || sub.isRemoved() ? null : sub);
    }

    /** Whether this is a carriage frame (as opposed to plain world space). */
    boolean onCarriage() {
        return carriage != null;
    }

    /** False once the carriage this frame was taken on has gone. World frames never go. */
    boolean valid() {
        if (carriage == null) return true;
        SubLevel sub = carriage.get();
        return sub != null && !sub.isRemoved();
    }

    /** Whether {@code entity} is still standing in this same frame. */
    boolean sameAs(ArchiveBotFrame other) {
        if (carriage == null || other.carriage == null) return carriage == other.carriage;
        return carriage.get() == other.carriage.get();
    }

    /** The frame block holding the world point ({@code x}, {@code feetY}, {@code z}). */
    BlockPos blockAt(double x, double feetY, double z) {
        SubLevel sub = live();
        if (sub == null) return BlockPos.containing(x, feetY, z);
        return CarriageFrame.localBlockAt(x, feetY, z, sub.logicalPose()::transformPositionInverse);
    }

    /** The world position of a frame point, or {@code null} once the carriage has gone. */
    @Nullable
    Vec3 toWorld(double x, double y, double z) {
        if (carriage == null) return new Vec3(x, y, z);
        SubLevel sub = live();
        return sub == null ? null : CarriageFrame.worldPointOf(x, y, z, sub.logicalPose()::transformPosition);
    }

    /**
     * The frame point at the world point {@code world}, or {@code null} once the carriage has gone.
     * Off the train the two are the same.
     */
    @Nullable
    Vec3 toFrame(Vec3 world) {
        if (carriage == null) return world;
        SubLevel sub = live();
        return sub == null ? null : sub.logicalPose().transformPositionInverse(world);
    }

    /** True when the chunk holding the frame block is loaded; never loads one. */
    static boolean loaded(ServerLevel level, BlockPos pos) {
        return OnPosFallback.chunkLoadedFor(pos, key -> level.getChunkSource().getChunkNow(
            net.minecraft.world.level.ChunkPos.getX(key), net.minecraft.world.level.ChunkPos.getZ(key)) != null);
    }

    @Nullable
    private SubLevel live() {
        if (carriage == null) return null;
        SubLevel sub = carriage.get();
        return sub == null || sub.isRemoved() ? null : sub;
    }
}
