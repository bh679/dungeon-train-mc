package games.brennan.dungeontrain.client.perks;

import games.brennan.dungeontrain.perks.PerkBlockingPath;
import games.brennan.dungeontrain.perks.PerkRegistry;
import games.brennan.dungeontrain.perks.PerkTree;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.sounds.SoundEvents;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;

/**
 * A point turned down because its path is shut, shown where the stars are drawn: the stars it still needs
 * flash red ({@link #flash}) and the lines back to the open part of the tree go red ({@link #red}), with a
 * villager's "no". One at a time, shared by every view of the perks (the menu, its sky copy, the Engine
 * Star), so each shows the latest refusal for {@link #RED_MS}.
 *
 * @param path what is missing ({@link PerkBlockingPath})
 * @param at   when it was turned down, {@code Util.getMillis()}
 */
@OnlyIn(Dist.CLIENT)
public record PathDenial(PerkBlockingPath path, long at) {

    /** How long the blockers flash, and how many times in that span. */
    public static final long FLASH_MS = 900;
    public static final int FLASHES = 3;
    /** How long the path stays red: full for {@link #RED_HOLD_MS}, then fading to its own colour. */
    public static final long RED_MS = 1200, RED_HOLD_MS = 500;
    /** Two refusals closer than this together say "no" once. */
    static final long SAY_NO_ONCE_MS = 150;
    /** The red the path and the blockers turn (RGB). */
    public static final int RED = 0xE0453A;
    /** What a red-ish class (Knight) flashes instead, so its stars and lines still visibly change (RGB). */
    public static final int ALT = 0xFFE53A;
    /** A class colour this close to {@link #RED} in hue (degrees), and this saturated, flashes {@link #ALT}. */
    static final float REDDISH_HUE_DEG = 12F, REDDISH_MIN_SAT = 0.45F;

    /** Too few points in the linked perks one tier down ({@link games.brennan.dungeontrain.perks.PerkSupport}). */
    public static final String SUPPORT_KEY = "gui.dungeontrain.perks.refused.support";

    private static volatile PathDenial latest;

    /** The refusal showing now, or null when none is. */
    public static PathDenial current(long now) {
        PathDenial d = latest;
        return d != null && now - d.at < RED_MS ? d : null;
    }

    /**
     * Turn down a point into {@code perkId} for want of a path, or of points one tier down: work out what is missing (unlock points walk
     * solid lines through unlocked perks; active points also dashed ones, through perks holding points),
     * show it, and say no.
     */
    public static void deny(PerkTree tree, PerkMenuSnapshot snap, String perkId, boolean active, long now) {
        PerkRegistry.bootstrap();
        java.util.function.Predicate<String> comingSoon = other -> !PerkRegistry.isBuilt(other);
        PerkBlockingPath path = active
            ? PerkBlockingPath.forActive(tree, perkId, other -> snap.points(other) > 0, comingSoon)
            : PerkBlockingPath.forUnlock(tree, perkId, snap::isUnlocked, comingSoon);
        boolean needsPath = active || !snap.isUnlocked(perkId);
        if (path.isEmpty() || !needsPath) {
            path = PerkBlockingPath.forSupport(tree, perkId, active ? snap::points : snap::unlockLevel,
                other -> tree.perk(other).map(p -> tree.classRevealed(p.cls(), snap::isUnlocked)).orElse(false));
        }
        PathDenial was = latest;
        latest = new PathDenial(path, now);
        // one refusal can reach two views at once (the sky copy and an Engine Star): one "no"
        if (was == null || now - was.at >= SAY_NO_ONCE_MS) playNo();
    }

    /** The stars on the path of the refusal showing now, for {@link ClassVisibility#showing}; empty when none. */
    public static java.util.List<String> pathNow(long now) {
        PathDenial d = current(now);
        return d == null ? java.util.List.of() : d.path.path();
    }

    /** Whether a refusal's lang key is one the stars show: a shut path, or too few points one tier down. */
    public static boolean isPathKey(String reasonKey) {
        return reasonKey != null && (reasonKey.endsWith(".needs_path") || reasonKey.endsWith(".needs_active_path")
            || isSupportKey(reasonKey));
    }

    /** Whether the refusal is for too few points one tier down; the key doesn't say which kind of point. */
    public static boolean isSupportKey(String reasonKey) {
        return SUPPORT_KEY.equals(reasonKey);
    }

    /** Whether a path refusal's key is about active points (dashed lines count) rather than unlocking. */
    public static boolean isActiveKey(String reasonKey) {
        return reasonKey != null && reasonKey.endsWith(".needs_active_path");
    }

    /** The colour (RGB) a star or line of class colour {@code classColour} flashes: {@link #RED}, or {@link #ALT} when it is red already. */
    public static int flashRgb(int classColour) {
        return isReddish(classColour) ? ALT : RED;
    }

    static boolean isReddish(int colour) {
        float[] c = SkyDraw.toHsl(colour), red = SkyDraw.toHsl(RED);
        float diff = Math.abs(c[0] - red[0]) * 360F;
        diff = Math.min(diff, 360F - diff);
        return diff <= REDDISH_HUE_DEG && c[1] >= REDDISH_MIN_SAT;
    }

    private static void playNo() {
        Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.NOTE_BLOCK_BIT.value(), 0.5F, 0.6F));
    }

    /** How strongly {@code id} flashes now, 0..1: {@link #FLASHES} blinks for a star the path still needs. */
    public double flash(String id, long now) {
        long age = now - at;
        if (age < 0 || age >= FLASH_MS || !path.blockers().contains(id)) return 0;
        double blink = FLASH_MS / (double) FLASHES;
        return 0.5 - 0.5 * Math.cos(age / blink * Math.PI * 2);
    }

    /** How red the line between {@code a} and {@code b} is now, 0..1: 1 on the path, fading after the hold. */
    public double red(String a, String b, long now) {
        long age = now - at;
        if (age < 0 || age >= RED_MS || !path.hasLink(a, b)) return 0;
        if (age < RED_HOLD_MS) return 1;
        return 1 - (age - RED_HOLD_MS) / (double) (RED_MS - RED_HOLD_MS);
    }
}
