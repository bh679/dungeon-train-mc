package games.brennan.dungeontrain.event;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Works out how many carriages each boarded player moved through since the last scan. Every player
 * is measured against their own last carriage, so a party of any size earns side by side and nobody
 * earns for anybody else.
 *
 * <p>Rules, per player:</p>
 * <ul>
 *   <li>First scan aboard a train: remember the carriage, earn nothing. Boarding deep into a train
 *       is not travelling to it.</li>
 *   <li>Aboard and remembered: earn the signed difference from the remembered carriage.</li>
 *   <li>Gliding outside the train: earn nothing and re-anchor, so the carriages flown over are not
 *       paid out in a lump after landing.</li>
 *   <li>Off every carriage: stay remembered for {@code graceScans} scans (the joint between two
 *       carriage groups reads as "off" for a moment), then be forgotten.</li>
 * </ul>
 *
 * <p>An anchor belongs to the level it was taken in. A scan of one level never ages or pays out an
 * anchor taken in another, so trains in two dimensions each credit their own riders, and a player
 * who changes dimension re-anchors on the new train with no carriages booked for the trip.</p>
 *
 * <p>Pure bookkeeping: no Minecraft types, so the rules are unit tested directly.</p>
 */
final class CarriageCredit {

    /** Where a player last stood: which level's train, which carriage, and scans since seen aboard. */
    private record Anchor(Object level, int carriage, int offScans) {}

    private final int graceScans;
    private final Map<UUID, Anchor> anchors = new HashMap<>();

    CarriageCredit(int graceScans) {
        this.graceScans = graceScans;
    }

    /**
     * Book one scan of {@code level}.
     *
     * @param level    identity of the scanned level (its dimension key)
     * @param boarded  players on that level's train, each with the carriage they stand in
     * @param gliding  the boarded players who are gliding outside the train
     * @return the signed carriages each boarded player earned this scan, in {@code boarded}'s order;
     *     zero entries are included
     */
    Map<UUID, Integer> scan(Object level, Map<UUID, Integer> boarded, Set<UUID> gliding) {
        Map<UUID, Integer> earned = new LinkedHashMap<>();
        for (Map.Entry<UUID, Integer> entry : boarded.entrySet()) {
            UUID uuid = entry.getKey();
            int current = entry.getValue();
            Anchor last = anchors.get(uuid);
            boolean sameTrain = last != null && last.level().equals(level);
            int delta = sameTrain && !gliding.contains(uuid) ? current - last.carriage() : 0;
            anchors.put(uuid, new Anchor(level, current, 0));
            earned.put(uuid, delta);
        }
        ageAbsent(level, boarded.keySet());
        return earned;
    }

    /** Age this level's anchors whose player is not aboard, forgetting those past the grace. */
    private void ageAbsent(Object level, Set<UUID> aboard) {
        Map<UUID, Anchor> aged = new HashMap<>();
        for (Map.Entry<UUID, Anchor> entry : anchors.entrySet()) {
            Anchor anchor = entry.getValue();
            if (!anchor.level().equals(level) || aboard.contains(entry.getKey())) continue;
            aged.put(entry.getKey(), new Anchor(level, anchor.carriage(), anchor.offScans() + 1));
        }
        for (Map.Entry<UUID, Anchor> entry : aged.entrySet()) {
            if (entry.getValue().offScans() > graceScans) {
                anchors.remove(entry.getKey());
            } else {
                anchors.put(entry.getKey(), entry.getValue());
            }
        }
    }

    /** Forget one player: they logged out, died, or were moved by something that is not travel. */
    void forget(UUID uuid) {
        anchors.remove(uuid);
    }

    /**
     * Forget everyone anchored in {@code level}: its train was replaced and numbers its carriages
     * afresh, so the old carriage numbers mean nothing against the new ones.
     */
    void forgetLevel(Object level) {
        anchors.values().removeIf(anchor -> anchor.level().equals(level));
    }

    /** Whether {@code uuid} currently has an anchor. For tests. */
    boolean remembers(UUID uuid) {
        return anchors.containsKey(uuid);
    }
}
