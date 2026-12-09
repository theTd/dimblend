package dimblend.client.mirage;

import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.VertexBuffer;
import java.util.function.Consumer;
import javax.annotation.Nullable;
import net.minecraft.world.phys.AABB;

/**
 * GPU buffers of one mirage column: up to three {@link VertexBuffer}s (solid / cutout /
 * translucent) in column-local coordinates, plus the origin the shader adds.
 *
 * <p>Every upload follows the POC crash rule: {@code vbo.bind(); vbo.upload(mesh); unbind();}.
 * {@code upload} closes the {@link MeshData} (and therefore its {@code ByteBufferBuilder.Result}),
 * so the caller's builder can be freed immediately afterwards.</p>
 *
 * <p>Creation and {@link #close()} both require the render thread;
 * {@link ClientMirageManager} only calls them from the render stage or a level unload.</p>
 */
public final class MirageSectionMesh {
    public static final int LAYER_SOLID = 0;
    public static final int LAYER_CUTOUT = 1;
    public static final int LAYER_TRANSLUCENT = 2;
    public static final int LAYERS = 3;

    private final int originX;
    private final int originY;
    private final int originZ;
    private final AABB bounds;
    private final VertexBuffer[] buffers = new VertexBuffer[LAYERS];

    MirageSectionMesh(int originX, int originY, int originZ, @Nullable AABB bounds) {
        this.originX = originX;
        this.originY = originY;
        this.originZ = originZ;
        this.bounds = bounds;
    }

    public int originX() {
        return this.originX;
    }

    public int originY() {
        return this.originY;
    }

    public int originZ() {
        return this.originZ;
    }

    @Nullable
    public VertexBuffer buffer(int layer) {
        return this.buffers[layer];
    }

    public boolean hasAny() {
        return layerCount() != 0;
    }

    int layerCount() {
        int count = 0;
        for (VertexBuffer buffer : this.buffers) {
            if (buffer != null) count++;
        }
        return count;
    }

    @Nullable
    AABB bounds() {
        return this.bounds;
    }

    public boolean has(int layer) {
        return this.buffers[layer] != null;
    }

    /** Uploads one layer into a replacement column. Render thread only. */
    void upload(int layer, MeshData mesh) {
        VertexBuffer buffer = new VertexBuffer(VertexBuffer.Usage.STATIC);
        this.buffers[layer] = buffer;
        buffer.bind();
        try {
            buffer.upload(mesh);
        } finally {
            VertexBuffer.unbind();
        }
    }

    /** Draws one layer; the caller has already applied the shader and written the uniforms. */
    public boolean draw(int layer) {
        VertexBuffer buffer = this.buffers[layer];
        if (buffer == null) {
            return false;
        }
        buffer.bind();
        try {
            buffer.draw();
        } finally {
            VertexBuffer.unbind();
        }
        return true;
    }

    /** Releases every buffer. Render thread only; safe to call twice. */
    public void close() {
        retire(VertexBuffer::close);
    }

    void retire(Consumer<VertexBuffer> disposal) {
        for (int i = 0; i < LAYERS; i++) {
            VertexBuffer buffer = this.buffers[i];
            if (buffer != null) {
                this.buffers[i] = null;
                disposal.accept(buffer);
            }
        }
    }
}
