package games.brennan.dungeontrain.mixin;

import games.brennan.dungeontrain.block.VaultGreen;
import games.brennan.dungeontrain.block.VaultTribute;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.VaultBlock;
import net.minecraft.world.level.block.entity.vault.VaultBlockEntity;
import net.minecraft.world.level.block.entity.vault.VaultState;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.phys.BlockHitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Gives the vanilla vault DT's extra types: a {@link VaultGreen#GREEN} property and a
 * {@link VaultTribute#TRIBUTE} property beside vanilla's {@code ominous}. A vault saved or templated
 * before either existed loads with both false, so every existing vault keeps its type.
 *
 * <p>A tribute vault also opens with an empty hand: vanilla only reacts to a held item, so the empty-hand
 * use runs vanilla's own {@code tryInsertKey} with no stack, which {@code VaultServerMixin} lets through for
 * a tribute vault.</p>
 */
@Mixin(VaultBlock.class)
public abstract class VaultBlockMixin extends BaseEntityBlock {

    private VaultBlockMixin(BlockBehaviour.Properties properties) {
        super(properties);
    }

    @Inject(method = "createBlockStateDefinition", at = @At("TAIL"))
    private void dungeontrain$addGreen(StateDefinition.Builder<Block, BlockState> builder, CallbackInfo ci) {
        builder.add(VaultGreen.GREEN);
        builder.add(VaultTribute.TRIBUTE);
    }

    // A boolean property's first value is true, so the default state has to say false.
    @Inject(method = "<init>", at = @At("TAIL"))
    private void dungeontrain$defaultNotGreen(BlockBehaviour.Properties properties, CallbackInfo ci) {
        registerDefaultState(defaultBlockState().setValue(VaultGreen.GREEN, false).setValue(VaultTribute.TRIBUTE, false));
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player,
                                               BlockHitResult hit) {
        if (!VaultTribute.isTribute(state) || state.getValue(VaultBlock.STATE) != VaultState.ACTIVE) {
            return super.useWithoutItem(state, level, pos, player, hit);
        }
        if (!(level instanceof ServerLevel server)) return InteractionResult.CONSUME;
        if (!(server.getBlockEntity(pos) instanceof VaultBlockEntity vault)) return InteractionResult.PASS;
        VaultBlockEntity.Server.tryInsertKey(server, pos, state, vault.getConfig(), vault.getServerData(),
            vault.getSharedData(), player, ItemStack.EMPTY);
        return InteractionResult.SUCCESS;
    }
}
