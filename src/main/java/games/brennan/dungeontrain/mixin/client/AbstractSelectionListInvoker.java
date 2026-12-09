package games.brennan.dungeontrain.mixin.client;

import net.minecraft.client.gui.components.AbstractSelectionList;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** Where a list row is drawn, to scroll to it and outline it ({@link games.brennan.dungeontrain.client.ModKeysLink}). */
@Mixin(AbstractSelectionList.class)
public interface AbstractSelectionListInvoker {

    @Invoker("getRowTop")
    int dungeontrain$getRowTop(int index);
}
