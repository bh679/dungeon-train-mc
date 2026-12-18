package games.brennan.dungeontrain.client.menu;

import com.mojang.blaze3d.systems.RenderSystem;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.client.links.SocialLinks.Social;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;

import java.util.Map;

/**
 * A square icon for one of Dungeon Train's social accounts: the platform's colour as a rounded
 * tile (corners nipped like {@link DiscordIconButton}'s) with its mark on top. The marks are 24×24
 * white sprites in {@code textures/gui/social/}, made by {@code scripts/social-icons/render.py}.
 */
@OnlyIn(Dist.CLIENT)
public final class SocialIconButton extends Button {

    /** The sprites' own size: GUI scales 2 and 4 draw them pixel for pixel. */
    private static final int SPRITE = 24;

    /** Tile and mark colours per platform id; tile, tile on hover, mark (all ARGB). */
    private record Look(int tile, int hover, int mark) {}

    private static final int WHITE = 0xFFFFFFFF;
    private static final Look DARK = new Look(0xFF1A1A1A, 0xFF3A3A3A, WHITE);
    private static final Map<String, Look> LOOKS = Map.of(
            "youtube", new Look(0xFFFF0000, 0xFFFF4040, WHITE),
            "instagram", new Look(0xFFD62976, 0xFFE64B8F, WHITE),
            "facebook", new Look(0xFF1877F2, 0xFF4A95F5, WHITE),
            "bluesky", new Look(0xFF0085FF, 0xFF40A3FF, WHITE),
            "twitch", new Look(0xFF9146FF, 0xFFA86BFF, WHITE),
            // Kick's mark is its green on black, as on its own site.
            "kick", new Look(0xFF1A1A1A, 0xFF3A3A3A, 0xFF53FC18));

    private final Social social;

    public SocialIconButton(Social social, int size, Component narration, OnPress onPress) {
        super(0, 0, size, size, narration, onPress, DEFAULT_NARRATION);
        this.social = social;
    }

    @Override
    protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        draw(g, social.id(), getX(), getY(), getWidth(), getHeight(), isHoveredOrFocused());
    }

    /**
     * One platform's icon in the given box: its tile colour, corners nipped, and its mark centred
     * on top. Shared with {@link SocialsToggleButton}, which cycles through them.
     */
    static void draw(GuiGraphics g, String id, int x, int y, int w, int h, boolean hovered) {
        Look look = LOOKS.getOrDefault(id, DARK);
        int s = Math.min(w, h);
        int body = hovered ? look.hover() : look.tile();
        int inset = Math.max(1, Math.round(s * 0.08F));
        g.fill(x + inset, y, x + w - inset, y + h, body);
        g.fill(x, y + inset, x + w, y + h - inset, body);

        ResourceLocation sprite = ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID,
                "textures/gui/social/" + id + ".png");
        int mark = Math.max(8, Math.round(s * 2 / 3F));
        int mx = x + (w - mark) / 2;
        int my = y + (h - mark) / 2;
        RenderSystem.enableBlend();
        g.setColor(((look.mark() >> 16) & 0xFF) / 255F, ((look.mark() >> 8) & 0xFF) / 255F,
                (look.mark() & 0xFF) / 255F, 1F);
        g.blit(sprite, mx, my, mark, mark, 0F, 0F, SPRITE, SPRITE, SPRITE, SPRITE);
        g.setColor(1F, 1F, 1F, 1F);
        RenderSystem.disableBlend();
    }
}
