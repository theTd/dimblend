package dimblend.mixin;

import dimblend.DimBlendRegistries;
import dimblend.worldgen.CorridorLavaSources;
import dimblend.worldgen.NetherCeiling;
import dimblend.worldgen.RotatingChunkGenerator;
import java.util.concurrent.CompletableFuture;
import net.minecraft.server.level.GenerationChunkHolder;
import net.minecraft.util.StaticCache2D;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.chunk.status.ChunkStatusTasks;
import net.minecraft.world.level.chunk.status.ChunkStep;
import net.minecraft.world.level.chunk.status.WorldGenContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Runs the nether roof/icicle pass at the one point where it provably cannot be overwritten:
 * {@code ChunkStatusTasks#initializeLight} HEAD, i.e. after the radius-2 {@code FEATURES} barrier
 * installed by {@link CorridorLavaChunkPyramidMixin}. A later-decorated neighbour's
 * {@code BasaltPillarFeature} can no longer punch through a finished seal (it used to, when the
 * pass ran from {@code RotatingChunkGenerator#applyBiomeDecoration}), so this pass needs no
 * neighbour re-seal and touches only its own chunk.
 *
 * <p>{@code INITIALIZE_LIGHT} is before {@code LIGHT} and therefore before {@code SPAWN}, where
 * {@link dimblend.worldgen.PostProcessFluidFilter} prunes the {@code y = 128} water marks — the
 * marks this pass writes are still seen by that filter.
 */
@Mixin(ChunkStatusTasks.class)
public abstract class NetherCeilingChunkStatusTasksMixin {
    @Inject(method = "initializeLight", at = @At("HEAD"), require = 1, allow = 1)
    private static void dimblend$sealNetherCeilingAfterNeighborFeatures(
            WorldGenContext context,
            ChunkStep step,
            StaticCache2D<GenerationChunkHolder> cache,
            ChunkAccess chunk,
            CallbackInfoReturnable<CompletableFuture<ChunkAccess>> cir
    ) {
        if (context.level().dimension() != DimBlendRegistries.ROTATING_LEVEL
                || !(context.generator() instanceof RotatingChunkGenerator rotating)
                || !chunk.getPersistedStatus().isBefore(ChunkStatus.INITIALIZE_LIGHT)
                || !CorridorLavaSources.isNewProto(chunk)) {
            return;
        }
        if (step.directDependencies().size() <= 2
                || step.directDependencies().get(2).isBefore(ChunkStatus.FEATURES)) {
            throw new IllegalStateException(
                    "NetherCeiling finalization requires FEATURES radius 2; register CorridorLavaChunkPyramidMixin");
        }
        NetherCeiling.place(chunk, context.level().getSeed(), rotating);
    }
}
