package dimblend.experience.compat.water;

import com.simibubi.create.content.fluids.FluidTransportBehaviour;
import com.simibubi.create.foundation.blockEntity.behaviour.BlockEntityBehaviour;
import net.createmod.catnip.math.BlockFace;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;

public interface PipeWaterStatus {

    void dimblend$rejectedDirtyWater(Direction face, long tick);

    int dimblend$blockedWaterFaces();

    int dimblend$extractedPurity();

    static void reject(Level level, BlockFace endpoint) {
        if (level.isClientSide || !level.isLoaded(endpoint.getPos())) {
            return;
        }
        var pipe = BlockEntityBehaviour.get(level, endpoint.getPos(), FluidTransportBehaviour.TYPE);
        if (pipe instanceof PipeWaterStatus status) {
            status.dimblend$rejectedDirtyWater(endpoint.getFace(), level.getGameTime());
        }
    }
}
