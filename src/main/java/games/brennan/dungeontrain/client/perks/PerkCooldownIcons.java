package games.brennan.dungeontrain.client.perks;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.registry.ModMobEffects;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.EffectRenderingInventoryScreen;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterClientReloadListenersEvent;
import net.neoforged.neoforge.client.extensions.common.IClientMobEffectExtensions;
import net.neoforged.neoforge.client.extensions.common.RegisterClientExtensionsEvent;
import org.slf4j.Logger;

import java.io.IOException;
import java.io.InputStream;
import java.util.EnumMap;
import java.util.Map;

/**
 * Draws the perk cooldown effects' icons from Minecraft's own textures, read from the loaded resource
 * packs and composed once per resource reload: the Totem of Undying; two vanilla hearts turned pink, a
 * small one behind; the creeper's face and the ender pearl in the Warlock purple. Nothing of
 * Minecraft's is copied into the mod, and a resource pack's versions are what get drawn.
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID, value = Dist.CLIENT)
public final class PerkCooldownIcons {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** Side of the composed texture; it is drawn at the effect icon's 18 GUI pixels. */
    static final int SIZE = 72;
    private static final int ICON = 18;
    private static final int WARLOCK_PURPLE = 0xA07CFF;
    private static final int HEART_PINK = 0xFF7AA8;
    private static final int BACK_HEART_PINK = 0xD0608A;

    enum Icon { TOTEM, SAVE_ALLY, TELEPORT, CONVERT }

    private static final Map<Icon, ResourceLocation> BUILT = new EnumMap<>(Icon.class);
    private static final Map<Icon, Boolean> FAILED = new EnumMap<>(Icon.class);

    private PerkCooldownIcons() {}

    @SubscribeEvent
    public static void onRegisterClientExtensions(RegisterClientExtensionsEvent event) {
        register(event, ModMobEffects.TOTEM_COOLDOWN.get(), Icon.TOTEM);
        register(event, ModMobEffects.SAVE_ALLY_COOLDOWN.get(), Icon.SAVE_ALLY);
        register(event, ModMobEffects.TELEPORT_COOLDOWN.get(), Icon.TELEPORT);
        register(event, ModMobEffects.CONVERT_COOLDOWN.get(), Icon.CONVERT);
    }

    @SubscribeEvent
    public static void onRegisterReloadListeners(RegisterClientReloadListenersEvent event) {
        event.registerReloadListener((ResourceManagerReloadListener) manager -> RenderSystem.recordRenderCall(PerkCooldownIcons::clear));
    }

    private static void register(RegisterClientExtensionsEvent event, MobEffect effect, Icon icon) {
        event.registerMobEffect(new IClientMobEffectExtensions() {
            @Override
            public boolean renderInventoryIcon(MobEffectInstance instance, EffectRenderingInventoryScreen<?> screen,
                                               GuiGraphics g, int x, int y, int blitOffset) {
                // vanilla draws its sprite 7 below the row top it hands us
                return draw(g, icon, x, y + 7, 1.0F);
            }

            @Override
            public boolean renderGuiIcon(MobEffectInstance instance, Gui gui, GuiGraphics g, int x, int y, float z, float alpha) {
                // x, y are the 24x24 background's corner; vanilla puts the icon 3 in
                return draw(g, icon, x + 3, y + 3, alpha);
            }
        }, effect);
    }

    /** Draws {@code icon} at 18x18; when its textures can't be read it draws nothing rather than the missing-texture square. */
    private static boolean draw(GuiGraphics g, Icon icon, int x, int y, float alpha) {
        ResourceLocation texture = texture(icon);
        if (texture == null) return true;
        RenderSystem.enableBlend();
        g.setColor(1.0F, 1.0F, 1.0F, alpha);
        g.blit(texture, x, y, ICON, ICON, 0, 0, SIZE, SIZE, SIZE, SIZE);
        g.setColor(1.0F, 1.0F, 1.0F, 1.0F);
        return true;
    }

    private static ResourceLocation texture(Icon icon) {
        ResourceLocation built = BUILT.get(icon);
        if (built != null || FAILED.containsKey(icon)) return built;
        try {
            NativeImage image = compose(icon, Minecraft.getInstance().getResourceManager());
            ResourceLocation location = ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID,
                "dynamic/perk_cooldown/" + icon.name().toLowerCase(java.util.Locale.ROOT));
            Minecraft.getInstance().getTextureManager().register(location, new DynamicTexture(image));
            BUILT.put(icon, location);
            return location;
        } catch (IOException | RuntimeException e) {
            FAILED.put(icon, Boolean.TRUE);
            LOGGER.warn("[DungeonTrain] Perk cooldown icon {} could not be built from vanilla textures", icon, e);
            return null;
        }
    }

    private static void clear() {
        for (ResourceLocation location : BUILT.values()) Minecraft.getInstance().getTextureManager().release(location);
        BUILT.clear();
        FAILED.clear();
    }

    private static NativeImage compose(Icon icon, ResourceManager resources) throws IOException {
        NativeImage canvas = new NativeImage(SIZE, SIZE, true);
        switch (icon) {
            case TOTEM -> {
                try (NativeImage totem = read(resources, "textures/item/totem_of_undying.png")) {
                    paste(canvas, totem, 0, 0, totem.getWidth(), totem.getHeight(), 4, 4, 64, Tint.NONE, 0);
                }
            }
            case SAVE_ALLY -> {
                try (NativeImage frame = read(resources, "textures/gui/sprites/hud/heart/container.png");
                     NativeImage fill = read(resources, "textures/gui/sprites/hud/heart/full.png")) {
                    heart(canvas, frame, fill, 0, 0, 36, BACK_HEART_PINK);
                    heart(canvas, frame, fill, 18, 18, 54, HEART_PINK);
                }
            }
            case CONVERT -> {
                try (NativeImage creeper = read(resources, "textures/entity/creeper/creeper.png")) {
                    int unit = creeper.getWidth() / 64; // the face is 8x8 at (8, 8) on a 64-wide skin
                    paste(canvas, creeper, 8 * unit, 8 * unit, 8 * unit, 8 * unit, 4, 4, 64, Tint.TINT, WARLOCK_PURPLE);
                }
            }
            case TELEPORT -> {
                try (NativeImage pearl = read(resources, "textures/item/ender_pearl.png")) {
                    paste(canvas, pearl, 0, 0, pearl.getWidth(), pearl.getHeight(), 4, 4, 64, Tint.TINT, WARLOCK_PURPLE);
                }
            }
        }
        return canvas;
    }

    private static void heart(NativeImage canvas, NativeImage frame, NativeImage fill, int x, int y, int size, int pink) {
        paste(canvas, frame, 0, 0, frame.getWidth(), frame.getHeight(), x, y, size, Tint.NONE, 0);
        paste(canvas, fill, 0, 0, fill.getWidth(), fill.getHeight(), x, y, size, Tint.RECOLOUR, pink);
    }

    private enum Tint { NONE, TINT, RECOLOUR }

    /** Nearest-neighbour copy of a source square into a {@code size} square, blended over what's there. */
    private static void paste(NativeImage canvas, NativeImage src, int sx, int sy, int sw, int sh,
                              int dx, int dy, int size, Tint tint, int rgb) {
        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++) {
                int argb = abgrToArgb(src.getPixelRGBA(sx + x * sw / size, sy + y * sh / size));
                if ((argb >>> 24) == 0) continue;
                argb = switch (tint) {
                    case NONE -> argb;
                    case TINT -> CooldownIconTint.tint(argb, rgb);
                    case RECOLOUR -> CooldownIconTint.recolour(argb, rgb);
                };
                canvas.blendPixel(dx + x, dy + y, argbToAbgr(argb));
            }
        }
    }

    private static NativeImage read(ResourceManager resources, String path) throws IOException {
        try (InputStream in = resources.open(ResourceLocation.withDefaultNamespace(path))) {
            return NativeImage.read(in);
        }
    }

    /** NativeImage keeps pixels as ABGR. */
    private static int abgrToArgb(int abgr) {
        return (abgr & 0xFF00FF00) | ((abgr & 0xFF) << 16) | ((abgr >> 16) & 0xFF);
    }

    private static int argbToAbgr(int argb) {
        return abgrToArgb(argb); // the same swap of the red and blue bytes
    }
}
