package dimblend.client.bandrift;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.shaders.Uniform;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexBuffer;
import com.mojang.blaze3d.vertex.VertexFormat;
import javax.annotation.Nullable;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ShaderInstance;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL14;
import org.lwjgl.opengl.GL20;

/**
 * Draws the reverse-side warning film over the aperture, using the same world-space ray test as the
 * terrain mask.
 *
 * <p>Called only from {@code BandRiftRenderer}'s {@code AFTER_BLOCK_ENTITIES} reverse path (item 5/6):
 * the forward side shows the End Gateway starfield doorway untouched, the reverse side covers
 * exactly that doorway with a 60 % red film so 40 % of the starfield still reads through it. The
 * shader writes the ray/plane hit depth unconditionally while the caller keeps
 * {@code depthMask(false)}, so nearer geometry still occludes the film without the film ever
 * writing depth.</p>
 */
public final class BandFarSkyRenderer {
    private static final Matrix4f INVERSE = new Matrix4f();

    private static final Matrix4f VIEW_PROJ = new Matrix4f();
    private static VertexBuffer quad;
    private static ShaderInstance cached;
    private static Uniform invViewProj;
    private static Uniform viewProj;
    private static Uniform riftMode;
    private static Uniform riftPlane;
    private static Uniform riftCenter;
    private static Uniform riftRadii;
    private static Uniform riftStyle;
    private static Uniform riftCam;

    private BandFarSkyRenderer() {
    }

    public static boolean render(RenderLevelStageEvent event) {
        ShaderInstance shader = BandRiftShaders.farSky();
        VertexBuffer buffer = quad();
        if (shader == null || buffer == null) {
            return false;
        }
        Minecraft minecraft = Minecraft.getInstance();
        bindUniforms(shader);
        VIEW_PROJ.set(event.getProjectionMatrix()).mul(event.getModelViewMatrix());
        VIEW_PROJ.invert(INVERSE);
        shader.setDefaultUniforms(VertexFormat.Mode.QUADS, event.getModelViewMatrix(), event.getProjectionMatrix(), minecraft.getWindow());
        if (viewProj == null || invViewProj == null) {
            return false;
        }
        invViewProj.set(INVERSE);
        viewProj.set(VIEW_PROJ);
        writeRiftUniforms();

        RenderSystem.enableDepthTest();
        RenderSystem.depthFunc(GL11.GL_LEQUAL);
        // Translucent film: blend against the starfield already in the colour buffer and never
        // write depth (the shader still writes gl_FragDepth, so the depth test sees the doorway).
        RenderSystem.depthMask(false);
        RenderSystem.enableBlend();
        RenderSystem.blendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA,
                GL11.GL_ONE, GL11.GL_ONE_MINUS_SRC_ALPHA);
        RenderSystem.blendEquation(GL14.GL_FUNC_ADD);
        GL20.glBlendEquationSeparate(GL14.GL_FUNC_ADD, GL14.GL_FUNC_ADD);
        RenderSystem.disableCull();
        try {
            shader.apply();
            buffer.bind();
            try {
                buffer.draw();
            } finally {
                VertexBuffer.unbind();
            }
            VolumetricRiftState.noteFarDraw();
        } finally {
            shader.clear();
        }
        return true;
    }

    private static void writeRiftUniforms() {
        if (riftMode != null) {
            riftMode.set(VolumetricRiftState.mode());
        }
        float[] plane = VolumetricRiftState.plane();
        if (riftPlane != null) {
            riftPlane.set(plane[0], plane[1], plane[2], plane[3]);
        }
        float[] center = VolumetricRiftState.center();
        if (riftCenter != null) {
            riftCenter.set(center[0], center[1], center[2], center[3]);
        }
        float[] radii = VolumetricRiftState.radii();
        if (riftRadii != null) {
            riftRadii.set(radii[0], radii[1], radii[2], radii[3]);
        }
        float[] style = VolumetricRiftState.style();
        if (riftStyle != null) {
            riftStyle.set(style[0], style[1], style[2], style[3]);
        }
        float[] cam = VolumetricRiftState.cam();
        if (riftCam != null) {
            riftCam.set(cam[0], cam[1], cam[2], cam[3]);
        }
    }

    private static void bindUniforms(ShaderInstance shader) {
        if (shader == cached) {
            return;
        }
        cached = shader;
        invViewProj = shader.getUniform("u_InvViewProj");
        viewProj = shader.getUniform("u_ViewProj");
        riftMode = shader.getUniform("u_RiftMode");
        riftPlane = shader.getUniform("u_RiftPlane");
        riftCenter = shader.getUniform("u_RiftCenter");
        riftRadii = shader.getUniform("u_RiftRadii");
        riftStyle = shader.getUniform("u_RiftStyle");
        riftCam = shader.getUniform("u_RiftCam");
    }

    @Nullable
    private static VertexBuffer quad() {
        if (quad != null) {
            return quad;
        }
        BufferBuilder builder = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION);
        builder.addVertex(-1.0F, -1.0F, 0.0F);
        builder.addVertex(1.0F, -1.0F, 0.0F);
        builder.addVertex(1.0F, 1.0F, 0.0F);
        builder.addVertex(-1.0F, 1.0F, 0.0F);
        MeshData data = builder.build();
        if (data == null) {
            return null;
        }
        VertexBuffer created = new VertexBuffer(VertexBuffer.Usage.STATIC);
        created.bind();
        try {
            created.upload(data);
        } finally {
            VertexBuffer.unbind();
        }
        quad = created;
        return created;
    }

    /** Releases the quad; render thread only, called on level unload. */
    public static void close() {
        if (quad != null) {
            quad.close();
            quad = null;
        }
        cached = null;
        invViewProj = null;
        viewProj = null;
        riftMode = null;
        riftPlane = null;
        riftCenter = null;
        riftRadii = null;
        riftStyle = null;
        riftCam = null;
    }
}
