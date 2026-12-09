package dimblend.mixin.sodium;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.sugar.Local;
import dimblend.client.bandrift.SodiumRiftBridge;
import dimblend.client.bandrift.VolumetricRiftMath;
import dimblend.client.bandrift.VolumetricRiftState;
import java.util.HashMap;
import java.util.Map;
import net.caffeinemc.mods.sodium.client.gl.shader.GlProgram;
import net.caffeinemc.mods.sodium.client.render.chunk.ShaderChunkRenderer;
import net.caffeinemc.mods.sodium.client.render.chunk.shader.ChunkShaderInterface;
import net.caffeinemc.mods.sodium.client.render.chunk.shader.ChunkShaderOptions;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = ShaderChunkRenderer.class, remap = false)
public abstract class ShaderChunkRendererRiftProgramsMixin {
    @Unique
    private final Map<ChunkShaderOptions, GlProgram<ChunkShaderInterface>> dimblend$riftPrograms = new HashMap<>();

    // Veil also calls createShader when it replaces a program for a set of dynamic buffers.
    // Build both variants while its preprocessed sources are in scope, with the same options key.
    @WrapMethod(method = "createShader(Ljava/lang/String;"
            + "Lnet/caffeinemc/mods/sodium/client/render/chunk/shader/ChunkShaderOptions;)"
            + "Lnet/caffeinemc/mods/sodium/client/gl/shader/GlProgram;", require = 1, allow = 1)
    private GlProgram<ChunkShaderInterface> dimblend$compileVariants(
            String name, ChunkShaderOptions options, Operation<GlProgram<ChunkShaderInterface>> original) {
        if (!"blocks/block_layer_opaque".equals(name)) {
            return original.call(name, options);
        }
        try (var sources = new SodiumRiftBridge.ShaderSources()) {
            GlProgram<ChunkShaderInterface> stock = original.call(name, options);
            GlProgram<ChunkShaderInterface> old = this.dimblend$riftPrograms.remove(options);
            if (old != null) {
                old.delete();
            }
            // The first stock pass primes S2 readiness before the frame publisher can enable it.
            if (sources.prepareRift()) {
                try {
                    this.dimblend$riftPrograms.put(options, original.call(name, options));
                    sources.noteLinked();
                } catch (RuntimeException failed) {
                    SodiumRiftBridge.noteFailure("rift program compilation failed: " + failed);
                }
            }
            return stock;
        }
    }

    // Select after compileProgram has filled Veil's dynamic-buffer bits, before activeProgram.bind.
    @ModifyExpressionValue(method = "begin(Lnet/caffeinemc/mods/sodium/client/render/chunk/terrain/TerrainRenderPass;)V",
            at = @At(value = "INVOKE",
                    target = "Lnet/caffeinemc/mods/sodium/client/render/chunk/ShaderChunkRenderer;"
                            + "compileProgram(Lnet/caffeinemc/mods/sodium/client/render/chunk/shader/ChunkShaderOptions;)"
                            + "Lnet/caffeinemc/mods/sodium/client/gl/shader/GlProgram;"),
            require = 1, allow = 1)
    private GlProgram<ChunkShaderInterface> dimblend$chooseProgram(
            GlProgram<ChunkShaderInterface> stock, @Local ChunkShaderOptions options) {
        if (VolumetricRiftState.mode() == VolumetricRiftMath.MODE_OFF || !SodiumRiftBridge.shadersInjected()) {
            return stock;
        }
        return this.dimblend$riftPrograms.getOrDefault(options, stock);
    }

    @Inject(method = "delete(Lnet/caffeinemc/mods/sodium/client/gl/device/CommandList;)V",
            at = @At("TAIL"), require = 1, allow = 1)
    private void dimblend$deleteRiftPrograms(CallbackInfo ci) {
        this.dimblend$riftPrograms.values().forEach(GlProgram::delete);
        this.dimblend$riftPrograms.clear();
    }
}
