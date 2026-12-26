package games.brennan.dungeontrain.client.review;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.editor.review.ReviewVote;
import net.minecraft.resources.ResourceLocation;

/** The vote pictures: the same thumbs and star the community books use. */
public final class ReviewSprites {

    private static final ResourceLocation THUMBS_UP = sprite("thumbs_up");
    private static final ResourceLocation THUMBS_UP_LIT = sprite("thumbs_up_highlighted");
    private static final ResourceLocation THUMBS_DOWN = sprite("thumbs_down");
    private static final ResourceLocation THUMBS_DOWN_LIT = sprite("thumbs_down_highlighted");
    private static final ResourceLocation STAR = sprite("star");
    private static final ResourceLocation STAR_LIT = sprite("star_highlighted");
    private static final ResourceLocation STAR_FILLED = sprite("star_filled");

    private ReviewSprites() {}

    /**
     * The picture for {@code vote}, which must be one somebody can cast. Lit in its own colour when it is the
     * vote they have standing; a star is filled for that, and only brightened under the cursor.
     */
    public static ResourceLocation of(ReviewVote vote, boolean selected, boolean hovered) {
        return switch (vote) {
            case UP -> selected || hovered ? THUMBS_UP_LIT : THUMBS_UP;
            case DOWN -> selected || hovered ? THUMBS_DOWN_LIT : THUMBS_DOWN;
            case SUPER -> selected ? STAR_FILLED : hovered ? STAR_LIT : STAR;
            case NONE -> throw new IllegalArgumentException("no picture for the absence of a vote");
        };
    }

    private static ResourceLocation sprite(String name) {
        return ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, "widget/" + name);
    }
}
