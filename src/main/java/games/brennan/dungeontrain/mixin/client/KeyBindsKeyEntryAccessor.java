package games.brennan.dungeontrain.mixin.client;

import net.minecraft.client.KeyMapping;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.options.controls.KeyBindsList;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Read access to one Controls row: which key it edits and its change button ({@link games.brennan.dungeontrain.client.ModKeysLink}). */
@Mixin(KeyBindsList.KeyEntry.class)
public interface KeyBindsKeyEntryAccessor {

    @Accessor("key")
    KeyMapping dungeontrain$getKey();

    @Accessor("changeButton")
    Button dungeontrain$getChangeButton();
}
