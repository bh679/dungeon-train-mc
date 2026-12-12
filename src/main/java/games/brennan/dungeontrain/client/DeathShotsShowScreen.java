package games.brennan.dungeontrain.client;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/**
 * {@code /dt cinematic loop} and {@code /dt cinematic <shot>}: the death camera's shots played on the
 * living player ({@link DeathCameraCycle#startShow}). Drives the camera each tick and draws its fades
 * and the shot's name; Left/Right step through the shots, Esc ends it. Does not pause the game, so
 * the train rolls on under the shots.
 */
public final class DeathShotsShowScreen extends Screen {

    private static final int TEXT_COLOR = 0xFFFFFFFF;
    private static final int BACKDROP_COLOR = 0x80000000;

    public DeathShotsShowScreen() {
        super(Component.literal("Cinematic"));
    }

    /** Start the show and open this screen over it; false when it cannot start. */
    public static boolean open(String shot) {
        net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
        if (!DeathCameraCycle.startShow(shot)) return false;
        // A show already up keeps its screen: replacing it would close it, and closing stops the new show.
        if (!(mc.screen instanceof DeathShotsShowScreen)) mc.setScreen(new DeathShotsShowScreen());
        return true;
    }

    /** {@code /dt cinematic stop}: close the show if one is up. */
    public static void close() {
        net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
        if (mc.screen instanceof DeathShotsShowScreen) mc.setScreen(null);
        DeathCameraCycle.stop();
    }

    @Override
    public void tick() {
        DeathCameraCycle.tick();
        // Ended under us (the player died, the level went): give the view back.
        if (!DeathCameraCycle.isShowing() && minecraft != null && minecraft.screen == this) minecraft.setScreen(null);
    }

    @Override
    public void removed() {
        if (DeathCameraCycle.isShowing()) DeathCameraCycle.stop();
        super.removed();
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == InputConstants.KEY_LEFT) {
            DeathCameraCycle.previous();
            return true;
        }
        if (keyCode == InputConstants.KEY_RIGHT) {
            DeathCameraCycle.next();
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        float black = DeathCameraCycle.blackAlpha(partialTick);
        if (black > 0.0f) g.fill(0, 0, this.width, this.height, scaleAlpha(0xFF000000, black));
        String label = DeathCameraCycle.reviewLabel();
        if (label != null && minecraft != null) {
            g.fill(4, 4, 8 + minecraft.font.width(label) * 2, 8 + minecraft.font.lineHeight * 2, BACKDROP_COLOR);
            g.pose().pushPose();
            g.pose().scale(2.0f, 2.0f, 1.0f);
            g.drawString(minecraft.font, label, 3, 3, TEXT_COLOR, true);
            g.pose().popPose();
        }
    }

    /** The world shows through untouched: no menu blur or dim. */
    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
    }

    private static int scaleAlpha(int argb, float f) {
        int a = Math.round(((argb >>> 24) & 0xFF) * f);
        return (a << 24) | (argb & 0xFFFFFF);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
