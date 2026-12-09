package dimblend.mixin.sodium;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import dimblend.client.bandrift.SodiumRiftBridge;
import dimblend.client.bandrift.VolumetricRiftState;
import net.caffeinemc.mods.sodium.client.gl.shader.uniform.GlUniformFloat4v;
import net.caffeinemc.mods.sodium.client.gl.shader.uniform.GlUniformInt;
import net.caffeinemc.mods.sodium.client.render.chunk.shader.ChunkShaderOptions;
import net.caffeinemc.mods.sodium.client.render.chunk.shader.DefaultShaderInterface;
import net.caffeinemc.mods.sodium.client.render.chunk.shader.ShaderBindingContext;
import org.lwjgl.opengl.GL13;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Uploads rift uniforms once per bound Sodium pass and tracks the main lightmap. */
@Mixin(value = DefaultShaderInterface.class, remap = false)
public abstract class DefaultShaderInterfaceRiftUniformsMixin {
    @Unique
    private GlUniformInt dimblend$uRiftMode;
    @Unique
    private GlUniformFloat4v dimblend$uRiftPlane;
    @Unique
    private GlUniformFloat4v dimblend$uRiftCenter;
    @Unique
    private GlUniformFloat4v dimblend$uRiftRadii;
    @Unique
    private GlUniformFloat4v dimblend$uRiftStyle;
    @Unique
    private GlUniformFloat4v dimblend$uRiftCam;

    @Unique
    private int dimblend$lastRiftMode;

    @Inject(method = "<init>(Lnet/caffeinemc/mods/sodium/client/render/chunk/shader/ShaderBindingContext;"
            + "Lnet/caffeinemc/mods/sodium/client/render/chunk/shader/ChunkShaderOptions;)V",
            at = @At("TAIL"), require = 1, allow = 1)
    private void dimblend$bindRiftUniforms(
            ShaderBindingContext context, ChunkShaderOptions options, CallbackInfo ci) {
        this.dimblend$uRiftMode = context.bindUniformOptional("u_RiftMode", GlUniformInt::new);
        if (this.dimblend$uRiftMode == null) {
            return; // stock program: the remaining five locations are absent too
        }
        this.dimblend$uRiftPlane = context.bindUniformOptional("u_RiftPlane", GlUniformFloat4v::new);
        this.dimblend$uRiftCenter = context.bindUniformOptional("u_RiftCenter", GlUniformFloat4v::new);
        this.dimblend$uRiftRadii = context.bindUniformOptional("u_RiftRadii", GlUniformFloat4v::new);
        this.dimblend$uRiftStyle = context.bindUniformOptional("u_RiftStyle", GlUniformFloat4v::new);
        this.dimblend$uRiftCam = context.bindUniformOptional("u_RiftCam", GlUniformFloat4v::new);
    }

    @Unique
    private void dimblend$writeRiftUniforms() {
        if (this.dimblend$uRiftMode == null) {
            return;
        }
        int mode = VolumetricRiftState.mode();
        if (mode == 0) {
            if (this.dimblend$lastRiftMode != 0) {
                this.dimblend$uRiftMode.setInt(0);
                this.dimblend$lastRiftMode = 0;
            }
            return;
        }
        this.dimblend$uRiftMode.setInt(mode);
        this.dimblend$lastRiftMode = mode;
        if (this.dimblend$uRiftPlane != null) {
            this.dimblend$uRiftPlane.set(VolumetricRiftState.plane());
        }
        if (this.dimblend$uRiftCenter != null) {
            this.dimblend$uRiftCenter.set(VolumetricRiftState.center());
        }
        if (this.dimblend$uRiftRadii != null) {
            this.dimblend$uRiftRadii.set(VolumetricRiftState.radii());
        }
        if (this.dimblend$uRiftStyle != null) {
            this.dimblend$uRiftStyle.set(VolumetricRiftState.style());
        }
        if (this.dimblend$uRiftCam != null) {
            this.dimblend$uRiftCam.set(VolumetricRiftState.cam());
        }
    }

    @Inject(method = "setupState()V", at = @At("TAIL"), require = 1, allow = 1)
    private void dimblend$setupRiftState(CallbackInfo ci) {
        // begin() binds the program first. Upload the current context on each active pass.
        this.dimblend$writeRiftUniforms();
        int textureId = VolumetricRiftState.lightTextureOverride();
        if (textureId > 0) {
            // Sodium's LIGHT slot is GL texture unit 1 (BLOCK is 0). setupState already bound the
            // main lightmap here, so this is the last word for the current pass.
            GlStateManager._activeTexture(GL13.GL_TEXTURE1);
            GlStateManager._bindTexture(textureId);
            return;
        }
        // No override: this is a normal pass, so the texture Sodium just bound into the LIGHT slot
        // is the main lightmap. Remember its id once — the mirage pass needs it after the terrain
        // render type has already cleared the shader texture slot back to 0.
        SodiumRiftBridge.noteMainLightmap(RenderSystem.getShaderTexture(2));
    }
}
