package dimblend.experience.client.cdg;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import dev.ryanhcode.sable.Sable;
import dimblend.experience.client.cdg.OilScannerChunkBorderMath.Edge;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import java.util.OptionalDouble;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderStateShard;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;

public final class OilScannerChunkBorderRenderer {
    private static final ResourceLocation OIL_SCANNER =
            ResourceLocation.fromNamespaceAndPath("createdieselgenerators", "oil_scanner");
    private static final double TOP_OFFSET = 0.02;
    private static final double CORNER_TICK_HEIGHT = 0.55;
    private static final int RESAMPLE_TICKS = 4;
    // Leave the stage's framebuffer bound. Fabulous has already copied opaque depth into the particles target.
    private static final RenderType SEAM_LINES = RenderType.create("dimblend_oil_scanner_seam",
            DefaultVertexFormat.POSITION_COLOR_NORMAL, VertexFormat.Mode.LINES, 1536,
            RenderType.CompositeState.builder()
                    .setShaderState(RenderStateShard.RENDERTYPE_LINES_SHADER)
                    .setLineState(new RenderStateShard.LineStateShard(OptionalDouble.of(2.0)))
                    .setTransparencyState(RenderStateShard.TRANSLUCENT_TRANSPARENCY)
                    .setDepthTestState(RenderStateShard.LEQUAL_DEPTH_TEST)
                    .setCullState(RenderStateShard.NO_CULL)
                    .createCompositeState(false));

    private static CachedSeams cached;

    public static void onRenderLevelStage(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_PARTICLES) {
            return;
        }
        Minecraft minecraft = Minecraft.getInstance();
        LocalPlayer player = minecraft.player;
        ClientLevel level = minecraft.level;
        Camera camera = event.getCamera();
        if (player == null || level == null || event.getLevelRenderer() != minecraft.levelRenderer
                || minecraft.getDebugOverlay().showDebugScreen()
                || !(isScanner(player.getMainHandItem()) || isScanner(player.getOffhandItem()))
                || (ModList.get().isLoaded("sable") && SableCheck.insideSubLevel(level, player, camera))) {
            cached = null;
            return;
        }

        ChunkPos center = player.chunkPosition();
        int feetY = Mth.floor(player.getY());
        long time = level.getGameTime();
        if (cached == null || cached.level().get() != level || !center.equals(cached.center()) || feetY != cached.feetY()
                || time < cached.time() || time - cached.time() >= RESAMPLE_TICKS) {
            cached = new CachedSeams(new WeakReference<>(level), center, feetY, time, sampleSeams(level, center, feetY));
        }

        MultiBufferSource.BufferSource buffers = minecraft.renderBuffers().bufferSource();
        VertexConsumer vertices = buffers.getBuffer(SEAM_LINES);
        PoseStack.Pose pose = event.getPoseStack().last();
        Vec3 cameraPos = camera.getPosition();
        for (Line line : cached.lines()) {
            line.draw(vertices, pose, cameraPos);
        }
        buffers.endBatch(SEAM_LINES);
    }

    private static boolean isScanner(ItemStack stack) {
        return OIL_SCANNER.equals(BuiltInRegistries.ITEM.getKey(stack.getItem()));
    }

    private static List<Line> sampleSeams(ClientLevel level, ChunkPos center, int feetY) {
        List<Line> lines = new ArrayList<>();
        double lastY = Double.NaN;
        Edge previous = null;
        BlockPos.MutableBlockPos sample = new BlockPos.MutableBlockPos();
        for (Edge edge : OilScannerChunkBorderMath.edges(center.x, center.z)) {
            if (previous == null || previous.alongX() != edge.alongX()
                    || previous.xAt(OilScannerChunkBorderMath.CHUNK_SIZE) != edge.x()
                    || previous.zAt(OilScannerChunkBorderMath.CHUNK_SIZE) != edge.z()) {
                lastY = Double.NaN;
            }
            boolean lastCurrent = previous != null && previous.current();
            for (int step = 0; step < OilScannerChunkBorderMath.CHUNK_SIZE; step++) {
                int x = edge.xAt(step);
                int z = edge.zAt(step);
                int otherX = edge.alongX() ? x : x - 1;
                int otherZ = edge.alongX() ? z - 1 : z;
                double first = sampleColumn(level, sample, x, z, feetY);
                double second = sampleColumn(level, sample, otherX, otherZ, feetY);
                double surface = OilScannerChunkBorderMath.closerSurface(feetY, first, second);
                if (Double.isNaN(surface)) {
                    surface = OilScannerChunkBorderMath.closerSurface(feetY,
                            columnFallback(level, x, z, feetY), columnFallback(level, otherX, otherZ, feetY));
                }
                double y = surface + TOP_OFFSET;
                if (!Double.isNaN(y)) {
                    int endX = edge.xAt(step + 1);
                    int endZ = edge.zAt(step + 1);
                    lines.add(new Line(x, y, z, endX, y, endZ, edge.current()));
                    if (OilScannerChunkBorderMath.needsRiser(lastY, y)) {
                        lines.add(new Line(x, lastY, z, x, y, z, edge.current() || lastCurrent));
                    }
                    if (edge.current() && edge.alongX() && step == 0) {
                        lines.add(new Line(x, y, z, x, y + CORNER_TICK_HEIGHT, z, true));
                    }
                    if (edge.current() && edge.alongX() && step == OilScannerChunkBorderMath.CHUNK_SIZE - 1) {
                        lines.add(new Line(endX, y, endZ, endX, y + CORNER_TICK_HEIGHT, endZ, true));
                    }
                }
                lastY = y;
                lastCurrent = edge.current();
            }
            previous = edge;
        }
        return lines;
    }

    private static double sampleColumn(ClientLevel level, BlockPos.MutableBlockPos pos, int x, int z, int feetY) {
        if (!level.getChunkSource().hasChunk(x >> 4, z >> 4)) {
            return Double.NaN;
        }
        return OilScannerChunkBorderMath.nearestSurface(feetY, level.getMinBuildHeight(),
                level.getMaxBuildHeight() - 1, y -> exposedTop(level, pos, x, y, z), Double.NaN);
    }

    private static double columnFallback(ClientLevel level, int x, int z, int feetY) {
        if (!level.getChunkSource().hasChunk(x >> 4, z >> 4)) {
            return Double.NaN;
        }
        int surface = level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z);
        return surface > level.getMinBuildHeight() && surface <= feetY
                ? surface : Mth.clamp(feetY, level.getMinBuildHeight(), level.getMaxBuildHeight());
    }

    private static double exposedTop(ClientLevel level, BlockPos.MutableBlockPos pos, int x, int y, int z) {
        pos.set(x, y, z);
        BlockState state = level.getBlockState(pos);
        FluidState fluid = state.getFluidState();
        VoxelShape shape = state.getCollisionShape(level, pos);
        if (shape.isEmpty() && fluid.isEmpty()) {
            return Double.NaN;
        }
        double solidTop = shape.isEmpty() ? 0.0 : shape.max(Direction.Axis.Y);
        double top = Math.max(solidTop, fluid.isEmpty() ? 0.0 : fluid.getHeight(level, pos));
        pos.setY(y + 1);
        BlockState above = level.getBlockState(pos);
        return above.getCollisionShape(level, pos).isEmpty() && above.getFluidState().isEmpty()
                ? y + top : Double.NaN;
    }

    private record CachedSeams(WeakReference<ClientLevel> level, ChunkPos center, int feetY, long time, List<Line> lines) {
    }

    private record Line(int x1, double y1, int z1, int x2, double y2, int z2, boolean current) {
        void draw(VertexConsumer vertices, PoseStack.Pose pose, Vec3 camera) {
            float length = (float) Math.sqrt(Mth.lengthSquared(x2 - x1, y2 - y1, z2 - z1));
            float nx = (x2 - x1) / length;
            float ny = (float) (y2 - y1) / length;
            float nz = (z2 - z1) / length;
            vertex(vertices, pose, camera, x1, y1, z1, nx, ny, nz);
            vertex(vertices, pose, camera, x2, y2, z2, nx, ny, nz);
        }

        private void vertex(VertexConsumer vertices, PoseStack.Pose pose, Vec3 camera, int x, double y, int z,
                float nx, float ny, float nz) {
            vertices.addVertex(pose, (float) (x - camera.x), (float) (y - camera.y), (float) (z - camera.z))
                    .setColor(1.0F, current ? 0.84F : 0.78F, current ? 0.31F : 0.25F, current ? 0.92F : 0.42F)
                    .setNormal(pose, nx, ny, nz);
        }
    }

    private static final class SableCheck {
        static boolean insideSubLevel(ClientLevel level, LocalPlayer player, Camera camera) {
            Entity cameraEntity = camera.getEntity();
            return Sable.HELPER.getTrackingOrVehicleSubLevel(player) != null
                    || Sable.HELPER.getContaining(player) != null
                    || (cameraEntity != null && cameraEntity != player
                            && (Sable.HELPER.getTrackingOrVehicleSubLevel(cameraEntity) != null
                                    || Sable.HELPER.getContaining(cameraEntity) != null))
                    || Sable.HELPER.getContaining(level, camera.getPosition()) != null;
        }
    }

    private OilScannerChunkBorderRenderer() {
    }
}
