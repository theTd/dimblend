package dimblend.experience.compat.water;

import com.simibubi.create.content.fluids.FluidTransportBehaviour;
import com.simibubi.create.foundation.blockEntity.behaviour.BlockEntityBehaviour;
import net.createmod.catnip.math.BlockFace;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;

public interface PipeWaterStatus {

    void dimblend$rejectedDirtyWater(Direction face, long tick);

    /**
     * Records a dirty-water refusal that did not happen inside Create's pipe pressure loop (the fire
     * hose pushing straight into its neighbouring block). Those refusals must reach the goggles even
     * when the hose drives no back-face pressure at all, so they are kept apart from
     * {@link #dimblend$rejectedDirtyWater} and are not gated on {@code PipeConnection#hasPressure()}.
     */
    void dimblend$rejectedDirectDirtyWater(Direction face, long tick);

    int dimblend$blockedWaterFaces();

    int dimblend$extractedPurity();

    static void reject(Level level, BlockFace endpoint) {
        PipeWaterStatus status = statusAt(level, endpoint);
        if (status != null) {
            status.dimblend$rejectedDirtyWater(endpoint.getFace(), level.getGameTime());
        }
    }

    static void rejectDirect(Level level, BlockFace endpoint) {
        PipeWaterStatus status = statusAt(level, endpoint);
        if (status != null) {
            status.dimblend$rejectedDirectDirtyWater(endpoint.getFace(), level.getGameTime());
        }
    }

    private static PipeWaterStatus statusAt(Level level, BlockFace endpoint) {
        if (level.isClientSide || !level.isLoaded(endpoint.getPos())) {
            return null;
        }
        var pipe = BlockEntityBehaviour.get(level, endpoint.getPos(), FluidTransportBehaviour.TYPE);
        return pipe instanceof PipeWaterStatus status ? status : null;
    }
}
