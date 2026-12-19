package games.brennan.dungeontrain.client.trainperks;

import games.brennan.dungeonperks.perks.Perks;
import games.brennan.dungeonperks.perks.effects.archivist.ArchivistPerks;
import games.brennan.dungeontrain.trainperks.follow.FavouriteAuthor;
import games.brennan.dungeontrain.trainperks.follow.FollowsClientState;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

/**
 * Favourite Author's "Following N (M active)" button on the perk card, after the stat chips once the
 * perk is unlocked. Opens the Followed Authors menu ({@link FollowedAuthorsScreen}).
 */
public final class FollowingChip {

    private FollowingChip() {}

    public static boolean shows(String perkId, int unlockLevel) {
        return ArchivistPerks.FAV_AUTHOR.equals(perkId) && unlockLevel > 0;
    }

    public static Component label() {
        Minecraft mc = Minecraft.getInstance();
        int rank = mc.player == null ? 0 : Perks.rank(mc.player, ArchivistPerks.FAV_AUTHOR);
        int n = FollowsClientState.followCount();
        return Component.translatable("gui.dungeontrain.follows.button", n, FavouriteAuthor.activeCount(n, rank));
    }

    public static void open() {
        Minecraft mc = Minecraft.getInstance();
        mc.setScreen(new FollowedAuthorsScreen(mc.screen));
    }
}
