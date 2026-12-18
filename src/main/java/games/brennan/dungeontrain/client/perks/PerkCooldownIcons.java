package games.brennan.dungeontrain.client.perks;

import games.brennan.dungeontrain.perks.PerksMod;
import games.brennan.dungeontrain.perks.registry.PerkMobEffects;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.logging.LogUtils;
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
 * small one behind; the zombie villager's face beside the villager's; the chest's front. Each comes in colour,
 * for a ready perk, and in greyscale while it recharges. A ready perk's row shows
 * "Totem Ready" and no timer. Nothing of
 * Minecraft's is copied into the mod, and a resource pack's versions are what get drawn.
 */
@EventBusSubscriber(modid = PerksMod.MOD_ID, value = Dist.CLIENT)
public final class PerkCooldownIcons {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** Side of the composed texture; it is drawn at the effect icon's 18 GUI pixels. */
    static final int SIZE = 72;
    private static final int ICON = 18;
    private static final int HEART_PINK = 0xFF7AA8;
    private static final int BACK_HEART_PINK = 0xD0608A;
    /** A recharging icon goes fully grey (no colour left) and keeps this much of its opacity. */
    static final double FADE_TO_GREY = 1.0;
    static final double FADE_ALPHA = 0.8;

    enum Icon { TOTEM, SAVE_ALLY, CONVERT, CHEST_SENSE }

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
        register(event, PerkMobEffects.TOTEM_COOLDOWN.get(), Icon.TOTEM);
        register(event, PerkMobEffects.SAVE_ALLY_COOLDOWN.get(), Icon.SAVE_ALLY);
        register(event, PerkMobEffects.CONVERT_COOLDOWN.get(), Icon.CONVERT);
        register(event, PerkMobEffects.CHEST_SENSE_COOLDOWN.get(), Icon.CHEST_SENSE);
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
            ResourceLocation location = ResourceLocation.fromNamespaceAndPath(PerksMod.NAMESPACE,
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
                try (NativeImage zombie = read(resources, "textures/entity/zombie_villager/zombie_villager.png");
                     NativeImage villager = read(resources, "textures/entity/villager/villager.png")) {
                    villagerHalf(canvas, zombie, true);
                    villagerHalf(canvas, villager, false);
                }
            }
            case CHEST_SENSE -> {
                try (NativeImage chest = read(resources, "textures/entity/chest/normal.png")) {
                    chestFront(canvas, chest);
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

    /**
     * The chest's front as the block shows it, from the chest model's skin (64 wide): the lid's 14x5 face
     * over the base's 14x10 one, latch shading meeting at the seam, and the 2x4 lock across it. The skin
     * holds these faces upside down, as the model draws them, so each is flipped. Drawn 4x, 56x60, centred.
     */
    private static void chestFront(NativeImage canvas, NativeImage chest) {
        int u = chest.getWidth() / 64;
        int scale = 4;
        int left = (SIZE - 14 * scale) / 2;
        int top = (SIZE - 15 * scale) / 2;
        paste(canvas, chest, 42 * u, 14 * u, 14 * u, 5 * u, left, top, 14 * scale, 5 * scale, true, Tint.NONE, 0);
        paste(canvas, chest, 42 * u, 33 * u, 14 * u, 10 * u, left, top + 5 * scale, 14 * scale, 10 * scale, true, Tint.NONE, 0);
        paste(canvas, chest, 1 * u, 1 * u, 2 * u, 4 * u, left + 6 * scale, top + 3 * scale, 2 * scale, 4 * scale, true, Tint.NONE, 0);
    }

    /** A villager face is 8 wide and, with the nose hanging below the chin, 11 tall; drawn 6x, centred. */
    private static final int FACE_W = 8;
    private static final int FACE_H = 11;
    private static final int FACE_SCALE = 6;

    /**
     * One side of the Convert icon: a villager-model face (the 8x10 front at (8, 8) of a 64-wide skin, with
     * the nose's 2x4 front at (26, 2) over it from (3, 7), as the model hangs it), cut by a line that leans
     * one face pixel from the top to the bottom. {@code left} draws what lies left of the line.
     */
    private static void villagerHalf(NativeImage canvas, NativeImage skin, boolean left) {
        int u = skin.getWidth() / 64;
        int dx = (SIZE - FACE_W * FACE_SCALE) / 2;
        int dy = (SIZE - FACE_H * FACE_SCALE) / 2;
        for (int oy = 0; oy < FACE_H * FACE_SCALE; oy++) {
            int fy = oy / FACE_SCALE;
            double split = FACE_W / 2.0 + 0.5 - (fy + 0.5) / FACE_H;
            for (int ox = 0; ox < FACE_W * FACE_SCALE; ox++) {
                int fx = ox / FACE_SCALE;
                if ((fx + 0.5 < split) != left) continue;
                int subX = (ox % FACE_SCALE) * u / FACE_SCALE;
                int subY = (oy % FACE_SCALE) * u / FACE_SCALE;
                int argb = 0;
                if (fx >= 3 && fx <= 4 && fy >= 7) {
                    argb = abgrToArgb(skin.getPixelRGBA((26 + fx - 3) * u + subX, (2 + fy - 7) * u + subY));
                }
                if ((argb >>> 24) == 0 && fy < 10) {
                    argb = abgrToArgb(skin.getPixelRGBA((8 + fx) * u + subX, (8 + fy) * u + subY));
                }
                if ((argb >>> 24) == 0) continue;
                canvas.blendPixel(dx + ox, dy + oy, argbToAbgr(argb));
            }
        }
    }

    private static void heart(NativeImage canvas, NativeImage frame, NativeImage fill, int x, int y, int size, int pink) {
        paste(canvas, frame, 0, 0, frame.getWidth(), frame.getHeight(), x, y, size, Tint.NONE, 0);
        paste(canvas, fill, 0, 0, fill.getWidth(), fill.getHeight(), x, y, size, Tint.RECOLOUR, pink);
    }

    private enum Tint { NONE, RECOLOUR }

    /** Nearest-neighbour copy of a source square into a {@code size} square, blended over what's there. */
    private static void paste(NativeImage canvas, NativeImage src, int sx, int sy, int sw, int sh,
                              int dx, int dy, int size, Tint tint, int rgb) {
        paste(canvas, src, sx, sy, sw, sh, dx, dy, size, size, false, tint, rgb);
    }

    /** Nearest-neighbour copy of a source rectangle into a {@code dw} by {@code dh} one, blended over what's there. */
    private static void paste(NativeImage canvas, NativeImage src, int sx, int sy, int sw, int sh,
                              int dx, int dy, int dw, int dh, boolean flipY, Tint tint, int rgb) {
        for (int y = 0; y < dh; y++) {
            int row = flipY ? dh - 1 - y : y;
            for (int x = 0; x < dw; x++) {
                int argb = abgrToArgb(src.getPixelRGBA(sx + x * sw / dw, sy + row * sh / dh));
                if ((argb >>> 24) == 0) continue;
                argb = switch (tint) {
                    case NONE -> argb;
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
