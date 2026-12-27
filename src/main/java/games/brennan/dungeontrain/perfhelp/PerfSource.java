package games.brennan.dungeontrain.perfhelp;

import java.util.Locale;

/** Which message gave the advice. The label is what Discord shows. */
public enum PerfSource {
    LAG_REPORT_DEATH("After a lag report on the death screen.", true),
    LAG_REPORT_CHAT("After a lag report from chat.", true),
    DH_LOWERED("Told in chat that Distant Horizons was lowered.", false),
    FASTER_SKY("Offered Faster sky in chat: the perk sky slowed the game.", false),
    LOW_MEMORY("Told that Minecraft is low on memory.", false);

    private final String label;
    private final boolean answersReport;

    PerfSource(String label, boolean answersReport) {
        this.label = label;
        this.answersReport = answersReport;
    }

    public String label() {
        return label;
    }

    /** Whether it answers a report the player just made, so it is never held back as a repeat. */
    public boolean answersReport() {
        return answersReport;
    }

    public String id() {
        return name().toLowerCase(Locale.ROOT);
    }
}
