package games.brennan.dungeontrain.client.perks;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.perks.Perks;
import games.brennan.dungeontrain.perks.effects.warlock.ThrowableItems;
import games.brennan.dungeontrain.perks.effects.warlock.WarlockPerks;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterClientReloadListenersEvent;
import org.slf4j.Logger;

import java.io.IOException;
import java.io.InputStream;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

/**
 * While the Throwables perk is active, the items it lets you throw have a Warlock purple outline that fades
 * outward, in the hotbar and every inventory. Each item's glow is worked out from its own texture as loaded,
 * so it follows a resource pack, and is built once per resource reload; a skull has none, so its is
 * {@link SkullShape}'s. Drawn before the item, under it.
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID, value = Dist.CLIENT)
public final class ThrowableOutline {

    private static final Logger LOGGER = LogUtils.getLogger();
    private static final int ITEM = 16;
    /** The finest texture the glow follows, in pixels per GUI pixel: a sharper pack's shape is sampled down to it. */
    private static final int MAX_SCALE = 4;
    private static final int PURPLE_BGR = 0xFF4B8A; // 0x8A4BFF, in NativeImage's byte order
    private static final int SOLID_ALPHA = 26;

    /** The glow's texture and its side in pixels. */
    private record Glow(ResourceLocation texture, int side) {}

    /** Built glows; empty for an item whose texture couldn't be read. */
    private static final Map<Item, Optional<Glow>> BUILT = new HashMap<>();

    private ThrowableOutline() {}

    @SubscribeEvent
    public static void onRegisterReloadListeners(RegisterClientReloadListenersEvent event) {
        event.registerReloadListener((ResourceManagerReloadListener) manager -> RenderSystem.recordRenderCall(ThrowableOutline::clear));
    }

    /** Draws the glow for {@code stack}, whose icon goes at (x, y); nothing unless the perk makes it throwable. */
    public static void draw(GuiGraphics g, ItemStack stack, int x, int y) {
        if (ThrowableItems.of(stack) == null) return;
        Player player = Minecraft.getInstance().player;
        if (player == null || Perks.rank(player, WarlockPerks.THROWABLES) <= 0) return;
        Glow glow = BUILT.computeIfAbsent(stack.getItem(), ThrowableOutline::build).orElse(null);
        if (glow == null) return;
        int size = ITEM + 2 * OutlineGlow.THICKNESS;
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        g.blit(glow.texture(), x - OutlineGlow.THICKNESS, y - OutlineGlow.THICKNESS, size, size,
            0, 0, glow.side(), glow.side(), glow.side(), glow.side());
        RenderSystem.disableBlend();
    }

    private static Optional<Glow> build(Item item) {
        ResourceLocation id = BuiltInRegistries.ITEM.getKey(item);
        if (item == Items.WITHER_SKELETON_SKULL) return Optional.of(glow(id, SkullShape.shape(ITEM * MAX_SCALE), MAX_SCALE));
        ResourceLocation source = id.withPath(path -> "textures/item/" + path + ".png");
        try (InputStream in = Minecraft.getInstance().getResourceManager().open(source);
             NativeImage image = NativeImage.read(in)) {
            int frame = Math.min(image.getWidth(), image.getHeight()); // an animated texture's first frame
            int scale = Math.clamp(Integer.highestOneBit(Math.max(1, frame / ITEM)), 1, MAX_SCALE);
            int size = ITEM * scale;
            boolean[] shape = new boolean[size * size];
            for (int i = 0; i < shape.length; i++) {
                int argb = image.getPixelRGBA(i % size * frame / size, i / size * frame / size);
                shape[i] = argb >>> 24 >= SOLID_ALPHA;
            }
            return Optional.of(glow(id, shape, scale));
        } catch (IOException | RuntimeException e) {
            LOGGER.warn("[DungeonTrain] Throwables outline for {} could not be built from {}", id, source, e);
            return Optional.empty();
        }
    }

    /** Uploads the glow around {@code shape}, which has {@code scale} pixels to a GUI pixel. */
    private static Glow glow(ResourceLocation id, boolean[] shape, int scale) {
        int size = ITEM * scale;
        int side = size + 2 * OutlineGlow.THICKNESS * scale;
        NativeImage glow = new NativeImage(side, side, true);
        float[] alphas = OutlineGlow.alphas(shape, size, scale);
        for (int i = 0; i < alphas.length; i++) {
            glow.setPixelRGBA(i % side, i / side, Math.round(alphas[i] * 255f) << 24 | PURPLE_BGR);
        }
        ResourceLocation texture = ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, "dynamic/throwable_outline/" + id.getPath());
        Minecraft.getInstance().getTextureManager().register(texture, new DynamicTexture(glow));
        return new Glow(texture, side);
    }

    private static void clear() {
        BUILT.values().forEach(built -> built.ifPresent(glow -> Minecraft.getInstance().getTextureManager().release(glow.texture())));
        BUILT.clear();
    }
}
