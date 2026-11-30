package games.brennan.dungeontrain.client.render.broker;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.trader.broker.BrokerIdentity;
import games.brennan.dungeontrain.trader.broker.BrokerRecolour;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import org.slf4j.Logger;

import java.io.InputStream;
import java.util.EnumMap;
import java.util.Map;

/**
 * The broker's skins, one per coat colour, made from the player's own copy of the vanilla wandering
 * trader texture by {@link BrokerRecolour}. Built lazily on the render thread the first time a coat is
 * drawn and dropped on every resource reload, so a resource pack's trader is recoloured too. DT ships
 * no Mojang pixels. If the vanilla texture cannot be read, brokers fall back to it unchanged.
 */
public final class BrokerSkins {

    private static final Logger LOGGER = LogUtils.getLogger();
    private static final ResourceLocation VANILLA =
        ResourceLocation.withDefaultNamespace("textures/entity/wandering_trader.png");

    private static final Map<BrokerIdentity.Coat, ResourceLocation> BUILT = new EnumMap<>(BrokerIdentity.Coat.class);

    /** Drops every built skin so the next draw rebuilds it from the reloaded vanilla texture. */
    public static final ResourceManagerReloadListener RELOADER = BrokerSkins::onReload;

    private BrokerSkins() {}

    public static ResourceLocation texture(BrokerIdentity.Coat coat) {
        ResourceLocation built = BUILT.get(coat);
        if (built != null) return built;
        ResourceLocation made = build(coat);
        BUILT.put(coat, made);
        return made;
    }

    private static ResourceLocation build(BrokerIdentity.Coat coat) {
        Minecraft mc = Minecraft.getInstance();
        try (InputStream in = mc.getResourceManager().open(VANILLA)) {
            NativeImage image = NativeImage.read(in);
            for (int y = 0; y < image.getHeight(); y++) {
                for (int x = 0; x < image.getWidth(); x++) {
                    // NativeImage stores ABGR; BrokerRecolour works in ARGB.
                    int argb = swapRedBlue(image.getPixelRGBA(x, y));
                    image.setPixelRGBA(x, y, swapRedBlue(BrokerRecolour.recolour(argb, x, y, coat)));
                }
            }
            ResourceLocation id = ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID,
                "dynamic/broker_" + coat.name().toLowerCase(java.util.Locale.ROOT));
            mc.getTextureManager().register(id, new DynamicTexture(image));
            return id;
        } catch (Exception e) {
            LOGGER.warn("[DungeonTrain] Broker skin {}: could not recolour the wandering trader texture; using it as is", coat, e);
            return VANILLA;
        }
    }

    private static void onReload(ResourceManager manager) {
        Minecraft mc = Minecraft.getInstance();
        for (ResourceLocation id : BUILT.values()) {
            if (!id.equals(VANILLA)) mc.getTextureManager().release(id);
        }
        BUILT.clear();
    }

    static int swapRedBlue(int c) {
        return (c & 0xFF00FF00) | ((c & 0xFF) << 16) | ((c >> 16) & 0xFF);
    }
}
