package games.brennan.dungeontrain.compat;

import games.brennan.dungeontrain.client.AdvancementCountsClient;
import games.brennan.dungeontrain.net.AdvancementCountPacket;
import net.minecraft.advancements.AdvancementProgress;
import net.minecraft.client.gui.Font;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

import java.util.Locale;

/**
 * The hover title bar of an advancement that counts something ({@link AdvancementCountPacket}): filled as far
 * as the count has got, with "250K/1M" at its end. Shared by the vanilla and Better Advancements widget
 * mixins. The numbers are shortened because the box is drawn from a 200 pixel wide sprite.
 */
public final class AdvancementCountBar {

    private static final long THOUSAND = 1_000L;
    private static final long MILLION = 1_000_000L;
    /** Clear space between the title and the count, as vanilla leaves. */
    private static final int GAP = 8;

    private AdvancementCountBar() {}

    /** The text at the end of {@code id}'s title bar, or {@code original} when it counts nothing or is earned. */
    @Nullable
    public static Component text(@Nullable ResourceLocation id, @Nullable AdvancementProgress progress,
                                 @Nullable Component original) {
        AdvancementCountPacket.Entry entry = counting(id, progress);
        return entry == null ? original : text(entry.count(), entry.target());
    }

    /** How full {@code id}'s title bar is, or {@code original} when it counts nothing or is earned. */
    public static float percent(@Nullable ResourceLocation id, @Nullable AdvancementProgress progress, float original) {
        AdvancementCountPacket.Entry entry = counting(id, progress);
        return entry == null ? original : fraction(entry.count(), entry.target());
    }

    /** The widest {@link #text} gets for {@code id}, with its gap: what the title bar needs beyond the title. */
    public static int width(@Nullable ResourceLocation id, Font font) {
        AdvancementCountPacket.Entry entry = AdvancementCountsClient.get(id);
        return entry == null ? 0 : font.width(text(888_800L, entry.target())) + GAP;
    }

    @Nullable
    private static AdvancementCountPacket.Entry counting(@Nullable ResourceLocation id,
                                                         @Nullable AdvancementProgress progress) {
        return progress != null && progress.isDone() ? null : AdvancementCountsClient.get(id);
    }

    private static Component text(long count, long target) {
        return Component.translatable("advancements.progress", compact(count), compact(target));
    }

    /** {@code count} of {@code target}, from 0 up to just short of full: only an earned one reads as full. */
    static float fraction(long count, long target) {
        if (target <= 0 || count <= 0) return 0F;
        return Math.min(0.99F, (float) ((double) count / target));
    }

    /** {@code n} in at most a few characters, rounded down so it never claims more: 950, 12.3K, 1M. */
    static String compact(long n) {
        if (n < THOUSAND) return Long.toString(Math.max(0, n));
        long unit = n < MILLION ? THOUSAND : MILLION;
        String suffix = unit == THOUSAND ? "K" : "M";
        long tenths = n / (unit / 10);
        return tenths % 10 == 0 ? tenths / 10 + suffix
            : String.format(Locale.ROOT, "%d.%d%s", tenths / 10, tenths % 10, suffix);
    }
}
