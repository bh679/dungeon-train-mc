package games.brennan.dungeontrain.client.oldtextures;

import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.client.model.BakedModelWrapper;
import net.neoforged.neoforge.client.model.data.ModelData;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * A {@link BakedModelWrapper} that draws a block with an old Minecraft version's textures: same shape,
 * same faces, each quad pointed at the old picture where that version had one.
 *
 * <p>The swap is baked into the chunk mesh like any other model, so it costs nothing per frame. Applied
 * only to blocks in an old-version band, by {@link OldVersionTextures}.</p>
 */
public final class OldTextureBakedModel extends BakedModelWrapper<BakedModel> {

    /** One wrapper per model and era, so meshing does not allocate one per block. */
    private static final Map<OldTextureSprites, Map<BakedModel, BakedModel>> CACHE = new ConcurrentHashMap<>();

    private final OldTextureSprites sprites;

    private OldTextureBakedModel(BakedModel original, OldTextureSprites sprites) {
        super(original);
        this.sprites = sprites;
    }

    static BakedModel of(BakedModel base, OldTextureSprites sprites) {
        return CACHE.computeIfAbsent(sprites, s -> new ConcurrentHashMap<>())
                .computeIfAbsent(base, b -> new OldTextureBakedModel(b, sprites));
    }

    /** Forget every wrapper: the atlas was rebuilt, so the sprites they point at are gone. */
    static void clearCache() {
        CACHE.clear();
    }

    @Override
    public List<BakedQuad> getQuads(@Nullable BlockState state, @Nullable Direction side, RandomSource rand) {
        return swap(this.originalModel.getQuads(state, side, rand));
    }

    @Override
    public List<BakedQuad> getQuads(@Nullable BlockState state, @Nullable Direction side, RandomSource rand,
                                    ModelData data, @Nullable RenderType renderType) {
        return swap(this.originalModel.getQuads(state, side, rand, data, renderType));
    }

    /** {@code src} with each quad swapped; the same list back when nothing changed. */
    private List<BakedQuad> swap(List<BakedQuad> src) {
        List<BakedQuad> out = null;
        for (int i = 0; i < src.size(); i++) {
            BakedQuad quad = src.get(i);
            BakedQuad old = sprites.swap(quad);
            if (old != quad && out == null) {
                out = new ArrayList<>(src.size());
                out.addAll(src.subList(0, i));
            }
            if (out != null && old != null) out.add(old);
        }
        return out == null ? src : out;
    }
}
