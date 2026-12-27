package games.brennan.dungeontrain.mixin.client;

import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.inventory.AnvilScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * The anvil's item-name box, which a Live Eye stream checks before it shows the anvil
 * ({@link games.brennan.dungeontrain.client.live.StreamableScreens}).
 */
@Mixin(AnvilScreen.class)
public interface AnvilScreenNameAccessor {

    @Accessor("name")
    EditBox dungeontrain$getName();
}
