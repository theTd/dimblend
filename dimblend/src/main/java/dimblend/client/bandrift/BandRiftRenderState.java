package dimblend.client.bandrift;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import java.nio.IntBuffer;
import net.minecraft.client.renderer.ShaderInstance;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL14;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;
import org.lwjgl.system.MemoryStack;

/** Preserves raw GL state touched by each rift pass, including Veil and Fabulous targets. */
final class BandRiftRenderState implements AutoCloseable {
    enum Pass {
        MIRAGE, MEMBRANE, GLITCH, FLASH
    }

    private final Pass pass;
    private final int readFramebuffer;
    private final int drawFramebuffer;
    private final boolean depthTest = GL11.glIsEnabled(GL11.GL_DEPTH_TEST);
    private final boolean depthMask = GL11.glGetBoolean(GL11.GL_DEPTH_WRITEMASK);
    private final int depthFunc;
    private final boolean blend = GL11.glIsEnabled(GL11.GL_BLEND);
    private final boolean cullFace = GL11.glIsEnabled(GL11.GL_CULL_FACE);
    private final boolean stencil;
    private final boolean scissor;
    private final int sourceRgb;
    private final int destRgb;
    private final int sourceAlpha;
    private final int destAlpha;
    private final int equationRgb;
    private final int equationAlpha;
    private final TextureBindings textures;
    private final int program = GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM);
    private final int vertexArray = GL11.glGetInteger(GL30.GL_VERTEX_ARRAY_BINDING);
    private final ShaderInstance shader = RenderSystem.getShader();
    private final int viewportX;
    private final int viewportY;
    private final int viewportWidth;
    private final int viewportHeight;
    private final int colorMask;
    private final float shaderRed;
    private final float shaderGreen;
    private final float shaderBlue;
    private final float shaderAlpha;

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
            return capture(gl, true);
        }

        static TextureBindings capture(TextureUnits gl, boolean touchesLight) {
            int entry = gl.active();
            int texture = gl.binding();
            int block = texture;
            if (entry != GL13.GL_TEXTURE0) {
                gl.select(GL13.GL_TEXTURE0);
                block = gl.binding();
            }
            int light = -1;
            if (touchesLight) {
                if (entry == GL13.GL_TEXTURE1) {
                    light = texture;
                } else {
                    gl.select(GL13.GL_TEXTURE1);
                    light = gl.binding();
                }
            }
            gl.select(entry);
            return new TextureBindings(entry, texture, block, light);
        }

        void restore(TextureUnits gl) {
            gl.select(GL13.GL_TEXTURE0);
            gl.bind(block);
            if (light >= 0) {
                gl.select(GL13.GL_TEXTURE1);
                gl.bind(light);
            }
            gl.select(entryUnit);
            if (entryUnit != GL13.GL_TEXTURE0 && (entryUnit != GL13.GL_TEXTURE1 || light < 0)) {
                gl.bind(entryTexture);
            }
        }
    }

    BandRiftRenderState(Pass pass) {
        this.pass = pass;
        boolean screen = pass == Pass.GLITCH || pass == Pass.FLASH;
        this.readFramebuffer = pass == Pass.GLITCH ? GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING) : 0;
        this.drawFramebuffer = pass == Pass.GLITCH ? GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING) : 0;
        this.depthFunc = screen ? 0 : GL11.glGetInteger(GL11.GL_DEPTH_FUNC);
        this.stencil = pass != Pass.MIRAGE && GL11.glIsEnabled(GL11.GL_STENCIL_TEST);
        this.scissor = pass != Pass.MIRAGE && GL11.glIsEnabled(GL11.GL_SCISSOR_TEST);
        this.sourceRgb = pass == Pass.GLITCH ? 0 : GL11.glGetInteger(GL14.GL_BLEND_SRC_RGB);
        this.destRgb = pass == Pass.GLITCH ? 0 : GL11.glGetInteger(GL14.GL_BLEND_DST_RGB);
        this.sourceAlpha = pass == Pass.GLITCH ? 0 : GL11.glGetInteger(GL14.GL_BLEND_SRC_ALPHA);
        this.destAlpha = pass == Pass.GLITCH ? 0 : GL11.glGetInteger(GL14.GL_BLEND_DST_ALPHA);
        this.equationRgb = pass == Pass.GLITCH ? 0 : GL11.glGetInteger(GL20.GL_BLEND_EQUATION_RGB);
        this.equationAlpha = pass == Pass.GLITCH ? 0 : GL11.glGetInteger(GL20.GL_BLEND_EQUATION_ALPHA);
        this.textures = switch (pass) {
            case MIRAGE -> TextureBindings.capture(GL_TEXTURES);
            case GLITCH -> TextureBindings.capture(GL_TEXTURES, false);
            case MEMBRANE, FLASH -> null;
        };
        try (MemoryStack stack = MemoryStack.stackPush()) {
            IntBuffer scratch = stack.mallocInt(4);
            GL11.glGetIntegerv(GL11.GL_COLOR_WRITEMASK, scratch);
            this.colorMask = scratch.get(0) | scratch.get(1) << 1 | scratch.get(2) << 2 | scratch.get(3) << 3;
            if (screen) {
                GL11.glGetIntegerv(GL11.GL_VIEWPORT, scratch);
                this.viewportX = scratch.get(0);
                this.viewportY = scratch.get(1);
                this.viewportWidth = scratch.get(2);
                this.viewportHeight = scratch.get(3);
            } else {
                this.viewportX = this.viewportY = this.viewportWidth = this.viewportHeight = 0;
            }
        }
        float[] currentColor = RenderSystem.getShaderColor();
        this.shaderRed = currentColor[0];
        this.shaderGreen = currentColor[1];
        this.shaderBlue = currentColor[2];
        this.shaderAlpha = currentColor[3];
    }

    int drawFramebuffer() {
        return this.drawFramebuffer;
    }

    void selectBlockTexture() {
        GL_TEXTURES.select(GL13.GL_TEXTURE0);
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
        applyAlphaBlend();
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

    void applyAlphaBlend() {
        RenderSystem.enableBlend();
        GL11.glEnable(GL11.GL_BLEND);
        RenderSystem.blendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA,
                GL11.GL_ONE, GL11.GL_ONE_MINUS_SRC_ALPHA);
        GL14.glBlendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA,
                GL11.GL_ONE, GL11.GL_ONE_MINUS_SRC_ALPHA);
        RenderSystem.blendEquation(GL14.GL_FUNC_ADD);
        GL20.glBlendEquationSeparate(GL14.GL_FUNC_ADD, GL14.GL_FUNC_ADD);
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
        if (this.depthFunc != 0) {
            GlStateManager._depthFunc(this.depthFunc);
            GL11.glDepthFunc(this.depthFunc);
        }
        boolean r = (this.colorMask & 1) != 0;
        boolean g = (this.colorMask & 2) != 0;
        boolean b = (this.colorMask & 4) != 0;
        boolean a = (this.colorMask & 8) != 0;
        RenderSystem.colorMask(r, g, b, a);
        GL11.glColorMask(r, g, b, a);
        if (this.blend) {
            RenderSystem.enableBlend();
            GL11.glEnable(GL11.GL_BLEND);
        } else {
            RenderSystem.disableBlend();
            GL11.glDisable(GL11.GL_BLEND);
        }
        if (this.pass != Pass.GLITCH) {
            RenderSystem.blendFuncSeparate(this.sourceRgb, this.destRgb, this.sourceAlpha, this.destAlpha);
            GL14.glBlendFuncSeparate(this.sourceRgb, this.destRgb, this.sourceAlpha, this.destAlpha);
            RenderSystem.blendEquation(this.equationRgb);
            GL20.glBlendEquationSeparate(this.equationRgb, this.equationAlpha);
        }
        if (this.cullFace) {
            RenderSystem.enableCull();
            GL11.glEnable(GL11.GL_CULL_FACE);
        } else {
            RenderSystem.disableCull();
            GL11.glDisable(GL11.GL_CULL_FACE);
        }
        if (this.pass != Pass.MIRAGE) {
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
        }
        RenderSystem.setShaderColor(this.shaderRed, this.shaderGreen, this.shaderBlue, this.shaderAlpha);
        if (this.textures != null) {
            this.textures.restore(GL_TEXTURES);
        }
        if (this.shader != RenderSystem.getShader()) {
            RenderSystem.setShader(() -> this.shader);
        }
        GlStateManager._glUseProgram(this.program);
        GlStateManager._glBindVertexArray(this.vertexArray);
        if (this.pass == Pass.GLITCH) {
            GlStateManager._glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, this.readFramebuffer);
            GlStateManager._glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, this.drawFramebuffer);
        }
        if (this.pass == Pass.GLITCH || this.pass == Pass.FLASH) {
            RenderSystem.viewport(this.viewportX, this.viewportY, this.viewportWidth, this.viewportHeight);
        }
    }
}
