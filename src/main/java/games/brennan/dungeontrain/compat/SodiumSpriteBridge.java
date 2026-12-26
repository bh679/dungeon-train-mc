package games.brennan.dungeontrain.compat;

import com.mojang.logging.LogUtils;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;

/**
 * Sodium's public sprite API ({@code net.caffeinemc.mods.sodium.api.texture.SpriteUtil}), reached by
 * name: Sodium is not on Dungeon Train's compile classpath. Without Sodium, or if the API moved,
 * {@link #available()} is false and the two calls do nothing.
 */
public final class SodiumSpriteBridge {

    private static final String API = "net.caffeinemc.mods.sodium.api.texture.SpriteUtil";
    private static final MethodHandle MARK_ACTIVE;
    private static final MethodHandle HAS_ANIMATION;

    static {
        MethodHandle mark = null;
        MethodHandle animated = null;
        try {
            Class<?> api = Class.forName(API);
            Object instance = api.getField("INSTANCE").get(null);
            MethodHandles.Lookup lookup = MethodHandles.publicLookup();
            mark = lookup.findVirtual(api, "markSpriteActive",
                MethodType.methodType(void.class, TextureAtlasSprite.class)).bindTo(instance);
            animated = lookup.findVirtual(api, "hasAnimation",
                MethodType.methodType(boolean.class, TextureAtlasSprite.class)).bindTo(instance);
        } catch (ClassNotFoundException e) {
            // No Sodium: vanilla animates every texture, nothing to do.
        } catch (ReflectiveOperationException | RuntimeException e) {
            LogUtils.getLogger().warn(
                "[DungeonTrain] Sodium's sprite API was not found; animated blocks on carriages may stand still", e);
        }
        MARK_ACTIVE = mark;
        HAS_ANIMATION = animated;
    }

    private SodiumSpriteBridge() {
    }

    /** True if Sodium is installed and its sprite API answered. */
    public static boolean available() {
        return MARK_ACTIVE != null && HAS_ANIMATION != null;
    }

    /** True if Sodium holds an animation for this sprite. */
    public static boolean animated(TextureAtlasSprite sprite) {
        if (HAS_ANIMATION == null) {
            return false;
        }
        try {
            return (boolean) HAS_ANIMATION.invoke(sprite);
        } catch (Throwable t) {
            throw new IllegalStateException("Sodium hasAnimation failed", t);
        }
    }

    /** Tells Sodium the sprite is on screen, so its next animation frame is uploaded. */
    public static void markActive(TextureAtlasSprite sprite) {
        if (MARK_ACTIVE == null) {
            return;
        }
        try {
            MARK_ACTIVE.invoke(sprite);
        } catch (Throwable t) {
            throw new IllegalStateException("Sodium markSpriteActive failed", t);
        }
    }
}
