package games.brennan.dungeontrain.client.oldtextures;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.client.ClientUpsideDownBand;
import games.brennan.dungeontrain.client.ClientVoidBand;
import games.brennan.dungeontrain.client.UpsideDownRenderFlip;
import games.brennan.dungeontrain.worldgen.WorldGenCycle;
import games.brennan.dungeontrain.worldgen.legacy.LegacyBands;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.texture.MissingTextureAtlasSprite;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.io.IOException;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.Map;

/**
 * Decides, per block position, whether a block is drawn with an old Minecraft version's textures, and
 * hands back the model to mesh it with. Called by both chunk-meshing pipelines beside
 * {@link UpsideDownRenderFlip}, so vanilla and Sodium always agree.
 *
 * <p>A block gets an era's textures when its chunk is one an old generator wrote: the same per-chunk
 * answer the server's terrain uses ({@link LegacyBands#kindOfChunk(long, WorldGenCycle, int, int)}), so
 * the textures change exactly where the terrain does, fade chunks included.</p>
 *
 * <p>Never swapped: <b>the train</b> (Sable sub-level blocks, whose plot coordinates wrap back into the
 * cycle), and <b>twin space</b>, where dimensional rooms and their hallways stand under and over the
 * world. A room would only take an era if its terrain were sampled from that old version, and no room
 * source is today ({@link #roomEra}).</p>
 *
 * <p>Cosmetic and client-only: the world's blocks are never touched. With no textures on disk (no
 * internet consent, offline, first launch) every lookup is a single field read and nothing changes.</p>
 */
public final class OldVersionTextures {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** The eras whose textures are in the block atlas right now; empty until some have been cut. */
    private static volatile Map<OldTextureEra, OldTextureSprites> loaded = Map.of();

    /** The last chunk each meshing thread asked about: a section is meshed block by block, chunk by chunk. */
    private static final ThreadLocal<ChunkAnswer> LAST = ThreadLocal.withInitial(ChunkAnswer::new);

    private static final class ChunkAnswer {
        long chunk = Long.MIN_VALUE;
        long seed;
        Map<OldTextureEra, OldTextureSprites> from;
        @Nullable OldTextureSprites sprites;
    }

    private OldVersionTextures() {}

    /** The model to mesh {@code pos} with: old textures in an old-version band, {@code model} elsewhere. */
    public static BakedModel apply(BakedModel model, BlockPos pos) {
        Map<OldTextureEra, OldTextureSprites> now = loaded;
        if (now.isEmpty() || pos == null) return model;
        OldTextureSprites sprites = spritesAt(now, pos);
        return sprites == null ? model : OldTextureBakedModel.of(model, sprites);
    }

    @Nullable
    private static OldTextureSprites spritesAt(Map<OldTextureEra, OldTextureSprites> now, BlockPos pos) {
        long seed = ClientUpsideDownBand.generationSeed();
        long chunk = ChunkPos.asLong(pos.getX() >> 4, pos.getZ() >> 4);
        ChunkAnswer last = LAST.get();
        if (last.chunk != chunk || last.seed != seed || last.from != now) {
            last.chunk = chunk;
            last.seed = seed;
            last.from = now;
            last.sprites = now.get(eraOfChunk(seed, pos.getX() >> 4, pos.getZ() >> 4));
        }
        if (last.sprites == null) return null;
        // Only reached inside a band, so the two extra checks cost nothing anywhere else.
        if (ClientUpsideDownBand.isInTwinSpace(pos.getY())) {
            OldTextureEra room = roomEra(pos);
            return room == null ? null : now.get(room);
        }
        return UpsideDownRenderFlip.isSubLevelBlock(pos) ? null : last.sprites;
    }

    @Nullable
    private static OldTextureEra eraOfChunk(long seed, int chunkX, int chunkZ) {
        if (!ClientVoidBand.startsWithTrain()) return null;
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null || !level.dimension().equals(Level.OVERWORLD)) return null;
        return OldTextureEra.of(LegacyBands.kindOfChunk(seed, WorldGenCycle.fromConfig(), chunkX, chunkZ));
    }

    /**
     * The era a dimensional room's block is drawn with. Rooms keep their modern look wherever the train
     * is; the one exception is a chunk dimension whose terrain was sampled from an old version, and no
     * chunk dimension samples one today, so this is always {@code null}.
     */
    @Nullable
    private static OldTextureEra roomEra(BlockPos pos) {
        return null;
    }

    /** The block atlas was rebuilt: find which cut textures made it in. Called on the render thread. */
    static void reload(TextureAtlas atlas) {
        Map<OldTextureEra, OldTextureSprites> found = new EnumMap<>(OldTextureEra.class);
        for (OldTextureEra era : OldTextureEra.values()) {
            try {
                OldTextureTable table = OldTextureTable.load(era);
                Map<String, TextureAtlasSprite> twins = new HashMap<>();
                for (String name : table.names()) {
                    TextureAtlasSprite sprite = atlas.getSprite(ResourceLocation.fromNamespaceAndPath(
                            DungeonTrain.MOD_ID, OldTextureStore.SPRITE_PREFIX + era.token() + "/" + name));
                    if (!MissingTextureAtlasSprite.getLocation().equals(sprite.contents().name())) {
                        twins.put(name, sprite);
                    }
                }
                if (!twins.isEmpty()) found.put(era, new OldTextureSprites(twins, table.untinted(), table.hidden()));
            } catch (IOException | RuntimeException e) {
                LOGGER.warn("[DungeonTrain] Old textures for {} unusable, band stays modern: {}",
                        era.token(), e.toString());
            }
        }
        loaded = found.isEmpty() ? Map.of() : found;
        OldTextureBakedModel.clearCache();
        if (!found.isEmpty()) LOGGER.info("[DungeonTrain] Old textures in use for {}", found.keySet());
    }
}
