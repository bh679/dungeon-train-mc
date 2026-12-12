package games.brennan.dungeontrain.train;

/**
 * The carriage window a bootstrap eager fill builds, and how many groups it spawns each way.
 * Pure arithmetic so it is testable without a server ({@code EagerFillWindowTest}).
 *
 * <p>{@link #forwardGroups} / {@link #backwardGroups} are what the fill loop in
 * {@code TrainCarriageAppender#eagerFillTrainAtBootstrap} actually spawns, capped at
 * {@link #iterCap} (the loop spawns at most one group per direction per iteration). The
 * chunk pre-warm sizes its reach from them, so it can never load further than the loop
 * can build: a window centred on the wrong carriage once made it pre-warm ~33,000 blocks.</p>
 *
 * @param neededMin lowest carriage index the train should reach
 * @param neededMax highest carriage index the train should reach
 * @param forwardGroups groups the loop spawns ahead of the seed
 * @param backwardGroups groups the loop spawns behind the seed
 * @param iterCap the loop's iteration cap
 */
record EagerFillWindow(int neededMin, int neededMax, int forwardGroups, int backwardGroups, int iterCap) {

    /** Extra loop iterations beyond the window's group count, so the cap never truncates a real fill. */
    private static final int ITER_SLACK = 8;

    /**
     * @param centrePIdx  carriage the player lands on (the seed group's anchor)
     * @param targetCount carriages the train should span around {@code centrePIdx}
     * @param groupSize   carriages per group (at least 1 is assumed)
     * @param trainMin    the train's current lowest group anchor
     * @param trainMax    the train's current highest group anchor
     */
    static EagerFillWindow of(int centrePIdx, int targetCount, int groupSize, int trainMin, int trainMax) {
        int g = Math.max(1, groupSize);
        int count = Math.max(1, targetCount);
        int halfBack = (count - 1) / 2;
        int halfFront = count - halfBack - 1;
        int neededMin = centrePIdx - halfBack;
        int neededMax = centrePIdx + halfFront;

        int neededSpan = Math.max(1, neededMax - neededMin + 1);
        int iterCap = (neededSpan / g) + ITER_SLACK;

        int forward = Math.min(iterCap, groupsToCover(neededMax - trainMax, g));
        int backward = Math.min(iterCap, groupsToCover(trainMin - neededMin, g));
        return new EagerFillWindow(neededMin, neededMax, forward, backward, iterCap);
    }

    /** Groups of {@code g} carriages needed to cover {@code carriages} (none when not positive). */
    private static int groupsToCover(int carriages, int g) {
        return carriages <= 0 ? 0 : Math.ceilDiv(carriages, g);
    }
}
