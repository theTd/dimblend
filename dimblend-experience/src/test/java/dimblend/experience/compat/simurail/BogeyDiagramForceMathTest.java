package dimblend.experience.compat.simurail;

import static dimblend.experience.compat.simurail.BogeyDiagramForceMath.*;
import static org.junit.jupiter.api.Assertions.*;

import dev.ryanhcode.sable.companion.math.Pose3d;
import java.io.IOException;
import java.util.Set;
import org.joml.Vector3d;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;

class BogeyDiagramForceMathTest {
    @Test
    void separatesDriveAndOpposingBrakeUsingTheClampedNet() {
        assertEquals(new Impulses(2, 0), split(40, .05, 2, 3, MODE));
        assertEquals(new Impulses(0, -2), split(0, .05, -2, 3, MODE));
        assertEquals(new Impulses(0, 2), split(0, .05, 2, -3, MODE));
        assertEquals(new Impulses(2, -.25), split(40, .05, 1.75, 3, MODE));
        assertEquals(new Impulses(2, -2), split(40, .05, 0, 3, MODE));
    }

    @Test
    void reverseDriveStaysDriveUnlessGroupingByWork() {
        assertEquals(new Impulses(-2, -.25), split(-40, .05, -2.25, 3, MODE));
        assertEquals(new Impulses(0, -2.25), split(-40, .05, -2.25, 3, Mode.BY_EFFECT));
        assertEquals(new Impulses(-2, .25), split(-40, .05, -1.75, -3, Mode.BY_EFFECT));
    }

    @Test
    void worldXIsProjectedBeforeReturningToRotatedPlotSpace() {
        var pose = new Pose3d();
        pose.position().set(44, 21, 70);
        pose.orientation().rotationY(Math.PI / 2);
        for (double sign : new double[]{-1, 1}) {
            Vector3d d = pose.transformNormalInverse(new Vector3d(sign, 0, 0));
            Vector3d result = project(4, sign, pose);
            assertTrue(d.mul(4).equals(result, 1e-12));
            assertEquals(0, result.x, 1e-12);
            assertTrue(pose.transformNormal(result).equals(new Vector3d(4 * sign, 0, 0), 1e-12));
        }
        assertTrue(pose.transformNormal(project(-4, .6, pose)).equals(new Vector3d(-2.4, 0, 0), 1e-12));
        assertFalse(visible(project(4, 0, pose)));
        assertFalse(visible(new Vector3d(.001, 0, 0)));
        assertTrue(visible(new Vector3d(0, 0, -.00101)));
    }

    @Test
    void eachWrapperCallsOriginalOnceAndOnlyRecordsDiagramPoints() throws IOException {
        var node = new ClassNode();
        try (var input = getClass().getResourceAsStream(
                "/dimblend/experience/mixin/compat/simurail/PhysicsBogeyAxleDiagramMixin.class")) {
            assertNotNull(input);
            new ClassReader(input).accept(node, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        }
        int wrappers = 0;
        int records = 0;
        for (var method : node.methods) {
            int originals = 0;
            for (var insn : method.instructions) {
                if (!(insn instanceof MethodInsnNode call)) continue;
                assertFalse(Set.of("applyImpulseAtPoint", "applyAndRecordPointForce", "getForceTotal",
                        "applyLinearAndAngularImpulse", "fma").contains(call.name), call.name);
                if (call.name.equals("recordPointForce")) records++;
                if (call.name.equals("call")) originals++;
            }
            if (method.name.equals("dimblend$recordTrack") || method.name.equals("dimblend$recordGround")) {
                assertEquals(1, originals);
                wrappers++;
            }
        }
        assertEquals(2, wrappers);
        assertEquals(2, records);
    }
}
