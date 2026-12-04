package dimblend.spyglass.client;

import dimblend.spyglass.structure.SpyglassDistance;
import javax.annotation.Nullable;
import net.minecraft.client.Minecraft;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;

/**
 * Whether the spyglass ring may be drawn at all, evaluated from the <b>current</b> frame.
 *
 * <p>The ring is a fixed 64–1024 block band ({@link SpyglassDistance}); nothing here depends on the
 * terrain fog. That is deliberate: the feature used to mirror {@code FogRenderer}'s terrain planes
 * and therefore disappear whenever the fog pass reported a non-terrain mode, a negative near plane,
 * or simply did not fire for a frame — an invisible dependence on a rendering detail that has
 * nothing to do with what the spyglass shows.
 *
 * <p>What still blocks the ring is the player's own sight: vanilla shortens the fog to five blocks
 * under blindness and darkness, so a spyglass that drew marks at six hundred blocks would be lying
 * about what the player can perceive. Both effects are read from the camera entity, which is the
 * entity the player is actually looking through (their own body, or the mob they spectate).
 *
 * <p>No event listener, no cached state: {@link #isEnabled()} is a pure read of
 * {@link Minecraft#getCameraEntity()} for the frame being drawn, so a missing fog event or a
 * non-normal fog can never leave the value stale.
 *
 * <p>Deliberately <b>not</b> an {@code @EventBusSubscriber}: this class has no
 * {@code @SubscribeEvent} method, and NeoForge's {@code AutomaticEventSubscriber} throws
 * {@code IllegalArgumentException} at mod construction for exactly that shape on
 * {@code Dist.CLIENT} — a crash the feature does not earn by having nothing to listen to.
 */
public final class SpyglassRevealState {

    /** True when the ring should be drawn for the frame being rendered. */
    static boolean isEnabled() {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null) {
            return false;
        }
        Entity eye = minecraft.getCameraEntity();
        if (eye == null) {
            eye = minecraft.player;
        }
        return isEligible(eye);
    }

    /**
     * Pure eligibility rule: an eye entity exists and neither blinding effect is on it.
     *
     * <p>{@code null} means there is no eye to judge (no level, no player): nothing is shown.
     */
    static boolean isEligible(@Nullable Entity eye) {
        if (eye == null) {
            return false;
        }
        return !blockedByEffect(hasBlindness(eye), hasDarkness(eye));
    }

    /** Pure rule, exposed so the effect matrix is pinned by a test instead of by a live client. */
    static boolean blockedByEffect(boolean blindness, boolean darkness) {
        return blindness || darkness;
    }

    private static boolean hasBlindness(Entity eye) {
        return eye instanceof LivingEntity living && living.hasEffect(MobEffects.BLINDNESS);
    }

    private static boolean hasDarkness(Entity eye) {
        return eye instanceof LivingEntity living && living.hasEffect(MobEffects.DARKNESS);
    }

    private SpyglassRevealState() {
    }
}
