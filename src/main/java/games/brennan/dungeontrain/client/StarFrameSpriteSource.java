package games.brennan.dungeontrain.client;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.logging.LogUtils;
import com.mojang.serialization.MapCodec;
import games.brennan.dungeontrain.DungeonTrain;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.SpriteContents;
import net.minecraft.client.renderer.texture.atlas.SpriteSource;
import net.minecraft.client.renderer.texture.atlas.SpriteSourceType;
import net.minecraft.client.resources.metadata.animation.FrameSize;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.resources.IoSupplier;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.ResourceMetadata;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterSpriteSourceTypesEvent;
import org.slf4j.Logger;

import java.io.IOException;
import java.io.InputStream;
import java.util.Optional;

/**
 * GUI-atlas sprite source for the tab-complete star frame ({@code dungeontrain:advancements/tab_complete_frame_*},
 * drawn by {@link games.brennan.dungeontrain.compat.AdvancementTileDecor}). It builds each star from its template
 * in {@code textures/gui/star_frame/}, recoloured ({@link StarFrameRecolour}) with the colours the active
 * resource pack gives vanilla's challenge frame, so a pack that restyles the frames restyles the star with them.
 * With no such pack the star is the template unchanged. Hooked in by {@code assets/minecraft/atlases/gui.json};
 * runs on every resource reload, so switching packs updates it.
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID, bus = EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class StarFrameSpriteSource implements SpriteSource {

    private static final Logger LOGGER = LogUtils.getLogger();

    public static final ResourceLocation TYPE_ID = ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, "star_frame");
    private static final StarFrameSpriteSource INSTANCE = new StarFrameSpriteSource();
    private static final MapCodec<StarFrameSpriteSource> CODEC = MapCodec.unit(INSTANCE);
    private static final String[] STATES = {"obtained", "unobtained"};

    private static SpriteSourceType type;

    private StarFrameSpriteSource() {}

    @SubscribeEvent
    public static void onRegisterTypes(RegisterSpriteSourceTypesEvent event) {
        type = new SpriteSourceType(CODEC);
        event.register(TYPE_ID, type);
    }

    @Override
    public SpriteSourceType type() {
        return type;
    }

    @Override
    public void run(ResourceManager resources, Output output) {
        for (String state : STATES) {
            ResourceLocation spriteId = ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID,
                "advancements/tab_complete_frame_" + state);
            ResourceLocation template = ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID,
                "textures/gui/star_frame/tab_complete_frame_" + state + ".png");
            ResourceLocation frame = ResourceLocation.withDefaultNamespace(
                "textures/gui/sprites/advancements/challenge_frame_" + state + ".png");
            output.add(spriteId, loader -> build(spriteId, resources, template, frame));
        }
    }

    /** The star sprite, recoloured when it can be; the template as it is when it can't; null if even that fails. */
    private static SpriteContents build(ResourceLocation spriteId, ResourceManager resources,
                                        ResourceLocation template, ResourceLocation frame) {
        NativeImage star;
        try (InputStream in = resources.open(template)) {
            star = NativeImage.read(in);
        } catch (IOException e) {
            LOGGER.error("[DungeonTrain] Star frame template {} unreadable", template, e);
            return null;
        }
        try {
            Optional<StarFrameRecolour.Image> recoloured = recolour(star, resources, frame);
            recoloured.ifPresent(img -> write(img, star));
        } catch (IOException | RuntimeException e) {
            LOGGER.warn("[DungeonTrain] Star frame kept its own colours: {} unreadable ({})", frame, e.toString());
        }
        return new SpriteContents(spriteId, new FrameSize(star.getWidth(), star.getHeight()), star, ResourceMetadata.EMPTY);
    }

    private static Optional<StarFrameRecolour.Image> recolour(NativeImage star, ResourceManager resources,
                                                              ResourceLocation frame) throws IOException {
        IoSupplier<InputStream> vanilla = Minecraft.getInstance().getVanillaPackResources()
            .getResource(PackType.CLIENT_RESOURCES, frame);
        if (vanilla == null) return Optional.empty();
        try (InputStream vanillaIn = vanilla.get(); InputStream packIn = resources.open(frame);
             NativeImage vanillaFrame = NativeImage.read(vanillaIn); NativeImage packFrame = NativeImage.read(packIn)) {
            Optional<StarFrameRecolour.Image> out =
                StarFrameRecolour.recolour(read(star), read(vanillaFrame), read(packFrame));
            if (out.isEmpty()) {
                LOGGER.warn("[DungeonTrain] Star frame kept its own colours: {} is {}x{}, not a multiple of vanilla's",
                    frame, packFrame.getWidth(), packFrame.getHeight());
            }
            return out;
        }
    }

    private static StarFrameRecolour.Image read(NativeImage image) {
        int w = image.getWidth();
        int h = image.getHeight();
        int[] pixels = new int[w * h];
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                pixels[y * w + x] = image.getPixelRGBA(x, y);
            }
        }
        return new StarFrameRecolour.Image(w, h, pixels);
    }

    private static void write(StarFrameRecolour.Image from, NativeImage to) {
        for (int y = 0; y < from.height(); y++) {
            for (int x = 0; x < from.width(); x++) {
                to.setPixelRGBA(x, y, from.pixels()[y * from.width() + x]);
            }
        }
    }
}
