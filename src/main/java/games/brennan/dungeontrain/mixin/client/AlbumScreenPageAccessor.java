package games.brennan.dungeontrain.mixin.client;

import com.mojang.datafixers.util.Either;
import io.github.mortuusars.exposure.client.gui.screen.element.TextBlock;
import io.github.mortuusars.exposure.client.gui.screen.element.textbox.TextBox;
import io.github.mortuusars.exposure.util.Side;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Exposure's album page widget ({@code AlbumScreen.Page}) is a protected inner class: reach its side and note box. */
@Mixin(targets = "io.github.mortuusars.exposure.client.gui.screen.album.AlbumScreen$Page", remap = false)
public interface AlbumScreenPageAccessor {

    @Accessor("side")
    Side dungeontrain$side();

    @Accessor("noteWidget")
    Either<TextBox, TextBlock> dungeontrain$noteWidget();
}
