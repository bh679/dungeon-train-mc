package games.brennan.dungeontrain.client.render;

import dev.ryanhcode.sable.api.sublevel.ClientSubLevelContainer;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.companion.math.BoundingBox3ic;
import dev.ryanhcode.sable.sublevel.ClientSubLevel;
import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.compat.SodiumSpriteBridge;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.TextureAtlasStitchedEvent;
import net.neoforged.neoforge.client.textures.FluidSpriteCache;

import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/**
 * Keeps animated blocks on carriages animating under Sodium.
 *
 * <p>Sodium's "Animate Only Visible Textures" uploads a texture's next frame only if something marked
 * it as drawn since the last tick. Sable draws carriage blocks itself, so Sodium hears of their
 * textures once, when a carriage is meshed, and fire on a carriage then stands still unless the world
 * outside shows fire too. Every {@link CarriageTextureScanPlan#SCAN_INTERVAL_TICKS} ticks this reads
 * the blocks of the carriages the client holds and collects their animated textures; every tick it
 * marks those for Sodium. Without Sodium it does nothing: vanilla animates every texture.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID, value = Dist.CLIENT)
public final class CarriageAnimatedTextures {

    private static final TextureAtlasSprite[] NONE = new TextureAtlasSprite[0];
    private static final boolean SODIUM = SodiumSpriteBridge.available();
    private static final org.slf4j.Logger LOGGER = LogUtils.getLogger();
    private static final long UNSCANNED = -1L;
    /**
     * Seeds tried per block state. A model with random variants (fire has two textures) draws one
     * per block position, so one look would remember only one of them.
     */
    private static final int VARIANT_SEEDS = 16;

    /** Animated textures per block state; emptied when the block atlas is rebuilt. */
    private static final Map<BlockState, TextureAtlasSprite[]> BY_STATE = new IdentityHashMap<>();
    private static TextureAtlasSprite[] active = NONE;
    private static long tick;
    private static long lastScanTick = UNSCANNED;
    private static boolean warned;

    private CarriageAnimatedTextures() {
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Pre event) {
        if (!SODIUM) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level == null) {
            reset();
            return;
        }
        tick++;
        if (CarriageTextureScanPlan.scanDue(tick, lastScanTick)) {
            lastScanTick = tick;
            active = scan(mc, level);
        }
        try {
            for (TextureAtlasSprite sprite : active) {
                SodiumSpriteBridge.markActive(sprite);
            }
        } catch (RuntimeException e) {
            warn(e);
            active = NONE;
        }
    }

    private static void reset() {
        active = NONE;
        lastScanTick = UNSCANNED;
    }

    private static TextureAtlasSprite[] scan(Minecraft mc, ClientLevel level) {
        try {
            ClientSubLevelContainer container = SubLevelContainer.getContainer(level);
            if (container == null) {
                return NONE;
            }
            Set<TextureAtlasSprite> found = new LinkedHashSet<>();
            BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
            long used = 0;
            for (ClientSubLevel sub : container.getAllSubLevels()) {
                BoundingBox3ic box = sub.getPlot().getBoundingBox();
                if (box == null) {
                    continue;
                }
                long volume = CarriageTextureScanPlan.volume(
                    box.minX(), box.minY(), box.minZ(), box.maxX(), box.maxY(), box.maxZ());
                if (!CarriageTextureScanPlan.fits(used, volume)) {
                    continue;
                }
                used += volume;
                collect(mc, level, box, pos, found);
            }
            return found.toArray(NONE);
        } catch (RuntimeException e) {
            warn(e);
            return NONE;
        }
    }

    private static void warn(RuntimeException e) {
        if (!warned) {
            warned = true;
            LOGGER.warn("[DungeonTrain] Could not read carriage textures; animated blocks on carriages may stand still", e);
        }
    }

    private static void collect(Minecraft mc, ClientLevel level, BoundingBox3ic box,
                                BlockPos.MutableBlockPos pos, Set<TextureAtlasSprite> found) {
        for (int y = box.minY(); y <= box.maxY(); y++) {
            for (int z = box.minZ(); z <= box.maxZ(); z++) {
                for (int x = box.minX(); x <= box.maxX(); x++) {
                    BlockState state = level.getBlockState(pos.set(x, y, z));
                    if (state.isAir()) {
                        continue;
                    }
                    for (TextureAtlasSprite sprite : BY_STATE.computeIfAbsent(state, s -> animatedOf(mc, level, pos, s))) {
                        found.add(sprite);
                    }
                }
            }
        }
    }

    /** The animated textures a block state draws: its model's quads and its fluid, if any. */
    private static TextureAtlasSprite[] animatedOf(Minecraft mc, ClientLevel level, BlockPos pos, BlockState state) {
        Set<TextureAtlasSprite> out = new LinkedHashSet<>();
        try {
            BakedModel model = mc.getBlockRenderer().getBlockModel(state);
            RandomSource random = RandomSource.create();
            for (long seed = 0; seed < VARIANT_SEEDS; seed++) {
                for (Direction side : Direction.values()) {
                    random.setSeed(seed);
                    addAnimated(out, model, state, side, random);
                }
                random.setSeed(seed);
                addAnimated(out, model, state, null, random);
            }
            FluidState fluid = state.getFluidState();
            if (!fluid.isEmpty()) {
                for (TextureAtlasSprite sprite : FluidSpriteCache.getFluidSprites(level, pos, fluid)) {
                    if (sprite != null && SodiumSpriteBridge.animated(sprite)) {
                        out.add(sprite);
                    }
                }
            }
        } catch (RuntimeException e) {
            LOGGER.debug("[DungeonTrain] No texture list for {}", state, e);
        }
        return out.toArray(NONE);
    }

    private static void addAnimated(Set<TextureAtlasSprite> out, BakedModel model, BlockState state,
                                    Direction side, RandomSource random) {
        for (BakedQuad quad : model.getQuads(state, side, random)) {
            TextureAtlasSprite sprite = quad.getSprite();
            if (sprite != null && SodiumSpriteBridge.animated(sprite)) {
                out.add(sprite);
            }
        }
    }

    /** A rebuilt block atlas has new sprite objects: forget the old ones. */
    @EventBusSubscriber(modid = DungeonTrain.MOD_ID, value = Dist.CLIENT, bus = EventBusSubscriber.Bus.MOD)
    public static final class Reload {

        private Reload() {
        }

        @SubscribeEvent
        public static void onAtlasStitched(TextureAtlasStitchedEvent event) {
            if (event.getAtlas().location().equals(InventoryMenu.BLOCK_ATLAS)) {
                Minecraft.getInstance().execute(() -> {
                    BY_STATE.clear();
                    reset();
                });
            }
        }
    }
}
