package games.brennan.dungeontrain.compat;

import io.github.mortuusars.exposure.world.item.camera.CameraItem;
import io.github.mortuusars.exposure.world.item.camera.CameraSettings;
import io.github.mortuusars.exposure.world.sound.Sound;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.gameevent.GameEvent;

/**
 * Raises and lowers a held camera's viewfinder, on every Exposure version DT accepts.
 *
 * <p>Never call {@code CameraItem#activate} or {@code #deactivate}: Exposure 1.9.21 changed their
 * parameters from {@code (Entity, ItemStack)} to {@code (Entity, Entity, ItemStack)}, so a jar built
 * against either one crashes on the other with a {@link NoSuchMethodError}. These two do what those
 * do, from calls that are the same in both. {@code ExposureViewfinderTest} keeps the changed ones out.</p>
 */
final class ExposureViewfinder {

    // Exposure's own viewfinder sound settings.
    private static final float VOLUME = 0.35f;
    private static final float PITCH = 0.9f;
    private static final float PITCH_VARIETY = 0.2f;

    private ExposureViewfinder() {}

    /** The stack goes active, with the open sound. The caller sets the holder's active camera. */
    static void raise(Entity holder, CameraItem item, ItemStack camera) {
        item.setActive(camera, true);
        item.setDisassembled(camera, false);
        announce(holder, item.getViewfinderOpenSound());
    }

    /** The stack goes inactive, with the close sound. The caller clears the holder's active camera. */
    static void lower(Entity holder, CameraItem item, ItemStack camera) {
        item.setActive(camera, false);
        CameraSettings.SELFIE_MODE.set(camera, false);
        announce(holder, item.getViewfinderCloseSound());
    }

    private static void announce(Entity holder, SoundEvent sound) {
        Sound.play(holder, sound, holder.getSoundSource(), VOLUME, PITCH, PITCH_VARIETY);
        holder.gameEvent(GameEvent.EQUIP);
    }
}
