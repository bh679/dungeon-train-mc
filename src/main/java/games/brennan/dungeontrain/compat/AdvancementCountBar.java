package games.brennan.dungeontrain.compat;

import games.brennan.dungeontrain.client.AdvancementCountsClient;
import games.brennan.dungeontrain.net.AdvancementCountPacket;
import net.minecraft.advancements.AdvancementProgress;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

/**
 * The hover title bar of an advancement that counts something ({@link AdvancementCountPacket}): filled as far
 * as the count has got, with no number on it. Shared by the vanilla and Better Advancements widget mixins.
 */
public final class AdvancementCountBar {

    private AdvancementCountBar() {}

    /** How full {@code id}'s title bar is, or {@code original} when it counts nothing or is earned. */
    public static float percent(@Nullable ResourceLocation id, @Nullable AdvancementProgress progress, float original) {
        if (progress != null && progress.isDone()) return original;
        AdvancementCountPacket.Entry entry = AdvancementCountsClient.get(id);
        return entry == null ? original : fraction(entry.count(), entry.target());
    }

    /** {@code count} of {@code target}, from 0 up to just short of full: only an earned one reads as full. */
    static float fraction(long count, long target) {
        if (target <= 0 || count <= 0) return 0F;
        return Math.min(0.99F, (float) ((double) count / target));
    }
}
