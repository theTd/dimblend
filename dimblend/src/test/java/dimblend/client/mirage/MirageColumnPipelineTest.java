package dimblend.client.mirage;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.mojang.blaze3d.vertex.VertexConsumer;
import dimblend.mirage.MirageChunkKey;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.AABB;
import org.joml.Matrix4f;
import org.junit.jupiter.api.Test;

class MirageColumnPipelineTest {
    @Test
    void frustumSkipsColumnsWithoutChangingFeatherDepthOrCertification() {
        byte side = MirageChunkKey.WEST_BAND_INTO_EAST;
        var window = MirageDisplayWindow.select(null, 0, side, 0, 6, 4, 0, false, false, (x, z) -> true);
        record Column(int x, int z, AABB box) {}
        var ahead = new Column(0, -2, new AABB(0, 0, -32, 16, 16, -16));
        var behind = new Column(1, 2, new AABB(16, 0, 32, 32, 16, 48));
        var offScreen = new Column(4, -2, new AABB(64, 0, -32, 80, 16, -16));
        var columns = List.of(ahead, behind, offScreen);
        var keys = columns.stream().map(column -> ChunkPos.asLong(column.x(), column.z())).toList();
        var projection = new Matrix4f().perspective((float) Math.toRadians(60), 1.0F, 0.1F, 300.0F);
        var frustum = new Frustum(new Matrix4f(), projection);
        frustum.prepare(8, 8, 0);
        assertEquals(List.of(ahead), MirageDrawCandidates.collect(
                columns, window, Column::z, Column::box, frustum::isVisible));
        var reversed = new Frustum(new Matrix4f().rotateY((float) Math.PI), projection);
        reversed.prepare(8, 8, 0);
        assertEquals(List.of(behind), MirageDrawCandidates.collect(
                columns, window, Column::z, Column::box, reversed::isVisible));
        assertEquals(80.0F, ClientMirageManager.windowDepthBlocks(0, side, window, keys));
        assertSame(window, MirageDisplayWindow.select(window, 0, side, 0, 6, 4, 0, false, false,
                (x, z) -> { throw new AssertionError("certified window was recomputed"); }));
    }

    @Test
    void onlyFaceNeighborsInvalidateAndMultipleArrivalsCoalesce() {
        long[] neighbors = ClientMirageManager.orthogonalNeighbors(-4, 9);
        assertEquals(Set.of(ChunkPos.asLong(-5, 9), ChunkPos.asLong(-3, 9),
                ChunkPos.asLong(-4, 8), ChunkPos.asLong(-4, 10)),
                new HashSet<>(Arrays.stream(neighbors).boxed().toList()));
        assertEquals(4, neighbors.length);

        var revision = new MirageBakeQueue.Revision();
        assertTrue(revision.canStart(0));
        long first = revision.start();
        revision.invalidate(1);
        revision.invalidate(1);
        assertFalse(revision.pending());
        assertFalse(revision.finish(first));
        long next = revision.start();
        assertEquals(first + 2, next);
        assertTrue(revision.finish(next));
        revision.installed(next);
        assertFalse(revision.pending());

        revision.invalidate(4);
        revision.invalidate(5);
        assertFalse(revision.canStart(6));
        assertTrue(revision.canStart(7));
        long rebuilt = revision.start();
        assertEquals(next + 2, rebuilt);
        assertTrue(revision.finish(rebuilt));
        revision.installed(rebuilt);
        assertFalse(revision.pending());
    }

    @Test
    void fluidSectionOffsetAndConservativeWorldBoundsWorkBelowYZero() {
        class Capture implements VertexConsumer {
            float x, y, z;

            @Override
            public VertexConsumer addVertex(float x, float y, float z) {
                this.x = x;
                this.y = y;
                this.z = z;
                return this;
            }

            @Override public VertexConsumer setColor(int r, int g, int b, int a) { return this; }
            @Override public VertexConsumer setUv(float u, float v) { return this; }
            @Override public VertexConsumer setUv1(int u, int v) { return this; }
            @Override public VertexConsumer setUv2(int u, int v) { return this; }
            @Override public VertexConsumer setNormal(float x, float y, float z) { return this; }
        }
        var capture = new Capture();
        var fluid = new YOffsetVertexConsumer();
        fluid.reset(capture, MirageSectionBaker.sectionOffsetY(2));
        assertSame(fluid, fluid.addVertex(2.0F, 0.75F, 5.0F).setUv(0.5F, 0.5F));
        assertEquals(2.0F, capture.x);
        assertEquals(32.75F, capture.y);
        assertEquals(5.0F, capture.z);

        double shift = ClientMirageManager.xOffset(MirageChunkKey.EAST_BAND_INTO_WEST);
        AABB box = MirageSectionBaker.worldBounds(-1, -64, 3, -0.25, 32, 0, 16, 48, 16)
                .move(shift, 0, 0);
        assertEquals(-16.25 + shift - 0.01, box.minX, 0.0001);
        assertEquals(-32.01, box.minY, 0.0001);
        assertEquals(-15.99, box.maxY, 0.0001);
        assertEquals(47.99, box.minZ, 0.0001);
    }

    @Test
    void zEvictionProtectsRequestAndHandoffWindowHalosAndLimitsDisposal() {
        var handoff = new MirageDisplayWindow(-24, -16);
        assertTrue(ClientMirageManager.keepColumnZ(0, 13, 13, 20, 5, handoff));
        assertTrue(ClientMirageManager.keepColumnZ(0, 26, 13, 20, 5, handoff));
        assertTrue(ClientMirageManager.keepColumnZ(0, -25, 13, 20, 5, handoff));
        assertTrue(ClientMirageManager.keepColumnZ(0, -15, 13, 20, 5, handoff));
        assertFalse(ClientMirageManager.keepColumnZ(0, 27, 13, 20, 5, handoff));
        assertFalse(ClientMirageManager.keepColumnZ(0, -26, 13, 20, 5, handoff));

        var closed = new ArrayList<Integer>();
        var disposal = new MirageDisposalQueue<Integer>(closed::add);
        for (int i = 0; i < 18; i++) disposal.add(i);
        disposal.drain(16);
        assertEquals(16, closed.size());
        disposal.drain(Integer.MAX_VALUE);
        assertEquals(List.of(16, 17), closed.subList(16, 18));
    }

    @Test
    void resetDiscardsBothQueuedAndLateOldGenerationResultsExactlyOnce() {
        var freed = new ArrayList<String>();
        var bakeInbox = new MirageResultInbox<String>(freed::add);
        var decodeInbox = new MirageResultInbox<String>(ignored -> {});
        long oldBake = bakeInbox.generation();
        long oldDecode = decodeInbox.generation();
        bakeInbox.publish(oldBake, "queued geometry");
        decodeInbox.publish(oldDecode, "queued payload");
        bakeInbox.reset();
        decodeInbox.reset();
        bakeInbox.publish(oldBake, "late geometry");
        decodeInbox.publish(oldDecode, "late payload");
        assertEquals(List.of("queued geometry", "late geometry"), freed);
        assertNull(bakeInbox.poll());
        assertNull(decodeInbox.poll());

        bakeInbox.publish(bakeInbox.generation(), "current geometry");
        bakeInbox.removeIf(result -> result.equals("current geometry"), freed::add);
        bakeInbox.reset();
        assertEquals(List.of("queued geometry", "late geometry", "current geometry"), freed);
        decodeInbox.publish(decodeInbox.generation(), "current payload");
        assertEquals("current payload", decodeInbox.poll());
    }
}
