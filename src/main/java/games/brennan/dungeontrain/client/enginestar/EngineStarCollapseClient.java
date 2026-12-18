package games.brennan.dungeontrain.client.enginestar;

import games.brennan.dungeontrain.perks.block.PerkBlocks;
import games.brennan.dungeontrain.perks.PerksMod;
import net.minecraft.client.particle.ParticleEngine;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.extensions.common.IClientBlockExtensions;
import net.neoforged.neoforge.client.extensions.common.RegisterClientExtensionsEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The Engine Stars falling apart right now ({@link EngineStarCollapse}). A fall starts when this client
 * sees the block <em>broken</em>: vanilla asks the block for its destroy effects on the miner's client and
 * on every other one that sees it go, but never for the plain take-away (walking off after spending, a
 * logout), which still just ends the view.
 */
@EventBusSubscriber(modid = PerksMod.MOD_ID, value = Dist.CLIENT)
public final class EngineStarCollapseClient {

    /** One fall: where, when it began, and the cluster's turn then (it stops turning). */
    record Fall(BlockPos block, long startMs, double spin) {}

    private static final Map<BlockPos, Fall> FALLS = new ConcurrentHashMap<>();

    private EngineStarCollapseClient() {}

    @SubscribeEvent
    public static void onRegisterClientExtensions(RegisterClientExtensionsEvent event) {
        event.registerBlock(new IClientBlockExtensions() {
            @Override
            public boolean addDestroyEffects(BlockState state, Level level, BlockPos pos, ParticleEngine manager) {
                start(pos);
                return false; // the glass break particles still play
            }
        }, PerkBlocks.ENGINE_STAR.get());
    }

    static void start(BlockPos pos) {
        FALLS.put(pos.immutable(), new Fall(pos.immutable(), net.minecraft.Util.getMillis(), EngineStarClient.spin()));
    }

    static boolean isEmpty() {
        return FALLS.isEmpty();
    }

    /** The falls still going at {@code now}; finished ones are dropped. */
    static List<Fall> live(long now) {
        FALLS.values().removeIf(f -> EngineStarCollapse.done(age(f, now)));
        return new ArrayList<>(FALLS.values());
    }

    /**
     * Each live fall within {@code range} of {@code cam} as it stands at {@code now}: its scene into
     * {@code scenes}, how far into the fall it is (seconds) into {@code ages}, in step.
     */
    static void scenes(long now, games.brennan.dungeontrain.perks.PerkTree tree, EngineStarLayout layout, float partial,
                       net.minecraft.world.phys.Vec3 cam, double range, List<EngineStarScene> scenes, List<Double> ages) {
        for (Fall f : live(now)) {
            EngineStarScene start = EngineStarScene.build(f.block(), tree, layout, f.spin(), partial, EngineStarRise.SETTLED);
            if (start.centre().distanceTo(cam) > range) continue;
            double age = age(f, now);
            scenes.add(EngineStarCollapse.fall(start, age));
            ages.add(age);
        }
    }

    static double age(Fall f, long now) {
        return Math.max(0, now - f.startMs()) / 1000.0;
    }

    static void clear() {
        FALLS.clear();
    }
}
