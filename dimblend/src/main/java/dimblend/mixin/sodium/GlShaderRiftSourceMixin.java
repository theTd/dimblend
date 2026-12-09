package dimblend.mixin.sodium;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import dimblend.client.bandrift.SodiumRiftBridge;
import net.caffeinemc.mods.sodium.client.gl.shader.GlShader;
import net.minecraft.resources.ResourceLocation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Selects the final GLSL at the common entry point for Sodium and Veil's pre-parsed shaders. */
@Mixin(value = GlShader.class, remap = false)
public abstract class GlShaderRiftSourceMixin {
    @ModifyExpressionValue(
            method = "<init>(Lnet/caffeinemc/mods/sodium/client/gl/shader/ShaderType;"
                    + "Lnet/minecraft/resources/ResourceLocation;"
                    + "Lnet/caffeinemc/mods/sodium/client/gl/shader/ShaderParser$ParsedShader;)V",
            at = @At(value = "INVOKE",
                    target = "Lnet/caffeinemc/mods/sodium/client/gl/shader/ShaderParser$ParsedShader;src()Ljava/lang/String;"),
            require = 1, allow = 1)
    private String dimblend$chooseSource(String source, @Local(argsOnly = true) ResourceLocation name) {
        return SodiumRiftBridge.chunkShaderSource(name, source);
    }
}
