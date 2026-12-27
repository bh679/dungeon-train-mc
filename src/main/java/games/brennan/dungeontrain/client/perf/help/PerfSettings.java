package games.brennan.dungeontrain.client.perf.help;

import games.brennan.dungeontrain.perfhelp.PerfChange;
import games.brennan.dungeontrain.perfhelp.PerfSetting;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * The performance settings at one moment. A setting that cannot be read right now (the train length on someone
 * else's server) is left out, and never counts as changed. Immutable, no Minecraft types.
 */
record PerfSettings(Map<PerfSetting, String> values) {

    static final PerfSettings EMPTY = new PerfSettings(Map.of());
    /** {@link PerfSetting#DH_MODE}'s value while Dungeon Train leaves Distant Horizons to the player. */
    static final String DH_LEFT_ALONE = "on";

    PerfSettings {
        Map<PerfSetting, String> copy = new EnumMap<>(PerfSetting.class);
        copy.putAll(values);
        values = Collections.unmodifiableMap(copy);
    }

    /** What moved from here to {@code later}. */
    List<PerfChange> changesTo(PerfSettings later) {
        String mode = values.get(PerfSetting.DH_MODE);
        boolean auto = mode != null && !mode.equals(DH_LEFT_ALONE) && mode.equals(later.values.get(PerfSetting.DH_MODE));
        List<PerfChange> out = new ArrayList<>();
        values.forEach((setting, from) -> {
            String to = later.values.get(setting);
            if (to != null && !to.equals(from)) out.add(new PerfChange(setting, from, to, auto && setting.movedByAuto()));
        });
        return List.copyOf(out);
    }

    /** These, brought up to date with {@code later}; a setting it could not read keeps its value. */
    PerfSettings updatedWith(PerfSettings later) {
        Map<PerfSetting, String> merged = new EnumMap<>(PerfSetting.class);
        merged.putAll(values);
        merged.putAll(later.values);
        return new PerfSettings(merged);
    }
}
