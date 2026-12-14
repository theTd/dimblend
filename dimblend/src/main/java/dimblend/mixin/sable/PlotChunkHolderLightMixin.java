package dimblend.mixin.sable;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.ryanhcode.sable.sublevel.plot.PlotChunkHolder;
import net.minecraft.server.level.ChunkHolder;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(ChunkHolder.class)
public abstract class PlotChunkHolderLightMixin {
    // Plot holders bypass generation futures. Restore only vanilla light dirty tracking.
    @WrapOperation(
            method = "sectionLightChanged(Lnet/minecraft/world/level/LightLayer;I)V",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/server/level/ChunkHolder;getChunkIfPresent(Lnet/minecraft/world/level/chunk/status/ChunkStatus;)Lnet/minecraft/world/level/chunk/ChunkAccess;"),
            require = 1, allow = 1)
    private ChunkAccess dimblend$plotLightChunk(ChunkHolder holder, ChunkStatus status,
                                               Operation<ChunkAccess> original) {
        ChunkAccess chunk = original.call(holder, status);
        return chunk == null && holder instanceof PlotChunkHolder plot ? plot.getChunk() : chunk;
    }
}
