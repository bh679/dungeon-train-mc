package games.brennan.dungeontrain.client;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import org.slf4j.Logger;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * Shows the photo that earned an advancement, as the print it was in game — on its own paper — with the
 * advancement's title beneath it. Opened
 * by clicking the earned advancement ({@link EarnedPhotos#tryOpen}), drawn over the advancements screen;
 * a click anywhere or Esc puts it away. Photos from before a reset are on further pages ({@link EarnedPhotoPages}). A screen of DT's own — not Exposure's photograph screen — so the burn-after-viewing and
 * Tribute hooks that watch that screen never see it.
 */
public final class EarnedPhotoScreen extends Screen {

    private static final Logger LOGGER = LogUtils.getLogger();
    private static final ResourceLocation TEXTURE =
            ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, "earned_photo/view");
    private static final int CAPTION = 18;
    /** Extra room under the title for the page row, when there is more than one page. */
    private static final int PAGER = 14;
    /** Depth the overlay draws at: above the advancements screen's item icons and tooltips. */
    private static final float OVERLAY_Z = 1000F;

    private final Screen parent;
    private final List<Page> pages;
    private int page;
    /** Where the page row was last drawn. */
    private int pagerY;
    private DynamicTexture texture;
    private int imageWidth;
    private int imageHeight;

    /** One photo and the page name shown over the arrows. */
    public record Page(Component name, Path file) {}

    /** @param pages at least one */
    public EarnedPhotoScreen(Screen parent, Component title, List<Page> pages) {
        super(title);
        this.parent = parent;
        this.pages = pages;
    }

    private boolean paged() {
        return pages.size() > 1;
    }

    private void turn(int step) {
        int next = EarnedPhotoPager.moved(page, step, pages.size());
        if (next == page) return;
        page = next;
        releaseTexture();
        load();
    }

    @Override
    protected void init() {
        // Drawn over the advancements screen: keep it laid out for the current window size.
        if (parent != null && (parent.width != width || parent.height != height)) {
            parent.resize(minecraft, width, height);
        }
        load();
    }

    private void load() {
        if (texture != null) return;
        Path file = pages.get(page).file();
        try (InputStream in = Files.newInputStream(file)) {
            NativeImage image = NativeImage.read(in);
            imageWidth = image.getWidth();
            imageHeight = image.getHeight();
            texture = new DynamicTexture(image);
            minecraft.getTextureManager().register(TEXTURE, texture);
        } catch (IOException | RuntimeException e) {
            LOGGER.warn("[DungeonTrain] Couldn't open the advancement photo {}: {}", file, e.toString());
            onClose();
        }
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        if (texture == null || imageWidth <= 0 || imageHeight <= 0) return;
        int caption = paged() ? CAPTION + PAGER : CAPTION;
        int maxSide = Math.min(width, height) - caption - 40;
        float scale = Math.min((float) maxSide / imageWidth, (float) maxSide / imageHeight);
        int w = Math.max(1, Math.round(imageWidth * scale));
        int h = Math.max(1, Math.round(imageHeight * scale));
        int x = (width - w) / 2;
        int y = (height - h - caption) / 2;
        g.pose().pushPose();
        g.pose().translate(0, 0, OVERLAY_Z);
        // The kept image is already the print on its paper, torn edges and all — drawn as is.
        RenderSystem.enableBlend();
        g.blit(TEXTURE, x, y, w, h, 0, 0, imageWidth, imageHeight, imageWidth, imageHeight);
        RenderSystem.disableBlend();
        g.drawString(font, title, (width - font.width(title)) / 2, y + h + 8, 0xFFFFFFFF, true);
        pagerY = y + h + 8 + PAGER;
        if (paged()) EarnedPhotoPager.draw(g, font, pages.get(page).name(), page, pages.size(), width, pagerY, mouseX, mouseY);
        g.pose().popPose();
    }

    /** The advancements screen stays visible underneath, dimmed — not the blurred world. */
    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        if (parent != null) {
            parent.render(g, -1, -1, partialTick);
        } else {
            super.renderBackground(g, mouseX, mouseY, partialTick);
        }
        // Above everything the advancements screen drew — its item icons sit at a raised depth.
        g.pose().pushPose();
        g.pose().translate(0, 0, OVERLAY_Z);
        g.fill(0, 0, width, height, 0xA0000000);
        g.pose().popPose();
    }

    /** A click anywhere but a page arrow puts the print away. */
    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        int step = paged() ? EarnedPhotoPager.hit(mouseX, mouseY, width, pagerY) : 0;
        if (step != 0) {
            turn(step);
            return true;
        }
        onClose();
        return true;
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (paged() && EarnedPhotoPager.turn(keyCode) != 0) {
            turn(EarnedPhotoPager.turn(keyCode));
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public void onClose() {
        minecraft.setScreen(parent);
    }

    @Override
    public void removed() {
        releaseTexture();
        super.removed();
    }

    private void releaseTexture() {
        if (texture == null) return;
        minecraft.getTextureManager().release(TEXTURE);
        texture = null;
    }

    /** Pauses when the screen it opened over does (the advancements screen), so the train doesn't run on behind it. */
    @Override
    public boolean isPauseScreen() {
        return parent != null && parent.isPauseScreen();
    }
}
