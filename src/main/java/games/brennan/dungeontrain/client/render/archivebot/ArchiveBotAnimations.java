package games.brennan.dungeontrain.client.render.archivebot;

import net.minecraft.client.animation.AnimationChannel;
import net.minecraft.client.animation.AnimationDefinition;
import net.minecraft.client.animation.Keyframe;
import net.minecraft.client.animation.KeyframeAnimations;

/** Keyframe animations for the ArchiveBot, in vanilla's format. */
public final class ArchiveBotAnimations {

    /** Length of the take-the-book animation, in seconds. */
    public static final float RECEIVE_SECONDS = 1.2f;

    /** Both arms reach out, lift the book to the chin slot, and drop back. */
    public static final AnimationDefinition RECEIVE = AnimationDefinition.Builder.withLength(RECEIVE_SECONDS)
            .addAnimation("right_arm", arm(-1))
            .addAnimation("left_arm", arm(1))
            .addAnimation("head", new AnimationChannel(AnimationChannel.Targets.ROTATION,
                    key(0.0f, 0, 0, 0),
                    key(0.45f, 12, 0, 0),
                    key(0.85f, 12, 0, 0),
                    key(RECEIVE_SECONDS, 0, 0, 0)))
            .build();

    private ArchiveBotAnimations() {}

    private static AnimationChannel arm(int side) {
        return new AnimationChannel(AnimationChannel.Targets.ROTATION,
                key(0.0f, 0, 0, 0),
                key(0.25f, -70, 0, 10 * side),
                key(0.6f, -125, 0, 18 * side),
                key(0.85f, -125, 0, 18 * side),
                key(RECEIVE_SECONDS, 0, 0, 0));
    }

    private static Keyframe key(float seconds, float x, float y, float z) {
        return new Keyframe(seconds, KeyframeAnimations.degreeVec(x, y, z), AnimationChannel.Interpolations.CATMULLROM);
    }
}
