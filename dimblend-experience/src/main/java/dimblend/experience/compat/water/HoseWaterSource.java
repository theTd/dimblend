package dimblend.experience.compat.water;

/** Marks the remainder of a world pickup while it is still being delivered by the hose. */
public interface HoseWaterSource {

    boolean dimblend$hasWorldWaterRemainder();

    void dimblend$setWorldWaterRemainder(boolean fromWorld);
}
