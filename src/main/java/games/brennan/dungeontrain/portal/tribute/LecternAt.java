package games.brennan.dungeontrain.portal.tribute;

import net.minecraft.core.BlockPos;
import org.jetbrains.annotations.Nullable;

/** A lectern's screen, told where its lectern stands ({@code LecternTributeRoomMixin}). */
public interface LecternAt {

    @Nullable
    BlockPos dungeontrain$lecternPos();

    void dungeontrain$setLecternPos(BlockPos pos);
}
