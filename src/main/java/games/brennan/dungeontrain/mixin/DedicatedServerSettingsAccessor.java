package games.brennan.dungeontrain.mixin;

import net.minecraft.server.dedicated.DedicatedServer;
import net.minecraft.server.dedicated.DedicatedServerSettings;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * Exposes {@code DedicatedServer#settings} (private): the live {@code server.properties} holder, whose
 * {@code update} both swaps the in-memory properties and writes the file. Dungeon Train queues a
 * difficulty change for the next restart through it ({@code DifficultyChangeConfirmEvents#queueForRestart}).
 */
@Mixin(DedicatedServer.class)
public interface DedicatedServerSettingsAccessor {

    @Accessor("settings")
    DedicatedServerSettings dungeontrain$settings();
}
