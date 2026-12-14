package dimblend.experience.reward;

/**
 * Whether the aether wagon's lever should be put on its clutch right now.
 *
 * <p><b>The requirement (2026-12-14).</b> "天域区域：出现的专属奖励车厢 物理转向架 驱动强度增加到 48
 * 拉杆在车厢刚生成时不出现 挂钩成功后 才会出现". So a wagon is assembled with a motor and an
 * inverted clutch and no lever, and the lever appears the first time the wagon is actually
 * coupled to something. This class is that rule, as a pure function of five facts.
 *
 * <p><b>Why the clutch is the wagon test.</b> A lever is a lever, and any wagon could hold one;
 * what makes this cell the right one is that a {@code create_connected:inverted_clutch} stands
 * directly under it. Only {@link RewardWagonBuilder#writeMotor} ever writes one, so "the block
 * under the lever cell is still a clutch" answers "this is the aether wagon, and its drive train
 * is still intact" from the plot alone — no extra persisted field, no content lookup, and it keeps
 * working for a wagon that has been towed far from the X it spawned at (the check reads the
 * sub-level's own plot, which travels with it).
 *
 * <p><b>Why "coupled" and not "the player asked".</b> The requirement's trigger is 挂钩成功 — the
 * coupler has a partner. {@code AutomaticCouplerBlockEntity#partnerPos} is exactly that fact, and
 * it is the only one that is true after the wagon has been hooked up, on either end.
 *
 * <p><b>No respawn.</b> {@code leverPlaced} is persisted, so a player who breaks the lever to stop
 * the wagon does not get a fresh one on the next visit. That is the one case the rule cannot see
 * from the plot: an absent lever is indistinguishable from a lever that was never placed.
 */
public final class RewardWagonLeverRules {
    /** What to do with the lever cell this visit. */
    public enum Decision {
        /** Leave the cell alone. */
        NONE,
        /** Write the lever: the wagon is coupled, intact, and has never had one. */
        PLACE,
        /** A lever is already standing there: remember it, do not overwrite it. */
        ALREADY_PLACED
    }

    /** The lever cell's offset from the bogey, in plot coordinates. */
    public record Offset(int dx, int dy, int dz) {
    }

    /**
     * Everything the rule needs, read once.
     *
     * @param leverPlaced   the site's persisted flag
     * @param leverInCell   the lever cell currently holds {@code minecraft:lever}
     * @param cellOpen      the lever cell currently holds air
     * @param clutchIntact  the block directly under the lever cell is the inverted clutch
     * @param coupled       some coupler of this wagon reports a partner
     */
    public record Situation(boolean leverPlaced, boolean leverInCell, boolean cellOpen,
            boolean clutchIntact, boolean coupled) {
    }

    /**
     * The lever cell relative to the bogey: one west, one up, same column.
     *
     * <p>Read off {@link RewardWagonLayout#motorParts()} instead of being written out again, so a
     * change to the motor train cannot leave this rule pointing at an empty deck cell. The plot is
     * axis-aligned with the layout — Sable never rotates a plot, only the world pose — so these
     * offsets are valid whatever direction the wagon has been driven in.
     */
    public static Offset offsetFromBogey() {
        RewardWagonLayout.Cell bogey = RewardWagonLayout.bogey();
        RewardWagonLayout.Cell lever = RewardWagonLayout.motorParts().lever();
        // The bogey's cell is on the structure layer, the lever on the content layer, so the
        // vertical difference is LEVER_DY itself.
        return new Offset(lever.dx() - bogey.dx(), RewardWagonLayout.LEVER_DY, lever.dz() - bogey.dz());
    }

    /**
     * The rule.
     *
     * <p>Order matters, and each step is a case the tests pin:
     * <ol>
     *   <li>already placed → nothing. This is the no-respawn guarantee.</li>
     *   <li>a lever is already in the cell → adopt it, whoever put it there. Marking beats
     *       overwriting: a legacy wagon, or a player who placed their own lever, must not have it
     *       reset to our facing and power state under them.</li>
     *   <li>no clutch underneath → not a motor wagon, or its drive train has been taken apart.
     *       Nothing is placed.</li>
     *   <li>not coupled → the requirement's 挂钩成功 has not happened yet.</li>
     *   <li>the cell is not air → something else stands there and a lever would replace it.</li>
     *   <li>otherwise place.</li>
     * </ol>
     */
    public static Decision decide(Situation situation) {
        if (situation.leverPlaced()) {
            return Decision.NONE;
        }
        if (situation.leverInCell()) {
            return Decision.ALREADY_PLACED;
        }
        if (!situation.clutchIntact()) {
            return Decision.NONE;
        }
        if (!situation.coupled()) {
            return Decision.NONE;
        }
        if (!situation.cellOpen()) {
            return Decision.NONE;
        }
        return Decision.PLACE;
    }

    private RewardWagonLeverRules() {
    }
}
