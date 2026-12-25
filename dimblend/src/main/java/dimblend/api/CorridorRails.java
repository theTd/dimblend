package dimblend.api;

import com.simibubi.create.content.trains.track.TrackBlock;
import com.simibubi.create.content.trains.track.TrackShape;
import dimblend.DimBlendRegistries;
import dimblend.worldgen.CorridorTrackProfile;
import dimblend.worldgen.OakTrackCorridor;
import dimblend.worldgen.RotatingChunkGenerator;
import dimblend.worldgen.StarterDepot;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;

/** Public boundary for features which require the generated main line. */
public final class CorridorRails {
    private CorridorRails() {}

    /**
     * True when {@code pos} holds the corridor's generated main-line track for the lane it
     * sits in. The lane profile decides which block ids qualify via
     * {@link CorridorTrackProfile#matchesGeneratedTrackId}: Deep Dark accepts both the current
     * {@code railways:track_byg_ebony_wide} and the legacy {@code railways:track_create_andesite_wide}
     * still present in already-generated chunks, independent of whether BYG is installed.
     */
    public static boolean isGeneratedTrack(ServerLevel level, BlockPos pos) {
        if (level.dimension() != DimBlendRegistries.ROTATING_LEVEL
                || pos.getY() != OakTrackCorridor.TRACK_Y || pos.getZ() != OakTrackCorridor.CORRIDOR_Z
                || !(level.getChunkSource().getGenerator() instanceof RotatingChunkGenerator generator)
                || (generator.hasStarterDepot() && StarterDepot.removesTrack(pos.getX()))) {
            return false;
        }
        var state = level.getBlockState(pos);
        CorridorTrackProfile profile = CorridorTrackProfile.forDelegate(generator.delegateForBlockX(pos.getX()));
        return state.getBlock() instanceof TrackBlock && state.getValue(TrackBlock.SHAPE) == TrackShape.XO
                && profile.matchesGeneratedTrackId(BuiltInRegistries.BLOCK.getKey(state.getBlock()));
    }
}
