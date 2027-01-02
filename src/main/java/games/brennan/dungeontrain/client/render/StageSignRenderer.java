package games.brennan.dungeontrain.client.render;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import games.brennan.dungeontrain.block.stage.StageSigns;
import games.brennan.dungeontrain.client.menu.ClientStagePalette;
import games.brennan.dungeontrain.editor.StageBlockReplacer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.Sheets;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.SignRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SignBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.HangingSignBlockEntity;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.Map;

/**
 * Draws a placed Stage Sign the way {@link StagePlaceholderBakedModel} draws the other placeholders: the
 * selected stage's real sign, the stage tile half over it, and the sign's own text on top. With no stage
 * selected it is the plain stage sign.
 *
 * <p>The real sign is drawn by its own renderer from a blank stand-in, so modded signs look right. Both boards
 * go through one translucent sign-sheet buffer: coplanar layers only blend in the order they are queued when
 * they share a buffer, and vanilla's own sign sheet is flushed last.</p>
 */
public final class StageSignRenderer<T extends SignBlockEntity> implements BlockEntityRenderer<T> {

    private static final RenderType BOARDS = RenderType.entityTranslucent(Sheets.SIGN_SHEET);

    /** Vanilla's renderer for this kind of sign. */
    private final SignRenderer vanilla;

    /** Blank stand-ins for the real signs, by state; dropped when the level changes. */
    private final Map<BlockState, BlockEntity> standIns = new HashMap<>();
    @Nullable
    private Level standInLevel;

    public StageSignRenderer(SignRenderer vanilla) {
        this.vanilla = vanilla;
    }

    @Override
    public void render(T sign, float partialTick, PoseStack pose, MultiBufferSource buffers, int light, int overlay) {
        BlockEntity real = standIn(sign);
        if (real == null) {
            vanilla.render(sign, partialTick, pose, buffers, light, overlay);
            return;
        }
        MultiBufferSource boards = type -> buffers.getBuffer(type == Sheets.signSheet() ? BOARDS : type);
        renderStandIn(real, partialTick, pose, boards, light, overlay);
        vanilla.render(sign, partialTick, pose, type -> type == Sheets.signSheet()
            ? new Faded(buffers.getBuffer(BOARDS), StagePlaceholderBakedModel.BLEND_ALPHA)
            : buffers.getBuffer(type), light, overlay);
    }

    private static <E extends BlockEntity> void renderStandIn(E real, float partialTick, PoseStack pose,
                                                              MultiBufferSource buffers, int light, int overlay) {
        BlockEntityRenderer<E> renderer = Minecraft.getInstance().getBlockEntityRenderDispatcher().getRenderer(real);
        if (renderer != null) renderer.render(real, partialTick, pose, buffers, light, overlay);
    }

    /** A blank sign of the block this one becomes in the selected stage, or null when there is none to show. */
    @Nullable
    private BlockEntity standIn(T sign) {
        String id = ClientStagePalette.resolved(
            sign instanceof HangingSignBlockEntity ? StageSigns.HANGING_SIGN : StageSigns.SIGN);
        ResourceLocation rl = id == null ? null : ResourceLocation.tryParse(id);
        if (rl == null || !BuiltInRegistries.BLOCK.containsKey(rl)) return null;
        Block target = StageSigns.mountedLike(sign.getBlockState(), BuiltInRegistries.BLOCK.get(rl));
        if (!(target instanceof SignBlock signBlock) || target == sign.getBlockState().getBlock()) return null;
        if (standInLevel != sign.getLevel()) {
            standIns.clear();
            standInLevel = sign.getLevel();
        }
        return standIns.computeIfAbsent(StageBlockReplacer.transfer(sign.getBlockState(), target), state -> {
            BlockEntity be = signBlock.newBlockEntity(BlockPos.ZERO, state);
            if (be != null && standInLevel != null) be.setLevel(standInLevel);
            return be;
        });
    }

    @Override
    public AABB getRenderBoundingBox(T sign) {
        return vanilla.getRenderBoundingBox(sign);
    }

    /** Passes vertices on with their opacity scaled by {@code alpha}. */
    private record Faded(VertexConsumer out, float alpha) implements VertexConsumer {
        @Override
        public VertexConsumer addVertex(float x, float y, float z) {
            out.addVertex(x, y, z);
            return this;
        }

        @Override
        public VertexConsumer setColor(int r, int g, int b, int a) {
            out.setColor(r, g, b, Math.round(a * alpha));
            return this;
        }

        @Override
        public VertexConsumer setUv(float u, float v) {
            out.setUv(u, v);
            return this;
        }

        @Override
        public VertexConsumer setUv1(int u, int v) {
            out.setUv1(u, v);
            return this;
        }

        @Override
        public VertexConsumer setUv2(int u, int v) {
            out.setUv2(u, v);
            return this;
        }

        @Override
        public VertexConsumer setNormal(float x, float y, float z) {
            out.setNormal(x, y, z);
            return this;
        }
    }
}
