package dimblend.client.bandrift;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.joml.Matrix4f;
import org.joml.Vector4f;
import org.junit.jupiter.api.Test;

class BandFarSkyRendererTest {
    private static final VolumetricRiftMath.Aperture PRIMARY =
            new VolumetricRiftMath.Aperture(0, 0, 1, 1);
    private static final VolumetricRiftMath.Aperture SECONDARY =
            new VolumetricRiftMath.Aperture(4, 6, 1, 0.5);

    @Test
    void projectsATightRectangleAroundThePrimaryAperture() {
        var bounds = BandFarSkyRenderer.projectBounds(forward(), shell(10, PRIMARY, VolumetricRiftMath.Aperture.NONE));
        assertEquals(-0.3451F, bounds.minX(), 1.0E-5F);
        assertEquals(0.3451F, bounds.maxX(), 1.0E-5F);
        assertEquals(-0.2301F, bounds.minY(), 1.0E-5F);
        assertEquals(0.2301F, bounds.maxY(), 1.0E-5F);
    }

    @Test
    void usesTheUnionOfBothOpenApertures() {
        var primary = BandFarSkyRenderer.projectBounds(forward(), shell(10, PRIMARY, VolumetricRiftMath.Aperture.NONE));
        var secondary = BandFarSkyRenderer.projectBounds(forward(), shell(10, VolumetricRiftMath.Aperture.NONE, SECONDARY));
        var both = BandFarSkyRenderer.projectBounds(forward(), shell(10, PRIMARY, SECONDARY));
        assertEquals(primary.minX(), both.minX());
        assertEquals(primary.minY(), both.minY());
        assertEquals(secondary.maxX(), both.maxX());
        assertEquals(secondary.maxY(), both.maxY());
    }

    @Test
    void fallsBackWhenACornerIsBehindTheEyeOrThePlaneIsTooClose() {
        var shell = shell(10, PRIMARY, VolumetricRiftMath.Aperture.NONE);
        assertEquals(BandFarSkyRenderer.NdcBounds.FULL,
                BandFarSkyRenderer.projectBounds(perspective().rotateY(0.1F), shell));
        assertEquals(BandFarSkyRenderer.NdcBounds.FULL,
                BandFarSkyRenderer.projectBounds(forward(), shell(0.04, PRIMARY, VolumetricRiftMath.Aperture.NONE)));
    }

    @Test
    void cameraBobKeepsTheShaderRayAtTheProjectedEdgeInBounds() {
        Matrix4f viewProj = forward().translate(0.1F, 0.33F, -0.25F);
        var bounds = BandFarSkyRenderer.projectBounds(viewProj, shell(10, PRIMARY, VolumetricRiftMath.Aperture.NONE));
        var viewPoint = new Vector4f(10, 2.29F, 0, 1);
        var clip = viewProj.transform(viewPoint, new Vector4f());
        var before = viewProj.transform(new Vector4f(0, 0, 0, 1));
        // Follow the ray through the corner to its intersection with the far clip plane.
        float extend = (before.w - before.z) / ((clip.z - before.z) - (clip.w - before.w));
        viewPoint.set(10 * extend, 2.29F * extend, 0, 1);
        viewProj.transform(viewPoint);
        assertTrue(viewPoint.y / viewPoint.w <= bounds.maxY());
        assertTrue(bounds.maxY() < 0.24F);
    }

    private static Matrix4f perspective() {
        return new Matrix4f().perspective((float) (Math.PI / 2.0), 1.0F, 0.05F, 256.0F);
    }

    private static Matrix4f forward() {
        return perspective().rotateY((float) (Math.PI / 2.0));
    }

    private static VolumetricRiftMath.Params shell(
            double plane, VolumetricRiftMath.Aperture primary, VolumetricRiftMath.Aperture secondary) {
        return VolumetricRiftMath.volume(10, plane, 0, 0, 0, primary, secondary, 2, 3, 0, 0, 0.45);
    }
}
