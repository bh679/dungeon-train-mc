package games.brennan.dungeontrain.mixin;

import games.brennan.dungeontrain.narrative.ShelfBookLoader;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.block.entity.ChiseledBookShelfBlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Tells {@link ShelfBookLoader} a chiseled bookshelf has just had its contents read from saved data, so
 * its books can be picked before a player looks at them.
 *
 * <p>Target: {@code ChiseledBookShelfBlockEntity#loadAdditional(CompoundTag, HolderLookup.Provider)}
 * (1.21.1 Mojmap). It is the one place every way of loading a shelf passes through: a chunk read from
 * disk, a train carriage or dimensional tile coming back, and a template stamp. No event covers all
 * of those, and the ones that exist fire per chunk rather than per shelf.</p>
 *
 * <p>The shelf may have no level yet here and may be loading off the server thread, so this only
 * queues it; the loader does the work on the next server tick, and ignores a shelf that never reaches
 * a server level (the client's copy, say).</p>
 */
@Mixin(ChiseledBookShelfBlockEntity.class)
public abstract class ChiseledBookShelfBlockEntityLoadMixin {

    @Inject(method = "loadAdditional", at = @At("TAIL"))
    private void dungeontrain$queueShelfBooks(CompoundTag tag, HolderLookup.Provider registries, CallbackInfo ci) {
        ShelfBookLoader.onContentsLoaded((ChiseledBookShelfBlockEntity) (Object) this);
    }
}
