package games.brennan.dungeontrain.client.render;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import games.brennan.dungeontrain.block.stage.StagePedestalBlockEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;

import java.util.List;

/**
 * Shows loot floating and spinning on top of a Stage Pedestal: its linked pool's items one after another,
 * {@link #TICKS_PER_ITEM} ticks each, so a builder sees what the pedestal can hold. Without a pool it shows the
 * one item it holds.
 */
public final class StagePedestalRenderer implements BlockEntityRenderer<StagePedestalBlockEntity> {

    /** How long each preview item shows. */
    static final int TICKS_PER_ITEM = 30;
    /** Height of the item's centre above the block's base; the pedestal top is at 1.0. */
    private static final double ITEM_Y = 1.3;

    public StagePedestalRenderer(BlockEntityRendererProvider.Context context) {}

    @Override
    public void render(StagePedestalBlockEntity be, float partialTick, PoseStack pose, MultiBufferSource buffers,
                       int light, int overlay) {
        if (be.getLevel() == null) return;
        long ticks = be.getLevel().getGameTime();
        ItemStack stack = shown(be.preview(), be.getItem(0), ticks);
        if (stack.isEmpty()) return;
        float time = ticks + partialTick;
        pose.pushPose();
        pose.translate(0.5, ITEM_Y + Math.sin(time / 10.0) * 0.05, 0.5);
        pose.mulPose(Axis.YP.rotationDegrees(time * 3f));
        pose.scale(0.75f, 0.75f, 0.75f);
        Minecraft.getInstance().getItemRenderer().renderStatic(stack, ItemDisplayContext.GROUND, light,
            OverlayTexture.NO_OVERLAY, pose, buffers, be.getLevel(), (int) be.getBlockPos().asLong());
        pose.popPose();
    }

    /** The preview item for this moment, or {@code held} when there is no preview. */
    static ItemStack shown(List<Item> preview, ItemStack held, long ticks) {
        if (preview.isEmpty()) return held;
        int i = (int) Math.floorMod(ticks / TICKS_PER_ITEM, (long) preview.size());
        return new ItemStack(preview.get(i));
    }
}
