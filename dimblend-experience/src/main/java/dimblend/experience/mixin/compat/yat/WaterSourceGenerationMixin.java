package dimblend.experience.mixin.compat.yat;

import dimblend.experience.compat.yat.WaterSourceGeneration;
import java.util.concurrent.CompletableFuture;
import net.minecraft.server.level.GenerationChunkHolder;
import net.minecraft.util.StaticCache2D;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.status.ChunkStatusTasks;
import net.minecraft.world.level.chunk.status.ChunkStep;
import net.minecraft.world.level.chunk.status.WorldGenContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ChunkStatusTasks.class)
public abstract class WaterSourceGenerationMixin {
    @Inject(method = "light", at = @At("HEAD"), require = 1, allow = 1)
    private static void dimblend$classify(WorldGenContext context, ChunkStep step,
            StaticCache2D<GenerationChunkHolder> cache, ChunkAccess center,
            CallbackInfoReturnable<CompletableFuture<ChunkAccess>> cir) {
        WaterSourceGeneration.classify(context.level(), cache, center);
    }
}
