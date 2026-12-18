package games.brennan.dungeontrain.perks.effects.warlock;

import games.brennan.dungeontrain.perks.effects.warlock.WarlockPerks.ThrowKind;

/**
 * Everything Throwables gives an outline and hover text: each {@link ThrowKind}, and the ender pearl, which is
 * no {@code ThrowKind} because the perk adds no damage or effect to its hit, only the swap ({@link PearlSwapEvents}).
 *
 * <p>The names are saved ({@link GlobalThrowsSeen}) and the order is sent
 * ({@link games.brennan.dungeontrain.perks.net.ThrowsSeenSyncPacket}): don't rename one.</p>
 */
public enum PerkThrow {
    SNOWBALL(ThrowKind.SNOWBALL),
    SLIMEBALL(ThrowKind.SLIMEBALL),
    MAGMA_CREAM(ThrowKind.MAGMA_CREAM),
    FIRE_CHARGE(ThrowKind.FIRE_CHARGE),
    EGG(ThrowKind.EGG),
    WIND_CHARGE(ThrowKind.WIND_CHARGE),
    CLAY_BALL(ThrowKind.CLAY_BALL),
    NETHER_BRICK(ThrowKind.NETHER_BRICK),
    WITHER_SKULL(ThrowKind.WITHER_SKULL),
    ENDER_PEARL(null);

    private final ThrowKind kind;

    PerkThrow(ThrowKind kind) {
        this.kind = kind;
    }

    /** What its hit does, or null for the pearl. */
    public ThrowKind kind() {
        return kind;
    }

    /** The throw whose hit is {@code kind}; null for null. */
    static PerkThrow of(ThrowKind kind) {
        if (kind == null) return null;
        for (PerkThrow t : values()) if (t.kind == kind) return t;
        throw new IllegalArgumentException("No outline or hover text for " + kind);
    }
}
