package games.brennan.dungeontrain.event;

import games.brennan.dungeontrain.compat.DungeonTotemsBridge;
import games.brennan.dungeontrain.narrative.NoteKind;
import net.minecraft.server.level.ServerPlayer;

import java.util.UUID;

/**
 * Kill the Love Note echo that came for you and you take a Vow of Peace: Dungeon Totems' Pacifism curse
 * for {@link #VOW_TICKS}, put on as a totem save leaves it, so breaking it drops you to half a heart
 * rather than killing you ({@link DungeonTotemsBridge#vowOfPeace}). Only its own target: anyone else
 * killing it, and every Death Note echo, takes no vow.
 */
public final class LoveNoteVow {

    /** Five minutes. */
    public static final int VOW_TICKS = 5 * 60 * 20;

    private LoveNoteVow() {}

    /** True when this death earns the vow: a Love Note echo killed by the player it was sent to. */
    static boolean applies(NoteKind kind, UUID killer, String targetUuid) {
        return kind == NoteKind.LOVE && killer != null && killer.toString().equals(targetUuid);
    }

    /** {@code killer} killed a note echo of {@code kind} sent to {@code targetUuid}: the vow, if it applies. */
    static void onEchoKilled(NoteKind kind, ServerPlayer killer, String targetUuid) {
        if (applies(kind, killer.getUUID(), targetUuid)) DungeonTotemsBridge.vowOfPeace(killer, VOW_TICKS);
    }
}
