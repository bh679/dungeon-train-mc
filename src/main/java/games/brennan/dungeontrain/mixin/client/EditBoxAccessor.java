package games.brennan.dungeontrain.mixin.client;

import net.minecraft.client.gui.components.EditBox;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** The selection anchor, which {@code client.widget.ExpandingEditBox} needs to draw a wrapped selection. */
@Mixin(EditBox.class)
public interface EditBoxAccessor {

    @Accessor("highlightPos")
    int dungeontrain$highlightPos();
}
