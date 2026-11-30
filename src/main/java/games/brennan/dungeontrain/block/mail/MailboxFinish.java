package games.brennan.dungeontrain.block.mail;

import net.minecraft.util.RandomSource;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.level.material.MapColor;

/**
 * The mailbox's look: plain copper, weathered or oxidized. Each new mailbox rolls one
 * ({@link #random}); reopening an empty box keeps it. Map colours follow vanilla's copper blocks.
 */
public enum MailboxFinish implements StringRepresentable {
    COPPER("copper", MapColor.COLOR_ORANGE),
    WEATHERED("weathered", MapColor.WARPED_STEM),
    OXIDIZED("oxidized", MapColor.WARPED_NYLIUM);

    private static final MailboxFinish[] VALUES = values();

    private final String name;
    private final MapColor mapColor;

    MailboxFinish(String name, MapColor mapColor) {
        this.name = name;
        this.mapColor = mapColor;
    }

    /** One of the three, evenly. */
    public static MailboxFinish random(RandomSource random) {
        return VALUES[random.nextInt(VALUES.length)];
    }

    public MapColor mapColor() {
        return mapColor;
    }

    @Override
    public String getSerializedName() {
        return name;
    }
}
