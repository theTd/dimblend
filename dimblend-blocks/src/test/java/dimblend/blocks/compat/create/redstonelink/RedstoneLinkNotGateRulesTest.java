package dimblend.blocks.compat.create.redstonelink;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Method;

import net.minecraft.core.Direction;
import org.junit.jupiter.api.Test;

/**
 * Pure logic self-check for the Create wireless redstone link mini-torch NOT gate:
 * truth table, three lamp states, the six-facing rotation parameters and the lamp box geometry
 * (mirrored to the opposite side of the antenna, sitting flush on the base surface, never clipping
 * the base/body, the antenna or the frequency-slot pedestals).
 */
class RedstoneLinkNotGateRulesTest {

    private static final float EPS = 1.0E-4F;

    // Create 6.0.10 model boxes in 1/16 block pixels (create:block/redstone_link/*).
    private static final float[] FLAT_BASE = {2, 0, 2, 14, 3, 14};
    private static final float[] FLAT_ANTENNA = {0, 1, 3, 3, 11, 6};
    private static final float[] VERTICAL_BODY = {3, -1, 1, 13, 3, 15};
    private static final float[] VERTICAL_ANTENNA = {3, 2, -5, 6, 5, 5};
    private static final float[][] PEDESTALS = {
            {6, 2.5F, 3.5F, 10, 3.5F, 7.5F},
            {6, 2.5F, 8.5F, 10, 3.5F, 12.5F}
    };

    @Test
    void truthTableIsPureLogicalNot() {
        assertEquals(15, RedstoneLinkNotGateRules.notGateSignal(0));
        for (int received = 1; received <= 15; received++) {
            assertEquals(0, RedstoneLinkNotGateRules.notGateSignal(received),
                    "received signal " + received + " must force output 0");
        }
        assertEquals(15, RedstoneLinkNotGateRules.notGateSignal(-3));
        assertEquals(0, RedstoneLinkNotGateRules.notGateSignal(16));
    }

    @Test
    void receiverIsAlwaysReportedAsSignalSource() {
        assertFalse(RedstoneLinkNotGateRules.isSignalSource(false));
        assertTrue(RedstoneLinkNotGateRules.isSignalSource(true));
    }

    @Test
    void lampHasThreeStatesKeyedByReceiverAndPowered() {
        assertEquals(RedstoneLinkNotGateRules.LampState.GRAY,
                RedstoneLinkNotGateRules.lampState(false, false));
        assertEquals(RedstoneLinkNotGateRules.LampState.GRAY,
                RedstoneLinkNotGateRules.lampState(false, true));
        assertEquals(RedstoneLinkNotGateRules.LampState.BRIGHT_RED,
                RedstoneLinkNotGateRules.lampState(true, false));
        assertEquals(RedstoneLinkNotGateRules.LampState.DARK_RED,
                RedstoneLinkNotGateRules.lampState(true, true));

        assertTrue(RedstoneLinkNotGateRules.LampState.BRIGHT_RED.fullBright());
        assertFalse(RedstoneLinkNotGateRules.LampState.GRAY.fullBright());
        assertFalse(RedstoneLinkNotGateRules.LampState.DARK_RED.fullBright());
    }

    @Test
    void threeStatesUseDistinctDedicatedTextures() {
        var paths = new java.util.HashSet<String>();
        for (RedstoneLinkNotGateRules.LampState state : RedstoneLinkNotGateRules.LampState.values()) {
            assertTrue(state.texturePath().startsWith("textures/block/redstone_link/"), state.name());
            assertTrue(state.texturePath().endsWith(".png"), state.name());
            assertTrue(paths.add(state.texturePath()), "duplicate texture path for " + state);
        }
        assertEquals(3, paths.size());
    }

    @Test
    void duckInterfaceExposesExactCarrierMethods() throws ReflectiveOperationException {
        Method has = MiniTorchCarrier.class.getMethod("dimblend$hasMiniTorch");
        assertEquals(boolean.class, has.getReturnType());
        Method set = MiniTorchCarrier.class.getMethod("dimblend$setMiniTorch", boolean.class);
        assertEquals(void.class, set.getReturnType());
        assertEquals(2, MiniTorchCarrier.class.getDeclaredMethods().length);
    }

    @Test
    void rotationParametersMatchCreateRedstoneLinkGenerator() {
        assertRotation(Direction.UP, 0, 180);
        assertRotation(Direction.DOWN, 180, 180);
        assertRotation(Direction.SOUTH, 270, 0);
        assertRotation(Direction.WEST, 270, 90);
        assertRotation(Direction.NORTH, 270, 180);
        assertRotation(Direction.EAST, 270, 270);
    }

    @Test
    void modelBoxMirrorsAntennaAndSitsOnBaseSurface() {
        for (Direction facing : Direction.values()) {
            var g = RedstoneLinkNotGateRules.lampGeometry(facing);
            boolean vertical = facing.getAxis().isHorizontal();
            float[] base = vertical ? VERTICAL_BODY : FLAT_BASE;
            float[] antenna = vertical ? VERTICAL_ANTENNA : FLAT_ANTENNA;

            // x -> 16 - x mirror of the Create antenna bounding box.
            assertEquals(16.0F - antenna[3], g.minX(), EPS, facing + " mirrored minX");
            assertEquals(16.0F - antenna[0], g.maxX(), EPS, facing + " mirrored maxX");
            // Flush on the base top plane (model y = 3), 2 pixels proud of it.
            assertEquals(RedstoneLinkNotGateRules.BASE_SURFACE_Y, g.minY(), EPS, facing + " base contact");
            assertEquals(RedstoneLinkNotGateRules.BASE_SURFACE_Y + 2.0F, g.maxY(), EPS, facing + " height");
            // No volume overlap with the base/body, the antenna or the frequency-slot pedestals.
            assertFalse(overlaps(g, base), facing + " lamp clips the base");
            assertFalse(overlaps(g, antenna), facing + " lamp clips the antenna");
            for (float[] pedestal : PEDESTALS) {
                assertFalse(overlaps(g, pedestal), facing + " lamp covers a frequency slot");
            }
            // Lamp footprint actually touches the base top face.
            if (vertical) {
                assertTrue(g.minX() >= base[0] && g.maxX() <= base[3], facing + " must stay on the face X range");
                assertTrue(g.minZ() >= base[2] && g.maxZ() <= base[5], facing + " must stay on the face Z range");
            } else {
                assertTrue(overlapOnAxis(g.minX(), g.maxX(), base[0], base[3]) > 0.0F, facing + " X contact");
                assertTrue(overlapOnAxis(g.minZ(), g.maxZ(), base[2], base[5]) > 0.0F, facing + " Z contact");
            }
        }
    }

    @Test
    void rotatedBoxSitsOnOutwardFaceAndProtrudesAlongFacing() {
        for (Direction facing : Direction.values()) {
            var g = RedstoneLinkNotGateRules.lampGeometry(facing);
            boolean vertical = facing.getAxis().isHorizontal();
            float[] lamp = rotateBox(modelBox(g), g.xRot(), g.yRot());
            float[] base = rotateBox(vertical ? VERTICAL_BODY : FLAT_BASE, g.xRot(), g.yRot());
            float[] antenna = rotateBox(vertical ? VERTICAL_ANTENNA : FLAT_ANTENNA, g.xRot(), g.yRot());

            // Contact plane equals the base's outward face; the lamp protrudes 2 px along FACING.
            switch (facing) {
                case UP -> {
                    assertEquals(base[4], lamp[1], EPS, "UP contact");
                    assertEquals(base[4] + 2.0F, lamp[4], EPS, "UP protrusion");
                    assertTrue(overlapOnAxis(lamp[0], lamp[3], base[0], base[3]) > 0.0F);
                    assertTrue(overlapOnAxis(lamp[2], lamp[5], base[2], base[5]) > 0.0F);
                }
                case DOWN -> {
                    assertEquals(base[1], lamp[4], EPS, "DOWN contact");
                    assertEquals(base[1] - 2.0F, lamp[1], EPS, "DOWN protrusion");
                    assertTrue(overlapOnAxis(lamp[0], lamp[3], base[0], base[3]) > 0.0F);
                    assertTrue(overlapOnAxis(lamp[2], lamp[5], base[2], base[5]) > 0.0F);
                }
                case SOUTH -> {
                    assertEquals(base[5], lamp[2], EPS, "SOUTH contact");
                    assertEquals(base[5] + 2.0F, lamp[5], EPS, "SOUTH protrusion");
                    assertInsideOnFace(lamp, base, facing);
                }
                case NORTH -> {
                    assertEquals(base[2], lamp[5], EPS, "NORTH contact");
                    assertEquals(base[2] - 2.0F, lamp[2], EPS, "NORTH protrusion");
                    assertInsideOnFace(lamp, base, facing);
                }
                case WEST -> {
                    assertEquals(base[0], lamp[3], EPS, "WEST contact");
                    assertEquals(base[0] - 2.0F, lamp[0], EPS, "WEST protrusion");
                    assertInsideOnFace(lamp, base, facing);
                }
                case EAST -> {
                    assertEquals(base[3], lamp[0], EPS, "EAST contact");
                    assertEquals(base[3] + 2.0F, lamp[3], EPS, "EAST protrusion");
                    assertInsideOnFace(lamp, base, facing);
                }
                default -> throw new IllegalStateException(String.valueOf(facing));
            }
            assertFalse(overlap(lamp, antenna), facing + " rotated lamp clips antenna");
            assertFalse(overlap(lamp, base), facing + " rotated lamp clips base");
        }
    }

    private static void assertRotation(Direction facing, int xRot, int yRot) {
        var g = RedstoneLinkNotGateRules.lampGeometry(facing);
        assertEquals(xRot, g.xRot(), facing + " xRot");
        assertEquals(yRot, g.yRot(), facing + " yRot");
    }

    private static void assertInsideOnFace(float[] lamp, float[] base, Direction facing) {
        // For wall mounts the footprint lies fully on the body's outward face rectangle.
        int a0;
        int a1;
        if (facing.getAxis() == Direction.Axis.Z) {
            a0 = 0;
            a1 = 3;
        } else {
            a0 = 2;
            a1 = 5;
        }
        assertTrue(lamp[a0] >= base[a0] - EPS && lamp[a1] <= base[a1] + EPS,
                facing + " lamp must stay inside the body face");
    }

    private static float[] modelBox(RedstoneLinkNotGateRules.LampGeometry g) {
        return new float[] {g.minX(), g.minY(), g.minZ(), g.maxX(), g.maxY(), g.maxZ()};
    }

    private static boolean overlaps(RedstoneLinkNotGateRules.LampGeometry g, float[] box) {
        return overlapOnAxis(g.minX(), g.maxX(), box[0], box[3]) > 0.0F
                && overlapOnAxis(g.minY(), g.maxY(), box[1], box[4]) > 0.0F
                && overlapOnAxis(g.minZ(), g.maxZ(), box[2], box[5]) > 0.0F;
    }

    private static boolean overlap(float[] a, float[] b) {
        return overlapOnAxis(a[0], a[3], b[0], b[3]) > 0.0F
                && overlapOnAxis(a[1], a[4], b[1], b[4]) > 0.0F
                && overlapOnAxis(a[2], a[5], b[2], b[5]) > 0.0F;
    }

    private static float overlapOnAxis(float minA, float maxA, float minB, float maxB) {
        return Math.min(maxA, maxB) - Math.max(minA, minB);
    }

    /** Rotates all 8 corners around the block center (8,8,8) with the BlockModelRotation X-then-Y order. */
    private static float[] rotateBox(float[] box, int xRot, int yRot) {
        float[] out = {Float.MAX_VALUE, Float.MAX_VALUE, Float.MAX_VALUE,
                -Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE};
        for (int corner = 0; corner < 8; corner++) {
            float x = (corner & 1) == 0 ? box[0] : box[3];
            float y = (corner & 2) == 0 ? box[1] : box[4];
            float z = (corner & 4) == 0 ? box[2] : box[5];
            float[] p = rotatePoint(x, y, z, xRot, yRot);
            for (int i = 0; i < 3; i++) {
                out[i] = Math.min(out[i], p[i]);
                out[i + 3] = Math.max(out[i + 3], p[i]);
            }
        }
        return out;
    }

    private static float[] rotatePoint(float x, float y, float z, int xRot, int yRot) {
        float dx = x - 8.0F;
        float dy = y - 8.0F;
        float dz = z - 8.0F;
        double rx = Math.toRadians(-xRot);
        double ry = Math.toRadians(-yRot);
        float x1 = dx;
        float y1 = (float) (dy * Math.cos(rx) - dz * Math.sin(rx));
        float z1 = (float) (dy * Math.sin(rx) + dz * Math.cos(rx));
        float x2 = (float) (x1 * Math.cos(ry) + z1 * Math.sin(ry));
        float y2 = y1;
        float z2 = (float) (-x1 * Math.sin(ry) + z1 * Math.cos(ry));
        return new float[] {x2 + 8.0F, y2 + 8.0F, z2 + 8.0F};
    }
}
