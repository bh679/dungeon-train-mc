package games.brennan.dungeontrain.perks.registry;

import com.mojang.serialization.Codec;
import games.brennan.dungeontrain.perks.ConstellationWindowSpot;
import games.brennan.dungeontrain.perks.EngineStarSpot;
import games.brennan.dungeontrain.perks.PerkState;
import games.brennan.dungeontrain.perks.PerksMod;
import games.brennan.dungeontrain.perks.aura.AuraState;
import games.brennan.dungeontrain.perks.effects.alchemist.PocketBrewStand;
import java.util.function.Supplier;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;

/** What perks save with a player. */
public final class PerkAttachments {

    private static final DeferredRegister<AttachmentType<?>> TYPES =
        DeferredRegister.create(NeoForgeRegistries.ATTACHMENT_TYPES, PerksMod.NAMESPACE);

    /** Perk unlock points earned from advancements (derived and cached; {@code perks/PerkPointEvents}). */
    public static final Supplier<AttachmentType<Integer>> PERK_UNLOCK_EARNED =
        TYPES.register("perk_unlock_earned",
            () -> AttachmentType.<Integer>builder(() -> 0).build()
        );

    /** Active perk points from cosmic apples. Per life: not {@code copyOnDeath}, cleared on respawn. */
    public static final Supplier<AttachmentType<Integer>> PERK_ACTIVE_POINTS =
        TYPES.register("perk_active_points",
            () -> AttachmentType.<Integer>builder(() -> 0)
                .serialize(Codec.INT)
                .build()
        );

    /**
     * The constellation window a cosmic apple put at this player's feet, until it is removed
     * ({@code perks/ConstellationWindowPlacement}). Saved so a restart can still clear it; not
     * {@code copyOnDeath}: death removes the window.
     */
    public static final Supplier<AttachmentType<ConstellationWindowSpot>> CONSTELLATION_WINDOW =
        TYPES.register("constellation_window",
            () -> AttachmentType.builder(() -> ConstellationWindowSpot.NONE)
                .serialize(ConstellationWindowSpot.CODEC)
                .build()
        );

    /**
     * The Engine Star a cosmic apple put at this player's feet, until it is removed
     * ({@code perks/EngineStarPlacement}). Saved so a restart can still clear it; not {@code copyOnDeath}:
     * death removes the star.
     */
    public static final Supplier<AttachmentType<EngineStarSpot>> ENGINE_STAR =
        TYPES.register("engine_star",
            () -> AttachmentType.builder(() -> EngineStarSpot.NONE)
                .serialize(EngineStarSpot.CODEC)
                .build()
        );

    /**
     * Unlimited active perk points ({@code /dungeontrain perks points <targets> unlimited}, Free Play only):
     * spending never lowers the balance and respawn refills it. {@code copyOnDeath} so it lasts past death.
     */
    public static final Supplier<AttachmentType<Boolean>> PERK_UNLIMITED_POINTS =
        TYPES.register("perk_unlimited_points",
            () -> AttachmentType.<Boolean>builder(() -> Boolean.FALSE)
                .serialize(Codec.BOOL)
                .copyOnDeath()
                .build()
        );

    /**
     * Disposable cameras this player has shot with this life, for Extra Cam-Shots' "every second camera"
     * ({@code perks/effects/archivist/ArchivistCamera}). Per life: not {@code copyOnDeath}.
     */
    public static final Supplier<AttachmentType<Integer>> PERK_CAMERAS_USED =
        TYPES.register("perk_cameras_used",
            () -> AttachmentType.<Integer>builder(() -> 0)
                .serialize(Codec.INT)
                .build()
        );

    /**
     * Perks: the unlocked set (bought with unlock points) and this life's active points per perk.
     * {@code copyOnDeath} keeps the unlocked set through the respawn clone; the active points are
     * cleared explicitly by {@code perks/PerkLifecycle} on a death respawn. Immutable value, so
     * every change is a {@code setData}. Read through {@code perks/Perks}, never directly.
     */
    public static final Supplier<AttachmentType<PerkState>> PERK_STATE =
        TYPES.register("perk_state",
            () -> AttachmentType.<PerkState>builder(PerkState::empty)
                .serialize(PerkState.CODEC, st -> !st.isEmpty())
                .copyOnDeath()
                .build()
        );

    /**
     * Standless Brewing's pocket brewing stand: its slots, fuel, brew progress and refuel timer, saved
     * with the player. Not {@code copyOnDeath}: a death drops its contents with the player's other items
     * ({@code perks/effects/alchemist/PocketBrewing}), which also copies it on a keepInventory respawn.
     * A mutable container, as a placed stand's block entity is; empty stands are not saved.
     */
    public static final Supplier<AttachmentType<PocketBrewStand>> POCKET_BREWING =
        TYPES.register("pocket_brewing",
            () -> AttachmentType.<PocketBrewStand>builder(PocketBrewStand::new)
                .serialize(PocketBrewStand.CODEC,
                    stand -> !stand.isEmpty() || stand.fuel() > 0 || stand.refuelTicks() > 0)
                .build()
        );

    /** Aura perks' draws this life (perks/aura). Per life: not {@code copyOnDeath}, so a new life rolls again. */
    public static final Supplier<AttachmentType<AuraState.Draws>> PERK_AURA_DRAWS =
        TYPES.register("perk_aura_draws",
            () -> AttachmentType.<AuraState.Draws>builder(AuraState.Draws::empty)
                .serialize(AuraState.Draws.CODEC, d -> !d.isEmpty())
                .build()
        );

    /** Aura effects the player switched off; {@code copyOnDeath}, so the choice outlives the life. */
    public static final Supplier<AttachmentType<AuraState.Toggles>> PERK_AURA_TOGGLES =
        TYPES.register("perk_aura_toggles",
            () -> AttachmentType.<AuraState.Toggles>builder(AuraState.Toggles::empty)
                .serialize(AuraState.Toggles.CODEC, t -> !t.isEmpty())
                .copyOnDeath()
                .build()
        );

    private PerkAttachments() {}

    public static void register(IEventBus modBus) {
        TYPES.register(modBus);
    }
}
