package dimblend.client.bandrift;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class BandLightTextureTest {
    @Test
    void othersideUsesNetherFallbackWithoutChangingOtherLanes() {
        assertEquals(BandLightTexture.profile("nether"), BandLightTexture.profile("deeperdarker"));
        assertEquals(new BandLightTexture.Profile(0.10F, false, 0.08F), BandLightTexture.profile("nether"));
        assertEquals(new BandLightTexture.Profile(0.10F, false, 0.12F), BandLightTexture.profile("underground"));
        assertEquals(new BandLightTexture.Profile(0, true, 0), BandLightTexture.profile("end"));
    }
}
