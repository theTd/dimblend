package dimblend.experience.compat.cdg;

public interface PumpjackHoleAccess {
    boolean dimblend$isAnchored();

    /** Called by the head movement behavior when the attached crank advances. */
    void dimblend$sipFracturingWater();
}
