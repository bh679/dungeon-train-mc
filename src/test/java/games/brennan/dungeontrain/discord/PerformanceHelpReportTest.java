package games.brennan.dungeontrain.discord;

import com.google.gson.JsonObject;
import games.brennan.discordpresence.discord.DeathField;
import games.brennan.dungeontrain.perfhelp.PerfChange;
import games.brennan.dungeontrain.perfhelp.PerfHelpEvent;
import games.brennan.dungeontrain.perfhelp.PerfHelpEvent.Kind;
import games.brennan.dungeontrain.perfhelp.PerfMeasure;
import games.brennan.dungeontrain.perfhelp.PerfSetting;
import games.brennan.dungeontrain.perfhelp.PerfSource;
import games.brennan.dungeontrain.perfhelp.PerfTip;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PerformanceHelpReportTest {

    private static final PerfMeasure BEFORE = new PerfMeasure(31.2f, 140, 12.5f, 22, 0, 120);
    private static final PerfMeasure AFTER = new PerfMeasure(59.6f, 45, 0.5f, PerfMeasure.NONE, 60, 610);
    private static final PerfChange CHANGE = new PerfChange(PerfSetting.RENDER_DISTANCE, "24", "10", false);

    private static PerfHelpEvent event(Kind kind, List<PerfChange> changes, PerfMeasure before, PerfMeasure after) {
        return new PerfHelpEvent(kind, "00000000000000aa", "00000000000000bb", PerfSource.LAG_REPORT_DEATH,
            List.of(PerfTip.DH, PerfTip.SHADERS), List.of(PerfTip.SHADERS), changes, before, after);
    }

    @BeforeEach
    void clear() {
        PerformanceHelpReport.clear();
    }

    @Test
    void theThreePosts() {
        PerfHelpEvent advice = event(Kind.ADVICE, List.of(), BEFORE, null);
        assertEquals("🔧 Performance advice shown: Steve", PerformanceHelpReport.title(advice, "Steve"));
        assertEquals("After a lag report on the death screen.", PerformanceHelpReport.description(advice));
        assertEquals(List.of(new DeathField("Tips", "Distant Horizons, shaders"),
                new DeathField("Running at", "31 fps · worst 1% 140 ms · 12.5 stutters a minute · tick 22 ms")),
            PerformanceHelpReport.fields(advice));

        PerfHelpEvent change = event(Kind.CHANGE, List.of(CHANGE), null, null);
        assertEquals("Render distance: 24 → 10", PerformanceHelpReport.description(change));

        PerfHelpEvent result = event(Kind.FOLLOW_UP, List.of(CHANGE), BEFORE, AFTER);
        assertEquals("After 10 min of play.", PerformanceHelpReport.description(result));
        assertEquals("60 fps (limited to 60) · worst 1% 45 ms · 0.5 stutters a minute",
            PerformanceHelpReport.fields(result).get(1).value());
    }

    @Test
    void whatTheRelayStores() {
        JsonObject o = PerformanceHelpReport.payload(new UUID(1, 2), "Steve", "0.1.0", 5, event(Kind.FOLLOW_UP, List.of(CHANGE), BEFORE, AFTER));
        assertEquals(32, o.get("uuid").getAsString().length());
        assertEquals("followup", o.get("kind").getAsString());
        assertEquals("lag_report_death", o.get("source").getAsString());
        assertEquals("render_distance", o.getAsJsonArray("changes").get(0).getAsJsonObject().get("setting").getAsString());
        assertTrue(o.getAsJsonObject("before").has("tickMs"));
        assertFalse(o.getAsJsonObject("after").has("tickMs"));
    }

    @Test
    void sixInTenMinutesEach() {
        UUID a = new UUID(0, 1);
        for (int i = 0; i < PerformanceHelpReport.MAX_IN_WINDOW; i++) assertTrue(PerformanceHelpReport.admit(a, 1000 + i));
        assertFalse(PerformanceHelpReport.admit(a, 2000));
        assertTrue(PerformanceHelpReport.admit(new UUID(0, 2), 2000));
        assertTrue(PerformanceHelpReport.admit(a, 1002 + PerformanceHelpReport.WINDOW_MS));
    }

    @Test
    void everyLagTipHasAName() {
        for (String id : List.of("dh", "render_distance", "shaders", "photos", "carriages", "memory")) {
            assertTrue(PerfTip.byId(id).isPresent(), id);
        }
    }
}
