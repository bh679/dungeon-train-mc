package games.brennan.dungeontrain.client.perks;

import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;

import java.util.List;

/**
 * Mob faces for the Persuade Enemy gifts menu ({@link PersuadeGiftsPane}), cut from each mob's own texture
 * so resource packs apply and no mob art is copied here. One face stands for each of the perk's gift
 * groups; the mob it shows decides which gifts are listed.
 */
final class MobFaces {

    /** A patch of a texture, in texels, drawn {@code dx, dy} texels into the face. */
    record Layer(ResourceLocation texture, int texW, int texH, int u, int v, int w, int h, float dx, float dy) {}

    /** One gift group's face: the mob shown, and its layers back to front. {@code w} by {@code h} texels. */
    record Face(String group, ResourceLocation mob, int w, int h, List<Layer> layers) {}

    static final List<Face> ALL = List.of(
        new Sheet("zombies", "zombie", "zombie/zombie", 64, 64).face(8, 8, 8, 8),
        new Sheet("zombified_piglins", "zombified_piglin", "piglin/zombified_piglin", 64, 64)
            .face(8, 8, 10, 8, 32, 2, 4, 4, 3, 4),
        new Sheet("crimson_walkers", "luminous_monsters:crimson_walker", "luminous_monsters:textures/entities/crimsonwalker.png", 64, 64)
            .face(8, 8, 8, 8),
        new Sheet("illagers", "pillager", "illager/pillager", 64, 64).face(8, 8, 8, 10, 26, 2, 2, 3, 3, 7),
        new Sheet("deep_dark", "warden", "warden/warden", 128, 128).face(10, 42, 16, 16),
        new Sheet("skeletons", "skeleton", "skeleton/skeleton", 64, 32).face(8, 8, 8, 8),
        new Sheet("creepers", "creeper", "creeper/creeper", 64, 32).face(8, 8, 8, 8),
        new Sheet("spiders", "spider", "spider/spider", 64, 32).face(40, 12, 8, 8),
        new Sheet("piglins", "piglin", "piglin/piglin", 64, 64).face(8, 8, 10, 8, 32, 2, 4, 4, 3, 4),
        new Sheet("hoglins", "hoglin", "hoglin/hoglin", 128, 64).face(80, 20, 14, 6),
        // the jaw sits behind the open mouth
        withOverlay(new Sheet("ender", "enderman", "enderman/enderman", 64, 32).face(8, 24, 8, 8, 8, 8, 8, 8, 0, 0),
            "enderman/enderman_eyes", 64, 32, 8, 8),
        new Sheet("slimes", "slime", "slime/slime", 64, 32).face(6, 22, 6, 6, 34, 2, 2, 2, 0, 1, 34, 6, 2, 2, 4, 1, 33, 9, 1, 1, 3, 4),
        new Sheet("fire", "blaze", "blaze", 64, 32).face(8, 8, 8, 8),
        // the brows stick out either side of the head
        new Sheet("breezes", "breeze", "breeze/breeze", 32, 32).whole(10, 8, 8, 8, 8, 8, 1, 0, 8, 28, 10, 3, 0, 3),
        new Sheet("guardians", "guardian", "guardian", 64, 64).face(16, 16, 12, 12, 9, 1, 2, 2, 5, 5),
        withOverlay(new Sheet("phantoms", "phantom", "phantom", 64, 64).face(5, 5, 7, 3), "phantom_eyes", 64, 64, 5, 5),
        // its face is only 3 by 2 texels, so the whole body from above, head to tail
        new Sheet("silverfish", "silverfish", "silverfish", 64, 32).whole(6, 17, 2, 0, 3, 2, 1.5F, 0, 2, 4, 4, 2, 1, 2,
            3, 9, 6, 3, 0, 4, 3, 16, 3, 3, 1.5F, 7, 3, 22, 2, 3, 2, 10, 13, 0, 2, 2, 2, 13, 15, 4, 1, 2, 2.5F, 15),
        new Sheet("creakings", "creaking", "creaking/creaking", 64, 64).face(6, 6, 6, 10),
        new Sheet("nether_oddities", "betternether:naga", "betternether:textures/entity/naga.png", 64, 64).face(10, 10, 10, 10),
        new Sheet("wolves", "wolf", "wolf/wolf", 64, 32).face(4, 4, 6, 6, 4, 14, 3, 3, 1.5F, 3),
        new Sheet("fish_eaters", "polar_bear", "bear/polarbear", 128, 64).face(7, 7, 7, 7, 3, 47, 5, 3, 1, 4),
        new Sheet("pandas", "panda", "panda/panda", 64, 64).face(9, 15, 13, 10, 47, 18, 7, 5, 3, 5),
        new Sheet("bees", "bee", "bee/bee", 64, 64).face(10, 10, 7, 7),
        new Sheet("llamas", "llama", "llama/creamy", 128, 64).face(6, 20, 8, 8, 9, 9, 4, 4, 2, 2),
        new Sheet("iron_golems", "iron_golem", "iron_golem/iron_golem", 128, 128).face(8, 8, 8, 10, 26, 2, 2, 3, 3, 7));

    private MobFaces() {}

    /** A mob and its texture. A bare texture name is a vanilla entity texture. */
    private record Sheet(String group, String mob, String texture, int texW, int texH) {

        /** The face patch ({@code u, v, w, h}), then any patches over it as {@code u, v, w, h, dx, dy}. */
        Face face(int u, int v, int w, int h, float... over) {
            float[] patches = new float[over.length + 6];
            patches[0] = u;
            patches[1] = v;
            patches[2] = w;
            patches[3] = h;
            System.arraycopy(over, 0, patches, 6, over.length);
            return whole(w, h, patches);
        }

        /** A {@code w} by {@code h} picture put together from patches, each {@code u, v, w, h, dx, dy}. */
        Face whole(int w, int h, float... patches) {
            ResourceLocation tex = textureOf(texture);
            List<Layer> layers = new java.util.ArrayList<>();
            for (int i = 0; i + 5 < patches.length; i += 6) {
                layers.add(new Layer(tex, texW, texH, (int) patches[i], (int) patches[i + 1], (int) patches[i + 2],
                    (int) patches[i + 3], patches[i + 4], patches[i + 5]));
            }
            return new Face(group, ResourceLocation.parse(mob), w, h, List.copyOf(layers));
        }
    }

    private static ResourceLocation textureOf(String name) {
        return name.indexOf(':') >= 0 ? ResourceLocation.parse(name)
            : ResourceLocation.withDefaultNamespace("textures/entity/" + name + ".png");
    }

    /** {@code face} with another texture's patch of the same size over it (glowing eyes). */
    private static Face withOverlay(Face face, String texture, int texW, int texH, int u, int v) {
        List<Layer> layers = new java.util.ArrayList<>(face.layers());
        layers.add(new Layer(textureOf(texture), texW, texH, u, v, face.w(), face.h(), 0, 0));
        return new Face(face.group(), face.mob(), face.w(), face.h(), List.copyOf(layers));
    }

    /** Draws {@code face} centred in a {@code size} square, its longer side filling it. */
    static void draw(GuiGraphics g, Face face, int x, int y, int size, float alpha) {
        float scale = size / (float) Math.max(face.w(), face.h());
        RenderSystem.enableBlend();
        g.setColor(1F, 1F, 1F, alpha);
        g.pose().pushPose();
        g.pose().translate(x + (size - face.w() * scale) / 2F, y + (size - face.h() * scale) / 2F, 0);
        g.pose().scale(scale, scale, 1F);
        for (Layer l : face.layers()) {
            g.pose().pushPose();
            g.pose().translate(l.dx(), l.dy(), 0);
            g.blit(l.texture(), 0, 0, l.w(), l.h(), l.u(), l.v(), l.w(), l.h(), l.texW(), l.texH());
            g.pose().popPose();
        }
        g.pose().popPose();
        g.setColor(1F, 1F, 1F, 1F);
    }
}
