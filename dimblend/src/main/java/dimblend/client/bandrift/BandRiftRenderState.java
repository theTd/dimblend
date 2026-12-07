package dimblend.client.bandrift;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.renderer.ShaderInstance;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL14;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;

/**
 * Narrow GL state guard for the two band-rift passes.
 *
 * <p>{@code AFTER_TRANSLUCENT_BLOCKS} fires from inside {@code LevelRenderer.renderSectionLayer}
 * with the translucent render type's state still applied, and {@code AFTER_LEVEL} fires right
 * before the first-person hand pass. Both call sites keep drawing after we return, so every piece
 * of state either pass touches is captured here and restored verbatim — including the raw program
 * id, the vertex array, the texture binding of unit 0 and the separate alpha blend equation, which
 * {@link RenderSystem} does not track.</p>
 *
 * <p>Frame buffers are <b>never cleared</b> here: only the colour attachment is blitted, by
 * {@code GL_COLOR_BUFFER_BIT}. Clearing depth and stencil together on a Veil-managed target is the
 * known depth-zero trap.</p>
 */
final class BandRiftRenderState implements AutoCloseable {
    private final int readFramebuffer = GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING);
    private final int drawFramebuffer = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
    private final boolean depthTest = GL11.glIsEnabled(GL11.GL_DEPTH_TEST);
    private final boolean depthMask = GL11.glGetBoolean(GL11.GL_DEPTH_WRITEMASK);
    private final int depthFunc = GL11.glGetInteger(GL11.GL_DEPTH_FUNC);
    private final boolean blend = GL11.glIsEnabled(GL11.GL_BLEND);
    private final boolean cullFace = GL11.glIsEnabled(GL11.GL_CULL_FACE);
    private final boolean stencil = GL11.glIsEnabled(GL11.GL_STENCIL_TEST);
    private final boolean scissor = GL11.glIsEnabled(GL11.GL_SCISSOR_TEST);
    private final int sourceRgb = GL11.glGetInteger(GL14.GL_BLEND_SRC_RGB);
    private final int destRgb = GL11.glGetInteger(GL14.GL_BLEND_DST_RGB);
    private final int sourceAlpha = GL11.glGetInteger(GL14.GL_BLEND_SRC_ALPHA);
    private final int destAlpha = GL11.glGetInteger(GL14.GL_BLEND_DST_ALPHA);
    private final int equationRgb = GL11.glGetInteger(GL20.GL_BLEND_EQUATION_RGB);
    private final int equationAlpha = GL11.glGetInteger(GL20.GL_BLEND_EQUATION_ALPHA);
    private final TextureBindings textures = TextureBindings.capture(GL_TEXTURES);
    private final int program = GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM);
    private final int vertexArray = GL11.glGetInteger(GL30.GL_VERTEX_ARRAY_BINDING);
    private final int[] viewport = new int[4];
    private final int[] colorMask = new int[4];
    private final float[] shaderColor = new float[4];
    private final ShaderInstance shader = RenderSystem.getShader();

    interface TextureUnits {
        int active();
        int binding();
        void select(int unit);
        void bind(int texture);
    }

    private static final TextureUnits GL_TEXTURES = new TextureUnits() {
        public int active() { return GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE); }
        public int binding() { return GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D); }
        public void select(int unit) {
            GlStateManager._activeTexture(unit);
            GL13.glActiveTexture(unit);
        }
        public void bind(int texture) {
            GlStateManager._bindTexture(texture);
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, texture);
        }
    };

    // ShaderInstance binds samplers by their list index: Sampler0 and Sampler2 use units 0 and 1.
    // Texture creation may also bind on the unit that was active on entry.
    record TextureBindings(int entryUnit, int entryTexture, int block, int light) {
        static TextureBindings capture(TextureUnits gl) {
            int entry = gl.active();
            int texture = gl.binding();
            gl.select(GL13.GL_TEXTURE0);
            int block = gl.binding();
            gl.select(GL13.GL_TEXTURE1);
            int light = gl.binding();
            gl.select(entry);
            return new TextureBindings(entry, texture, block, light);
        }

        void restore(TextureUnits gl) {
            gl.select(GL13.GL_TEXTURE0);
            gl.bind(block);
            gl.select(GL13.GL_TEXTURE1);
            gl.bind(light);
            gl.select(entryUnit);
            if (entryUnit != GL13.GL_TEXTURE0 && entryUnit != GL13.GL_TEXTURE1) gl.bind(entryTexture);
        }
    }

    BandRiftRenderState() {
        GL11.glGetIntegerv(GL11.GL_VIEWPORT, this.viewport);
        GL11.glGetIntegerv(GL11.GL_COLOR_WRITEMASK, this.colorMask);
        float[] currentColor = RenderSystem.getShaderColor();
        System.arraycopy(currentColor, 0, this.shaderColor, 0, Math.min(currentColor.length, this.shaderColor.length));
    }

    /** Translucent world geometry: depth-tested, no depth write, alpha blended, no culling. */
    void applyMembrane() {
        GL11.glDisable(GL11.GL_SCISSOR_TEST);
        GL11.glDisable(GL11.GL_STENCIL_TEST);
        RenderSystem.enableDepthTest();
        GL11.glEnable(GL11.GL_DEPTH_TEST);
        GlStateManager._depthFunc(GL11.GL_LEQUAL);
        GL11.glDepthFunc(GL11.GL_LEQUAL);
        RenderSystem.depthMask(false);
        GL11.glDepthMask(false);
        RenderSystem.colorMask(true, true, true, true);
        GL11.glColorMask(true, true, true, true);
        RenderSystem.enableBlend();
        GL11.glEnable(GL11.GL_BLEND);
        RenderSystem.blendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA,
                GL11.GL_ONE, GL11.GL_ONE_MINUS_SRC_ALPHA);
        GL14.glBlendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA,
                GL11.GL_ONE, GL11.GL_ONE_MINUS_SRC_ALPHA);
        RenderSystem.blendEquation(GL14.GL_FUNC_ADD);
        GL20.glBlendEquationSeparate(GL14.GL_FUNC_ADD, GL14.GL_FUNC_ADD);
        RenderSystem.disableCull();
        GL11.glDisable(GL11.GL_CULL_FACE);
        RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
    }

    /** Full-screen colour pass: no depth, no blending (alpha comes straight from the shader). */
    void applyGlitch() {
        GL11.glDisable(GL11.GL_SCISSOR_TEST);
        GL11.glDisable(GL11.GL_STENCIL_TEST);
        RenderSystem.disableDepthTest();
        GL11.glDisable(GL11.GL_DEPTH_TEST);
        RenderSystem.depthMask(false);
        GL11.glDepthMask(false);
        RenderSystem.colorMask(true, true, true, true);
        GL11.glColorMask(true, true, true, true);
        RenderSystem.disableBlend();
        GL11.glDisable(GL11.GL_BLEND);
        RenderSystem.disableCull();
        GL11.glDisable(GL11.GL_CULL_FACE);
        RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
    }

    @Override
    public void close() {
        if (this.depthTest) {
            RenderSystem.enableDepthTest();
            GL11.glEnable(GL11.GL_DEPTH_TEST);
        } else {
            RenderSystem.disableDepthTest();
            GL11.glDisable(GL11.GL_DEPTH_TEST);
        }
        RenderSystem.depthMask(this.depthMask);
        GL11.glDepthMask(this.depthMask);
        GlStateManager._depthFunc(this.depthFunc);
        GL11.glDepthFunc(this.depthFunc);
        boolean r = this.colorMask[0] != 0;
        boolean g = this.colorMask[1] != 0;
        boolean b = this.colorMask[2] != 0;
        boolean a = this.colorMask[3] != 0;
        RenderSystem.colorMask(r, g, b, a);
        GL11.glColorMask(r, g, b, a);
        if (this.blend) {
            RenderSystem.enableBlend();
            GL11.glEnable(GL11.GL_BLEND);
        } else {
            RenderSystem.disableBlend();
            GL11.glDisable(GL11.GL_BLEND);
        }
        RenderSystem.blendFuncSeparate(this.sourceRgb, this.destRgb, this.sourceAlpha, this.destAlpha);
        GL14.glBlendFuncSeparate(this.sourceRgb, this.destRgb, this.sourceAlpha, this.destAlpha);
        RenderSystem.blendEquation(this.equationRgb);
        GL20.glBlendEquationSeparate(this.equationRgb, this.equationAlpha);
        if (this.cullFace) {
            RenderSystem.enableCull();
            GL11.glEnable(GL11.GL_CULL_FACE);
        } else {
            RenderSystem.disableCull();
            GL11.glDisable(GL11.GL_CULL_FACE);
        }
        if (this.stencil) {
            GL11.glEnable(GL11.GL_STENCIL_TEST);
        } else {
            GL11.glDisable(GL11.GL_STENCIL_TEST);
        }
        if (this.scissor) {
            GL11.glEnable(GL11.GL_SCISSOR_TEST);
        } else {
            GL11.glDisable(GL11.GL_SCISSOR_TEST);
        }
        RenderSystem.setShaderColor(this.shaderColor[0], this.shaderColor[1], this.shaderColor[2], this.shaderColor[3]);
        this.textures.restore(GL_TEXTURES);
        if (this.shader != null) {
            RenderSystem.setShader(() -> this.shader);
        }
        GlStateManager._glUseProgram(this.program);
        GlStateManager._glBindVertexArray(this.vertexArray);
        GlStateManager._glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, this.readFramebuffer);
        GlStateManager._glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, this.drawFramebuffer);
        RenderSystem.viewport(this.viewport[0], this.viewport[1], this.viewport[2], this.viewport[3]);
    }
}
