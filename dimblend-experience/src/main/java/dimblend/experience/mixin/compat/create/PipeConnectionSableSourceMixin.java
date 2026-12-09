package dimblend.experience.mixin.compat.create;

import java.util.Optional;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.injection.At;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.simibubi.create.content.fluids.FlowSource;
import com.simibubi.create.content.fluids.PipeConnection;

import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.EmptyLevelChunk;

@Mixin(value = PipeConnection.class, remap = false)
public abstract class PipeConnectionSableSourceMixin {

    @ModifyExpressionValue(
            method = "determineSource(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;)Z",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/world/level/Level;getChunk(IILnet/minecraft/world/level/chunk/status/ChunkStatus;Z)Lnet/minecraft/world/level/chunk/ChunkAccess;"),
            require = 1, allow = 1)
    private ChunkAccess dimblend$skipMissingPlotChunk(ChunkAccess chunk) {
        // Sable returns a placeholder with VOID_AIR until a plot chunk exists.
        // Route it through Create's existing early return so it can retry classification.
        return chunk instanceof EmptyLevelChunk ? null : chunk;
    }

    @Mixin(value = PipeConnection.class, remap = false)
    public interface SourceAccessor {

        @Accessor("source")
        Optional<FlowSource> dimblend$getSource();
    }
}
