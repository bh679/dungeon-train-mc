package games.brennan.dungeontrain.client.oldtextures;

import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.client.model.IQuadTransformer;
import org.jetbrains.annotations.Nullable;

import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * One era's textures as they sit in the block atlas, and the quads already redrawn with them.
 *
 * <p>A quad is redrawn once and remembered: block models hand out the same quad objects every time, so
 * meshing a band costs a map lookup per quad after the first.</p>
 */
final class OldTextureSprites {

    private static final String VANILLA = "minecraft";
    private static final String BLOCK_PREFIX = "block/";

    private final Map<String, TextureAtlasSprite> twins;
    private final Set<String> untinted;
    private final Set<String> hidden;
    /** Empty value: the quad is not drawn in this era. */
    private final Map<BakedQuad, Optional<BakedQuad>> swapped = new ConcurrentHashMap<>();

    OldTextureSprites(Map<String, TextureAtlasSprite> twins, Set<String> untinted, Set<String> hidden) {
        this.twins = Map.copyOf(twins);
        this.untinted = untinted;
        this.hidden = hidden;
    }

    /** {@code quad} as this era draws it: itself when the era had no such texture, {@code null} when hidden. */
    @Nullable
    BakedQuad swap(BakedQuad quad) {
        Optional<BakedQuad> known = swapped.get(quad);
        if (known == null) {
            known = Optional.ofNullable(compute(quad));
            swapped.put(quad, known);
        }
        return known.orElse(null);
    }

    @Nullable
    private BakedQuad compute(BakedQuad quad) {
        TextureAtlasSprite from = quad.getSprite();
        ResourceLocation name = from.contents().name();
        if (!VANILLA.equals(name.getNamespace()) || !name.getPath().startsWith(BLOCK_PREFIX)) return quad;
        String key = name.getPath().substring(BLOCK_PREFIX.length());
        if (hidden.contains(key)) return null;
        TextureAtlasSprite to = twins.get(key);
        if (to == null) return quad;

        int[] vertices = quad.getVertices().clone();
        int stride = IQuadTransformer.STRIDE;
        for (int base = 0; base + stride <= vertices.length; base += stride) {
            int u = base + IQuadTransformer.UV0;
            vertices[u] = Float.floatToRawIntBits(move(Float.intBitsToFloat(vertices[u]),
                    from.getU0(), from.getU1(), to.getU0(), to.getU1()));
            vertices[u + 1] = Float.floatToRawIntBits(move(Float.intBitsToFloat(vertices[u + 1]),
                    from.getV0(), from.getV1(), to.getV0(), to.getV1()));
        }
        int tint = untinted.contains(key) ? -1 : quad.getTintIndex();
        return new BakedQuad(vertices, tint, quad.getDirection(), to, quad.isShade(), quad.hasAmbientOcclusion());
    }

    /** The atlas coordinate {@code value} moved from one sprite's span to the same place in another's. */
    static float move(float value, float from0, float from1, float to0, float to1) {
        float span = from1 - from0;
        if (span == 0.0F) return to0;
        return to0 + (value - from0) / span * (to1 - to0);
    }
}
