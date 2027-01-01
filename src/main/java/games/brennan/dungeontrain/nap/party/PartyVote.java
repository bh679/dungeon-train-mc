package games.brennan.dungeontrain.nap.party;

import games.brennan.dungeontrain.nap.party.PartyRow.Answer;
import games.brennan.dungeontrain.nap.party.PartySave.Button;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Whether the host may save, and at whose cost. Pure: every step takes the players' readiness and the time,
 * and returns the next state.
 *
 * <ul>
 *   <li>Everyone ready: {@link Button#SAVE_ALL}.</li>
 *   <li>Otherwise the host first asks people to get to a bed, then may leave the rest behind. Each of those
 *       is asked and has {@link #ANSWER_TICKS} to say no; no answer is a yes.</li>
 *   <li>One no ends it: nobody is saved and nobody dies, and it starts again at Request Sleep.</li>
 * </ul>
 *
 * <p>Answers stay listed until the host asks again or that player gets ready. A yes counts once: asking again
 * clears it.</p>
 *
 * <p>{@code player/restart/PartyRestart} holds its own vote by the same rules: there "ready" is a dead player
 * back from their death, and the question is about leaving the tribute room.</p>
 */
public record PartyVote(Phase phase, Map<UUID, Ask> asks) {

    public static final int ANSWER_TICKS = 20 * 120;

    public enum Phase { START, SLEEP_REQUESTED, WAITING }

    /** @param deadline the tick at which no answer becomes a yes; only for {@link Answer#ASKED} */
    public record Ask(Answer answer, int deadline) {
        static Ask of(Answer answer) {
            return new Ask(answer, 0);
        }
    }

    public PartyVote {
        asks = Map.copyOf(asks);
    }

    public static PartyVote start() {
        return new PartyVote(Phase.START, Map.of());
    }

    /** @param ready each connected player, and whether their run can be saved now */
    Button button(Map<UUID, Boolean> ready) {
        if (!ready.containsValue(Boolean.FALSE)) return Button.SAVE_ALL;
        return switch (phase) {
            case START -> Button.REQUEST_SLEEP;
            case SLEEP_REQUESTED -> Button.LEAVE_BEHIND;
            case WAITING -> Button.CANCEL;
        };
    }

    public Answer answerOf(UUID player) {
        Ask ask = asks.get(player);
        return ask == null ? Answer.NONE : ask.answer();
    }

    public int secondsLeft(UUID player, int now) {
        Ask ask = asks.get(player);
        return ask == null || ask.answer() != Answer.ASKED ? 0 : Math.max(0, (ask.deadline() - now + 19) / 20);
    }

    /** Request Sleep. A yes or no already given stays listed. */
    PartyVote requestSleep(Map<UUID, Boolean> ready) {
        Map<UUID, Ask> next = new HashMap<>(asks);
        for (UUID player : notReady(ready)) next.putIfAbsent(player, Ask.of(Answer.SLEEP_ASKED));
        return new PartyVote(Phase.SLEEP_REQUESTED, next);
    }

    /** Main Menu & Kill: everyone who isn't ready is asked, whatever they said before. */
    public PartyVote askAll(Map<UUID, Boolean> ready, int now) {
        Map<UUID, Ask> next = new HashMap<>();
        for (UUID player : notReady(ready)) next.put(player, new Ask(Answer.ASKED, now + ANSWER_TICKS));
        return new PartyVote(Phase.WAITING, next);
    }

    public PartyVote cancel() {
        return phase == Phase.WAITING ? new PartyVote(Phase.SLEEP_REQUESTED, withoutOpen()) : this;
    }

    /** An answer from {@code player}; ignored unless one is owed. A no ends the request. */
    public PartyVote answer(UUID player, boolean yes) {
        if (phase != Phase.WAITING || answerOf(player) != Answer.ASKED) return this;
        Map<UUID, Ask> next = new HashMap<>(yes ? asks : withoutOpen());
        next.put(player, Ask.of(yes ? Answer.YES : Answer.NO));
        return new PartyVote(yes ? Phase.WAITING : Phase.START, next);
    }

    /**
     * One tick on: whoever is ready now needs no answer, whoever stopped being ready while the host waits is
     * asked with their own two minutes, and time running out is a yes. Players no longer here are forgotten.
     */
    public PartyVote tick(Map<UUID, Boolean> ready, int now) {
        Map<UUID, Ask> next = new HashMap<>();
        for (UUID player : notReady(ready)) {
            Ask ask = asks.get(player);
            if (phase == Phase.WAITING && (ask == null || (ask.answer() != Answer.ASKED && ask.answer() != Answer.YES))) {
                ask = new Ask(Answer.ASKED, now + ANSWER_TICKS);
            } else if (ask != null && ask.answer() == Answer.ASKED && now >= ask.deadline()) {
                ask = Ask.of(Answer.YES);
            }
            if (ask != null) next.put(player, ask);
        }
        return next.equals(asks) ? this : new PartyVote(phase, next);
    }

    /** The host is waiting and there is nobody left to wait for. */
    public boolean goesAhead(Map<UUID, Boolean> ready) {
        return phase == Phase.WAITING && notReady(ready).stream().allMatch(p -> answerOf(p) == Answer.YES);
    }

    public static Set<UUID> notReady(Map<UUID, Boolean> ready) {
        return ready.entrySet().stream().filter(e -> !e.getValue()).map(Map.Entry::getKey)
            .collect(Collectors.toUnmodifiableSet());
    }

    /** The answers given, without the questions still open. */
    private Map<UUID, Ask> withoutOpen() {
        Map<UUID, Ask> kept = new LinkedHashMap<>(asks);
        kept.values().removeIf(a -> a.answer() == Answer.ASKED);
        return kept;
    }
}
