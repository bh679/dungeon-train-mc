package games.brennan.dungeontrain.event;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.ship.PlotWorldPositions;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CampfireBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Off for now ({@link #BURNS_OUT}). A soul campfire goes out once it has healed {@link #HEAL_LIMIT} health in total, whoever it
 * healed. Relighting it starts a fresh allowance.
 *
 * <p>Only health actually restored counts. The running total lives in the campfire's block entity,
 * so it is saved with the block and travels with the carriage. Server thread only.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class SoulCampfireBurnout {

    /** Whether soul campfires run out at all. Off: nothing is counted and no fire goes out. */
    private static final boolean BURNS_OUT = false;
    /** 15 hearts: one and a half full heals of an ordinary player. */
    static final float HEAL_LIMIT = 30.0F;
    /** Block entity key holding the health this campfire has restored since it was last spent. */
    static final String HEALED_KEY = "dungeontrain:soul_campfire_healed";

    /** The campfire each player's next warmth heal comes from. */
    private static final Map<UUID, GlobalPos> WARMED_BY = new HashMap<>();

    private SoulCampfireBurnout() {}

    /** The campfire at {@code pos} (a world or carriage plot position) is about to heal {@code player}. */
    static void warmedBy(ServerPlayer player, ServerLevel level, BlockPos pos) {
        if (!BURNS_OUT) return;
        WARMED_BY.put(player.getUUID(), GlobalPos.of(level.dimension(), pos.immutable()));
    }

    /**
     * A warmth heal restored {@code restored} health to {@code player}. Each scan grants one heal, so
     * the campfire is forgotten here: warmth from anywhere else never spends a fire.
     */
    public static void onWarmthHealed(ServerPlayer player, float restored) {
        GlobalPos source = WARMED_BY.remove(player.getUUID());
        ServerLevel level = player.serverLevel();
        if (source == null || restored <= 0 || !source.dimension().equals(level.dimension())) return;

        BlockPos pos = source.pos();
        BlockState state = level.getBlockState(pos);
        if (!isLitSoulCampfire(state)) return;
        BlockEntity campfire = level.getBlockEntity(pos);
        if (campfire == null) return;

        boolean spent = addHealed(campfire.getPersistentData(), restored);
        campfire.setChanged();
        if (spent) putOut(level, pos, state);
    }

    static boolean isLitSoulCampfire(BlockState state) {
        return state.is(Blocks.SOUL_CAMPFIRE) && state.getValue(CampfireBlock.LIT);
    }

    /**
     * Add {@code restored} to the total in {@code data}. Returns true, with the total cleared for the
     * next lighting, once the limit is reached.
     */
    static boolean addHealed(CompoundTag data, float restored) {
        float total = data.getFloat(HEALED_KEY) + restored;
        if (total >= HEAL_LIMIT) {
            data.remove(HEALED_KEY);
            return true;
        }
        data.putFloat(HEALED_KEY, total);
        return false;
    }

    private static void putOut(ServerLevel level, BlockPos pos, BlockState state) {
        // The sound and smoke go where the fire is seen, which on a carriage is not its plot position.
        Vec3 seen = PlotWorldPositions.worldCenter(level, pos);
        level.playSound(null, seen.x, seen.y, seen.z, SoundEvents.GENERIC_EXTINGUISH_FIRE, SoundSource.BLOCKS, 1.0F, 1.0F);
        // CampfireBlock.dowse only draws its smoke on a client, so the server sends it.
        level.sendParticles(ParticleTypes.LARGE_SMOKE, seen.x, seen.y, seen.z, 20, 0.2, 0.2, 0.2, 0.01);
        CampfireBlock.dowse(null, level, pos, state);
        level.setBlock(pos, state.setValue(CampfireBlock.LIT, false), Block.UPDATE_ALL);
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        WARMED_BY.remove(event.getEntity().getUUID());
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        WARMED_BY.clear();
    }
}
