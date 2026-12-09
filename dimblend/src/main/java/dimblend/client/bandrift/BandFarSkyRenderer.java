package dimblend.client.bandrift;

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
import org.joml.Matrix4fc;
import org.joml.Vector4f;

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
    private static Uniform ndcBounds;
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
        VolumetricRiftMath.Params shell = VolumetricRiftState.shell();
        if (shader == null || shell == null) {
            return false;
        }
        bindUniforms(shader);
        if (viewProj == null || invViewProj == null || ndcBounds == null) {
            return false;
        }
        VIEW_PROJ.set(event.getProjectionMatrix()).mul(event.getModelViewMatrix());
        NdcBounds bounds = projectBounds(VIEW_PROJ, shell);
        if (bounds.empty()) {
            return true;
        }
        VIEW_PROJ.invert(INVERSE);
        shader.setDefaultUniforms(VertexFormat.Mode.QUADS, event.getModelViewMatrix(),
                event.getProjectionMatrix(), Minecraft.getInstance().getWindow());
        invViewProj.set(INVERSE);
        viewProj.set(VIEW_PROJ);
        ndcBounds.set(bounds.minX(), bounds.minY(), bounds.maxX(), bounds.maxY());
        writeRiftUniforms();

        try (var guard = new BandRiftRenderState(BandRiftRenderState.Pass.MEMBRANE)) {
            guard.applyMembrane();
            VertexBuffer buffer = quad();
            if (buffer == null) {
                return false;
            }
            shader.apply();
            try {
                buffer.bind();
                try {
                    buffer.draw();
                } finally {
                    VertexBuffer.unbind();
                }
            } finally {
                shader.clear();
            }
            VolumetricRiftState.noteFarDraw();
        }
        return true;
    }

    record NdcBounds(float minX, float minY, float maxX, float maxY) {
        static final NdcBounds FULL = new NdcBounds(-1.0F, -1.0F, 1.0F, 1.0F);
        static final NdcBounds EMPTY = new NdcBounds(0.0F, 0.0F, 0.0F, 0.0F);

        boolean empty() {
            return minX >= maxX || minY >= maxY;
        }
    }

    static NdcBounds projectBounds(Matrix4fc viewProj, VolumetricRiftMath.Params shell) {
        if (shell.closed()) {
            return NdcBounds.EMPTY;
        }
        if (shell.planeW() <= 0.05F) {
            return NdcBounds.FULL;
        }
        float x = shell.normalX() * shell.planeW();
        float ry = Math.max(shell.radiusY(), 1.0E-3F);
        float rz = Math.max(shell.radiusZ(), 1.0E-3F);
        float scale = Math.max(shell.secScale(), 1.0E-3F);
        var bounds = new Vector4f(Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY,
                Float.NEGATIVE_INFINITY, Float.NEGATIVE_INFINITY);
        var clip = new Vector4f();
        if (shell.open() > VolumetricRiftMath.CLOSED_OPEN
                && !includeAperture(viewProj, bounds, clip, x, shell.centerY(), shell.centerZ(), ry, rz)) {
            return NdcBounds.FULL;
        }
        if (shell.secOpen() > VolumetricRiftMath.CLOSED_OPEN
                && !includeAperture(viewProj, bounds, clip, x, shell.secCenterY(), shell.secCenterZ(),
                        Math.max(ry * scale, 1.0E-3F), Math.max(rz * scale, 1.0E-3F))) {
            return NdcBounds.FULL;
        }
        // Allow for rounding in the inverse projection and NDC interpolation.
        float pad = 1.0E-4F;
        return new NdcBounds(clampNdc(bounds.x - pad), clampNdc(bounds.y - pad),
                clampNdc(bounds.z + pad), clampNdc(bounds.w + pad));
    }

    private static boolean includeAperture(Matrix4fc viewProj, Vector4f bounds, Vector4f clip,
                                           float x, float y, float z, float ry, float rz) {
        float halfY = ry * VolumetricRiftMath.APERTURE_LIMIT;
        float halfZ = rz * VolumetricRiftMath.APERTURE_LIMIT;
        double originW = viewProj.m33();
        double farPlaneOffset = originW - viewProj.m32();
        for (int sideY = -1; sideY <= 1; sideY += 2) {
            for (int sideZ = -1; sideZ <= 1; sideZ += 2) {
                viewProj.transform(x, y + sideY * halfY, z + sideZ * halfZ, 0.0F, clip);
                double pointW = clip.w + originW;
                // The fragment shader unprojects the far plane, then traces from (0,0,0).
                // Extend this ray to clip Z=W before projecting to preserve coverage with view bob.
                double farPlaneSlope = (double) clip.z - clip.w;
                double rayW = farPlaneOffset * clip.w + farPlaneSlope * originW;
                if (!(pointW > 1.0E-4 && farPlaneOffset > 1.0E-6 && rayW > 0.0)) {
                    return false;
                }
                float ndcX = (float) ((farPlaneOffset * clip.x + farPlaneSlope * viewProj.m30()) / rayW);
                float ndcY = (float) ((farPlaneOffset * clip.y + farPlaneSlope * viewProj.m31()) / rayW);
                if (!Float.isFinite(ndcX) || !Float.isFinite(ndcY)) {
                    return false;
                }
                bounds.x = Math.min(bounds.x, ndcX);
                bounds.y = Math.min(bounds.y, ndcY);
                bounds.z = Math.max(bounds.z, ndcX);
                bounds.w = Math.max(bounds.w, ndcY);
            }
        }
        return true;
    }

    private static float clampNdc(float value) {
        return Math.max(-1.0F, Math.min(1.0F, value));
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
        ndcBounds = shader.getUniform("u_NdcBounds");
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
        ndcBounds = null;
        riftMode = null;
        riftPlane = null;
        riftCenter = null;
        riftRadii = null;
        riftStyle = null;
        riftCam = null;
    }
}
