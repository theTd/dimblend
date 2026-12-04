package dimblend.spyglass.client;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import net.neoforged.fml.common.EventBusSubscriber;
import org.junit.jupiter.api.Test;

/**
 * The reveal rule, independent of fog.
 *
 * <p>The ring is drawn on a fixed {@code [64, 1024]} band; the only thing that can switch it off is
 * the player's own sight. This used to be read from the terrain fog pass, which made the feature
 * vanish whenever that pass did not run, reported a non-terrain mode or a negative near plane —
 * facts about rendering, not about what the player can see. What remains is the effect check, so
 * that is what is pinned here.
 */
class SpyglassRevealStateTest {

    /**
     * NeoForge's {@code AutomaticEventSubscriber} registers every class carrying
     * {@link EventBusSubscriber}, and on {@code Dist.CLIENT} it throws
     * {@code IllegalArgumentException} ("has no @SubscribeEvent methods, but register was called
     * anyway") when the class has nothing to listen to. That is a fatal Mod Construction error in a
     * real client, so the absence of the annotation is part of the contract, not a style choice.
     */
    @Test
    void isNotRegisteredAsAnEventSubscriber() {
        assertFalse(
                SpyglassRevealState.class.isAnnotationPresent(EventBusSubscriber.class),
                "SpyglassRevealState has no @SubscribeEvent method; carrying @EventBusSubscriber on"
                        + " Dist.CLIENT makes NeoForge abort mod construction");
    }

    @Test
    void neitherBlindingEffectLeavesTheRingOn() {
        assertFalse(SpyglassRevealState.blockedByEffect(false, false));
    }

    @Test
    void blindnessBlocksTheRing() {
        assertTrue(SpyglassRevealState.blockedByEffect(true, false));
    }

    @Test
    void darknessBlocksTheRing() {
        assertTrue(SpyglassRevealState.blockedByEffect(false, true));
    }

    @Test
    void bothEffectsBlockTheRing() {
        assertTrue(SpyglassRevealState.blockedByEffect(true, true));
    }
}
