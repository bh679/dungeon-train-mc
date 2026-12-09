package games.brennan.dungeontrain.mixin.client;

import net.minecraft.client.gui.screens.options.controls.KeyBindsList;
import net.minecraft.client.gui.screens.options.controls.KeyBindsScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * Read access to the Controls screen's key list, so Options &gt; Dungeon Train &gt; Mods can open it
 * scrolled to one mod's keys ({@link games.brennan.dungeontrain.client.ModKeysLink}).
 */
@Mixin(KeyBindsScreen.class)
public interface KeyBindsScreenAccessor {

    @Accessor("keyBindsList")
    KeyBindsList dungeontrain$getKeyBindsList();
}
