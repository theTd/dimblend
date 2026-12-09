package dimblend.client.mirage;

import com.mojang.blaze3d.vertex.VertexConsumer;
import javax.annotation.Nullable;

/** Adapts the fluid renderer's section-local positions to the column-local vertex stream. */
final class YOffsetVertexConsumer implements VertexConsumer {
    private VertexConsumer target;
    private int yOffset;

    void reset(@Nullable VertexConsumer target, int yOffset) {
        this.target = target;
        this.yOffset = yOffset;
    }

    @Override
    public VertexConsumer addVertex(float x, float y, float z) {
        this.target.addVertex(x, y + this.yOffset, z);
        return this;
    }

    @Override
    public VertexConsumer setColor(int r, int g, int b, int a) {
        this.target.setColor(r, g, b, a);
        return this;
    }

    @Override
    public VertexConsumer setUv(float u, float v) {
        this.target.setUv(u, v);
        return this;
    }

    @Override
    public VertexConsumer setUv1(int u, int v) {
        this.target.setUv1(u, v);
        return this;
    }

    @Override
    public VertexConsumer setUv2(int u, int v) {
        this.target.setUv2(u, v);
        return this;
    }

    @Override
    public VertexConsumer setNormal(float x, float y, float z) {
        this.target.setNormal(x, y, z);
        return this;
    }
}
