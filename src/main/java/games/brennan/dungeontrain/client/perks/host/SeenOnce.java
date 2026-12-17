package games.brennan.dungeontrain.client.perks.host;

/** Something shown in full only the first time, remembered on this computer. */
public interface SeenOnce {

    /** True until {@link #markSeen} has been called once, in any session. */
    boolean isFirstEver();

    void markSeen();
}
