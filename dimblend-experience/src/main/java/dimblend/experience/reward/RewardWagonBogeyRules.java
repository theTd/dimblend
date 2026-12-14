package dimblend.experience.reward;

/**
 * How hard a reward wagon's physical bogey drives.
 *
 * <p><b>Why this is its own class.</b> The table is a fact about the requirement, not about a
 * level, and {@link RewardWagonBlocks} cannot be loaded in a unit test: it names SimuRail and
 * Copycats types, both of which are {@code compileOnly} and therefore absent from the test
 * classpath (the same split as {@code SimurailSurvivalBogeyRules}). Keeping the numbers here lets
 * the test assert them without a game.
 *
 * <p><b>What the number means.</b> {@code PhysicsBogeyBlockEntity#calculateStressApplied()} in
 * {@code BRAKING} — the mode these wagons use — returns {@code 1.0F * options.stress}, so the
 * stress <i>is</i> the drive strength. The requirement asks for 32 on every wagon and 48 on the
 * aether wagon ("物理转向架 驱动强度增加到 48"), which is the one wagon whose motor pushes a train
 * rather than being pushed by one.
 *
 * <p><b>48 needs help to survive.</b> SimuRail clamps {@code PhysicsBogeyOptions.stress} to 0..32
 * in {@code setStress(float)} and again in {@code read(CompoundTag)}, the second one on every
 * sub-level reload. Both are raised to 0..48 by {@code PhysicsBogeyOptionsStressCapMixin} through
 * {@code SimurailSurvivalBogeyRules.MAX_STRESS}. Without it a 48 would quietly become 32 the first
 * time the wagon's chunk unloaded.
 */
public final class RewardWagonBogeyRules {
    /** The stress every other wagon's bogey carries: the player pushes it, it does not drive. */
    public static final float BOGEY_STRESS = 32.0F;

    /** The aether wagon's drive strength. */
    public static final float MOTOR_BOGEY_STRESS = 48.0F;

    /**
     * The stress one wagon's content calls for.
     *
     * <p>Only the aether wagon ({@link RewardWagonContent#MOTOR_WAGON}) drives itself; every other
     * content — ore, the twilight chest, the sound trap, and the unused {@code NONE} — keeps the
     * requirement's 32.
     */
    public static float stressFor(RewardWagonContent content) {
        return content == RewardWagonContent.MOTOR_WAGON ? MOTOR_BOGEY_STRESS : BOGEY_STRESS;
    }

    private RewardWagonBogeyRules() {
    }
}
