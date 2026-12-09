package dimblend.client.mirage;

import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexFormat;
import java.nio.ByteOrder;
import java.util.Arrays;
import java.util.function.BooleanSupplier;
import javax.annotation.Nullable;
import net.minecraft.client.renderer.ItemBlockRenderTypes;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.BlockRenderDispatcher;
import net.minecraft.client.renderer.block.ModelBlockRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.AABB;

/** Builds up to three BLOCK meshes per column. No GL calls occur here. */
final class MirageSectionBaker {
    private static final long SEED = 0L;

    private MirageSectionBaker() {
    }

    static int sectionOffsetY(int sectionIndex) {
        return sectionIndex << 4;
    }

    /**
     * One workspace is leased from submission until upload or discard. ByteBufferBuilder
     * results reference its native storage, so it is returned only after all MeshData closes.
     */
    static final class Workspace implements AutoCloseable {
        private final ByteBufferBuilder[] bytes = new ByteBufferBuilder[MirageSectionMesh.LAYERS];
        private final MirageSectionLight.Scratch lightScratch = new MirageSectionLight.Scratch();
        private final BufferBuilder[] builders = new BufferBuilder[MirageSectionMesh.LAYERS];
        private final YOffsetVertexConsumer liquid = new YOffsetVertexConsumer();
        private final BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        private final PoseStack pose = new PoseStack();
        private final RandomSource random = RandomSource.create(SEED);

        @Nullable
        Geometry bake(ClientMirageChunk column, MirageBakeView view, BlockRenderDispatcher renderer,
                      BooleanSupplier stillWanted) {
            view.prepareLight(this.lightScratch);
            MeshData[] meshes = new MeshData[MirageSectionMesh.LAYERS];
            boolean built = false;
            try {
                for (int i = 0; i < this.bytes.length; i++) {
                    if (this.bytes[i] == null) this.bytes[i] = new ByteBufferBuilder(4096);
                    this.builders[i] = new BufferBuilder(this.bytes[i], VertexFormat.Mode.QUADS,
                            DefaultVertexFormat.BLOCK);
                }
                // The vanilla SectionCompiler uses the same thread-local cache on its workers.
                ModelBlockRenderer.enableCaching();
                try {
                    for (int section : column.bakeOrder()) {
                        if (!stillWanted.getAsBoolean()) return null;
                        bakeSection(column, view, renderer, section);
                    }
                } finally {
                    ModelBlockRenderer.clearCache();
                }
                for (int i = 0; i < meshes.length; i++) meshes[i] = this.builders[i].build();
                Geometry result = new Geometry(meshes, view.bakedLight(), boundsOf(column, meshes));
                built = true;
                return result;
            } finally {
                Arrays.fill(this.builders, null);
                this.liquid.reset(null, 0);
                if (!built) {
                    for (MeshData mesh : meshes) {
                        if (mesh != null) mesh.close();
                    }
                    // A model may have failed between vertices. Start fresh on the next lease.
                    close();
                }
            }
        }

        private void bakeSection(ClientMirageChunk column, MirageBakeView view,
                                 BlockRenderDispatcher renderer, int section) {
            view.ensureLight(section);
            this.random.setSeed(SEED);
            int originX = column.chunkX() << 4;
            int originZ = column.chunkZ() << 4;
            int offsetY = sectionOffsetY(section);
            int originY = column.getMinBuildHeight() + offsetY;
            for (int y = 0; y < 16; y++) {
                for (int z = 0; z < 16; z++) {
                    for (int x = 0; x < 16; x++) {
                        this.pos.set(originX + x, originY + y, originZ + z);
                        BlockState state = column.localState(x, originY + y, z);
                        if (state.isAir()) continue;
                        FluidState fluid = state.getFluidState();
                        if (!fluid.isEmpty()) {
                            RenderType layer = ItemBlockRenderTypes.getRenderLayer(fluid);
                            this.liquid.reset(this.builders[layer == RenderType.translucent()
                                    ? MirageSectionMesh.LAYER_TRANSLUCENT : MirageSectionMesh.LAYER_SOLID], offsetY);
                            renderer.renderLiquid(this.pos, view, this.liquid, state, fluid);
                        }
                        if (state.getRenderShape() != RenderShape.MODEL) continue;
                        RenderType layer = ItemBlockRenderTypes.getChunkRenderType(state);
                        BufferBuilder builder = this.builders[layer == RenderType.translucent()
                                ? MirageSectionMesh.LAYER_TRANSLUCENT : layer == RenderType.cutoutMipped()
                                ? MirageSectionMesh.LAYER_CUTOUT : MirageSectionMesh.LAYER_SOLID];
                        this.pose.pushPose();
                        try {
                            this.pose.translate(x, offsetY + y, z);
                            renderer.renderBatched(state, this.pos, view, this.pose, builder, true, this.random);
                        } finally {
                            this.pose.popPose();
                        }
                    }
                }
            }
        }

        @Override
        public void close() {
            for (int i = 0; i < this.bytes.length; i++) {
                if (this.bytes[i] != null) {
                    this.bytes[i].close();
                    this.bytes[i] = null;
                }
            }
        }
    }

    /** Worker-side measurement includes model overhang beyond the usual chunk footprint. */
    @Nullable
    private static AABB boundsOf(ClientMirageChunk column, MeshData[] meshes) {
        float minX = Float.POSITIVE_INFINITY, minY = Float.POSITIVE_INFINITY, minZ = Float.POSITIVE_INFINITY;
        float maxX = Float.NEGATIVE_INFINITY, maxY = Float.NEGATIVE_INFINITY, maxZ = Float.NEGATIVE_INFINITY;
        int stride = DefaultVertexFormat.BLOCK.getVertexSize();
        for (MeshData mesh : meshes) {
            if (mesh == null) continue;
            var vertices = mesh.vertexBuffer().order(ByteOrder.nativeOrder());
            for (int i = 0; i < vertices.limit(); i += stride) {
                float x = vertices.getFloat(i);
                float y = vertices.getFloat(i + Float.BYTES);
                float z = vertices.getFloat(i + 2 * Float.BYTES);
                minX = Math.min(minX, x);
                minY = Math.min(minY, y);
                minZ = Math.min(minZ, z);
                maxX = Math.max(maxX, x);
                maxY = Math.max(maxY, y);
                maxZ = Math.max(maxZ, z);
            }
        }
        if (minX == Float.POSITIVE_INFINITY) return null;
        return worldBounds(column.chunkX(), column.getMinBuildHeight(), column.chunkZ(),
                minX, minY, minZ, maxX, maxY, maxZ);
    }

    static AABB worldBounds(int chunkX, int minBuildY, int chunkZ,
                            double minX, double minY, double minZ, double maxX, double maxY, double maxZ) {
        double x = chunkX * 16.0;
        double z = chunkZ * 16.0;
        return new AABB(x + minX, minBuildY + minY, z + minZ, x + maxX, minBuildY + maxY, z + maxZ)
                .inflate(0.01);
    }

    record Geometry(MeshData[] layers, byte[][] light, @Nullable AABB bounds)
            implements AutoCloseable {
        @Override
        public void close() {
            for (MeshData layer : this.layers) {
                if (layer != null) layer.close();
            }
        }
    }
}
