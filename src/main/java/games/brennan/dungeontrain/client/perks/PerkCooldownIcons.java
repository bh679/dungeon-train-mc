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
import java.util.Map;

/**
 * Draws the perk cooldown effects' icons from Minecraft's own textures, read from the loaded resource
 * packs and composed once per resource reload: the Totem of Undying; two vanilla hearts turned pink, a
 * small one behind; the creeper's face and the ender pearl in the Warlock purple. Each comes in colour,
 * for a ready perk, and faded part way to grey while it recharges. A ready perk's row shows
 * "Totem Ready" and no timer. Nothing of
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
    /** How far each icon is faded to grey, and how much of its opacity it keeps. */
    static final double FADE_TO_GREY = 0.55;
    static final double FADE_ALPHA = 0.8;

    enum Icon { TOTEM, SAVE_ALLY, TELEPORT, CONVERT }

    /** Vanilla's label inset from the row's left edge (past the icon), and the centre line of the 32-pixel row. */
    private static final int TEXT_X = 28;
    private static final int TEXT_Y = 12;
    private static final int WHITE = 0xFFFFFF;

    private record Key(Icon icon, boolean ready) {}

    private static final Map<Key, ResourceLocation> BUILT = new java.util.HashMap<>();
    private static final Map<Key, Boolean> FAILED = new java.util.HashMap<>();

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
                return draw(g, icon, isReady(instance), x, y + 7, 1.0F);
            }

            @Override
            public boolean renderInventoryText(MobEffectInstance instance, EffectRenderingInventoryScreen<?> screen,
                                               GuiGraphics g, int x, int y, int blitOffset) {
                if (!isReady(instance)) return false;
                g.drawString(Minecraft.getInstance().font, readyName(instance), x + TEXT_X, y + TEXT_Y, WHITE);
                return true;
            }

            @Override
            public boolean renderGuiIcon(MobEffectInstance instance, Gui gui, GuiGraphics g, int x, int y, float z, float alpha) {
                // x, y are the 24x24 background's corner; vanilla puts the icon 3 in
                return draw(g, icon, isReady(instance), x + 3, y + 3, alpha);
            }
        }, effect);
    }

    /** Whether {@code instance} is a perk's Ready effect rather than its cooldown. */
    static boolean isReady(MobEffectInstance instance) {
        return instance.getAmplifier() == games.brennan.dungeontrain.perks.cooldown.PerkCooldownEffects.READY;
    }

    /** "Totem Ready" and the like: the effect's lang key plus {@code .ready}. */
    static net.minecraft.network.chat.Component readyName(MobEffectInstance instance) {
        return net.minecraft.network.chat.Component.translatable(instance.getDescriptionId() + ".ready");
    }

    /** Draws {@code icon} at 18x18; when its textures can't be read it draws nothing rather than the missing-texture square. */
    private static boolean draw(GuiGraphics g, Icon icon, boolean ready, int x, int y, float alpha) {
        ResourceLocation texture = texture(new Key(icon, ready));
        if (texture == null) return true;
        RenderSystem.enableBlend();
        g.setColor(1.0F, 1.0F, 1.0F, alpha);
        g.blit(texture, x, y, ICON, ICON, 0, 0, SIZE, SIZE, SIZE, SIZE);
        g.setColor(1.0F, 1.0F, 1.0F, 1.0F);
        return true;
    }

    private static ResourceLocation texture(Key key) {
        ResourceLocation built = BUILT.get(key);
        if (built != null || FAILED.containsKey(key)) return built;
        try {
            NativeImage image = compose(key.icon(), Minecraft.getInstance().getResourceManager());
            if (!key.ready()) fade(image);
            ResourceLocation location = ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID,
                "dynamic/perk_cooldown/" + key.icon().name().toLowerCase(java.util.Locale.ROOT) + (key.ready() ? "_ready" : ""));
            Minecraft.getInstance().getTextureManager().register(location, new DynamicTexture(image));
            BUILT.put(key, location);
            return location;
        } catch (IOException | RuntimeException e) {
            FAILED.put(key, Boolean.TRUE);
            LOGGER.warn("[DungeonTrain] Perk cooldown icon {} could not be built from vanilla textures", key, e);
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

    private static void fade(NativeImage canvas) {
        for (int y = 0; y < SIZE; y++) {
            for (int x = 0; x < SIZE; x++) {
                int argb = abgrToArgb(canvas.getPixelRGBA(x, y));
                canvas.setPixelRGBA(x, y, argbToAbgr(CooldownIconTint.fade(argb, FADE_TO_GREY, FADE_ALPHA)));
            }
        }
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
