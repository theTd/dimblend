package dimblend.experience.client.cdg;

import com.jesz.createdieselgenerators.content.tools.lighter.LighterState;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class LighterDynamicLightTest {
    @Test
    void onlyAnIgnitedLighterEmitsTorchLight() {
        assertEquals(14, LighterDynamicLight.luminance(LighterState.OPEN_IGNITED));
        assertEquals(0, LighterDynamicLight.luminance(LighterState.OPEN));
        assertEquals(0, LighterDynamicLight.luminance(LighterState.CLOSED));
        assertEquals(0, LighterDynamicLight.luminance(null));
    }
}
