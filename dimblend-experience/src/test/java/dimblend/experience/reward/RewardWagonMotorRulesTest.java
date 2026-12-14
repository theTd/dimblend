package dimblend.experience.reward;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dimblend.experience.reward.RewardWagonLeverRules.Decision;
import dimblend.experience.reward.RewardWagonLeverRules.Offset;
import dimblend.experience.reward.RewardWagonLeverRules.Situation;
import dimblend.experience.reward.RewardWagonPlotScan.Fill;
import dimblend.experience.reward.RewardWagonPlotScan.Result;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * The aether wagon's two locked numbers: drive strength 48, and a lever that only exists after the
 * wagon is coupled.
 *
 * <p>Requirement (2026-12-14): "天域区域：出现的专属奖励车厢 物理转向架 驱动强度增加到 48
 * 拉杆在车厢刚生成时不出现 挂钩成功后 才会出现". Three separate facts follow from it, and each is
 * asserted here:
 * <ul>
 *   <li>the stress table — 48 for {@code MOTOR_WAGON}, 32 for everything else;</li>
 *   <li>the lever rule — never on assembly, once on coupling, never again after the player breaks
 *       it, and never on a wagon whose clutch has been taken apart;</li>
 *   <li>the dissolve — a lever still standing on a wagon the player has stripped must not keep that
 *       wagon alive.</li>
 * </ul>
 *
 * <p><b>Why this test never touches {@code RewardWagonBlocks}.</b> That class names SimuRail and
 * Copycats types, which are {@code compileOnly} and therefore not on the test classpath; loading it
 * here would fail with {@code NoClassDefFoundError}. The stress table therefore lives in
 * {@link RewardWagonBogeyRules} and the block class delegates to it. The site record's NBT
 * round-trip for {@code leverPlaced} lives in {@link RewardWagonSitesTest}, next to the other
 * persisted flags.
 */
class RewardWagonMotorRulesTest {
    /** A plot origin, chosen outside the world on purpose: a plot position is not a world one. */
    private static final int PLOT_X = 20_480_000;
    private static final int PLOT_Y = 65;
    private static final int PLOT_Z = 20_480_000;

    private final Map<String, Fill> cells = new HashMap<>();

    private void put(int dx, int dy, int dz, Fill fill) {
        cells.put(key(PLOT_X + dx, PLOT_Y + dy, PLOT_Z + dz), fill);
    }

    private static String key(int x, int y, int z) {
        return x + "," + y + "," + z;
    }

    /** The deck the builder writes: couplers at both ends, slab deck, one bogey. */
    private void putDeck() {
        put(-4, 0, 0, Fill.COUPLER);
        put(4, 0, 0, Fill.COUPLER);
        for (int dx = -3; dx <= 3; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                put(dx, 0, dz, Fill.SLAB);
            }
        }
        put(0, 0, 0, Fill.BOGEY);
    }

    private Result scanPlot() {
        return scanPlot(null);
    }

    /** A motor wagon passes its socket in; every other wagon passes {@code null}. */
    private Result scanPlot(Offset leverSocket) {
        return RewardWagonPlotScan.scan(PLOT_X - 4, PLOT_Y, PLOT_Z - 1,
                PLOT_X + 4, PLOT_Y + 3, PLOT_Z + 1,
                (x, y, z) -> cells.getOrDefault(key(x, y, z), Fill.AIR), leverSocket);
    }

    // ---- drive strength -------------------------------------------------------

    @Test
    void theAetherWagonDrivesAtFortyEight() {
        assertEquals(48.0F, RewardWagonBogeyRules.MOTOR_BOGEY_STRESS, 0.0F);
        assertEquals(48.0F, RewardWagonBogeyRules.stressFor(RewardWagonContent.MOTOR_WAGON), 0.0F);
    }

    @Test
    void everyOtherWagonKeepsThirtyTwo() {
        assertEquals(32.0F, RewardWagonBogeyRules.BOGEY_STRESS, 0.0F);
        for (RewardWagonContent content : RewardWagonContent.values()) {
            if (content == RewardWagonContent.MOTOR_WAGON) {
                continue;
            }
            assertEquals(32.0F, RewardWagonBogeyRules.stressFor(content), 0.0F,
                    content + " must keep the requirement's 32");
        }
    }

    @Test
    void onlyTheAetherLaneRollsTheMotorWagon() {
        // 48 is only ever reachable through this one lane; if the roll changed, the whole
        // requirement would apply to the wrong wagon.
        assertEquals(RewardWagonContent.MOTOR_WAGON, RewardWagonContent.roll("aether", 0.0F));
        assertEquals(RewardWagonContent.MOTOR_WAGON, RewardWagonContent.roll("aether", 0.99F));
    }

    // ---- the lever's position -------------------------------------------------

    @Test
    void theLeverIsOneWestAndOneUpFromTheBogey() {
        Offset offset = RewardWagonLeverRules.offsetFromBogey();
        assertEquals(-1, offset.dx(), "the lever sits on the clutch, one west of the bogey");
        assertEquals(1, offset.dy(), "the lever sits on the content layer, one above the deck");
        assertEquals(0, offset.dz(), "the lever stays in the bogey's column");
    }

    @Test
    void theLeverOffsetFollowsTheLayoutInsteadOfBeingWrittenOutAgain() {
        // A change to the motor train must move the rule with it, not leave it pointing at air.
        RewardWagonLayout.Cell bogey = RewardWagonLayout.bogey();
        RewardWagonLayout.Cell lever = RewardWagonLayout.motorParts().lever();
        Offset offset = RewardWagonLeverRules.offsetFromBogey();
        assertEquals(lever.dx() - bogey.dx(), offset.dx());
        assertEquals(lever.dz() - bogey.dz(), offset.dz());
        assertEquals(RewardWagonLayout.LEVER_DY, offset.dy());
    }

    // ---- the lever rule -------------------------------------------------------

    /** Coupled, intact, empty cell, never placed: the state the ticker acts on. */
    private static final Situation READY = new Situation(false, false, true, true, true);

    @Test
    void aFreshlyAssembledWagonHasNoLever() {
        // Nothing is coupled at spawn, so the requirement's 挂钩成功 has not happened.
        Situation atSpawn = new Situation(false, false, true, true, false);
        assertEquals(Decision.NONE, RewardWagonLeverRules.decide(atSpawn));
    }

    @Test
    void aCoupledWagonWithAnIntactClutchGetsItsLever() {
        assertEquals(Decision.PLACE, RewardWagonLeverRules.decide(READY));
    }

    @Test
    void aPlacedLeverIsNeverHandedBack() {
        // The player broke it on purpose to stop the wagon; a new one every visit would be a
        // free lever and would restart the wagon behind their back.
        Situation alreadyPlaced = new Situation(true, false, true, true, true);
        assertEquals(Decision.NONE, RewardWagonLeverRules.decide(alreadyPlaced));
        Situation flagSetAndLeverThere = new Situation(true, true, false, true, true);
        assertEquals(Decision.NONE, RewardWagonLeverRules.decide(flagSetAndLeverThere));
    }

    @Test
    void aWagonWhoseClutchIsGoneGetsNoLever() {
        Situation noClutch = new Situation(false, false, true, false, true);
        assertEquals(Decision.NONE, RewardWagonLeverRules.decide(noClutch));
    }

    @Test
    void aForeignBlockInTheLeverCellStopsThePlacement() {
        Situation occupied = new Situation(false, false, false, true, true);
        assertEquals(Decision.NONE, RewardWagonLeverRules.decide(occupied));
    }

    @Test
    void anExistingLeverIsAdoptedRatherThanOverwritten() {
        // A legacy save, or a lever the player placed: remember it, keep its facing and power.
        Situation leverThere = new Situation(false, true, false, true, true);
        assertEquals(Decision.ALREADY_PLACED, RewardWagonLeverRules.decide(leverThere));
    }

    @Test
    void anExistingLeverIsAdoptedEvenAfterTheClutchIsGone() {
        // The lever is already in the world; refusing to remember it would make the ticker look
        // at this site on every visit for nothing.
        Situation orphan = new Situation(false, true, false, false, false);
        assertEquals(Decision.ALREADY_PLACED, RewardWagonLeverRules.decide(orphan));
    }

    @Test
    void anUncoupledWagonIsLeftAloneEvenWhenIntact() {
        Situation justUncoupled = new Situation(false, false, true, true, false);
        assertEquals(Decision.NONE, RewardWagonLeverRules.decide(justUncoupled));
    }

    // ---- the lever must not keep a stripped wagon alive ------------------------

    @Test
    void theLeverIdAloneIsNeitherStructureNorContent() {
        // The id is spelled out on purpose: this is the block-id contract, and reading it through
        // RewardWagonBlocks would let one edit quietly move both sides of the assertion.
        assertEquals(Fill.LEVER, RewardWagonPlotScan.fillOfId("minecraft:lever"),
                "the block id cannot answer: the same block is structure or content by position");
        // Unresolved, a lever must read as content: dissolving a wagon because of a lever would be
        // a guess, and a guess here deletes a player's build.
        assertEquals(RewardWagonDissolve.Occupant.CONTENT, RewardWagonPlotScan.occupantOf(Fill.LEVER));
    }

    @Test
    void aStrippedMotorWagonStillDissolvesWithItsLeverAtTheSocket() {
        putDeck();
        // The ticker's lever, in the socket above the clutch, after the motor and clutch are gone.
        Offset offset = RewardWagonLeverRules.offsetFromBogey();
        put(offset.dx(), offset.dy(), offset.dz(), Fill.LEVER);
        assertTrue(RewardWagonDissolve.isEmpty(scanPlot(offset).occupants()),
                "the socket lever is structure: a stripped motor wagon must still dissolve");
    }

    /**
     * 2026-12-14 审计（R3 P2-1）：拉杆不能"全局算结构"。
     *
     * <p>旧口径把 {@code minecraft:lever} 无条件映射成 {@code SLAB}（结构），于是任何玩家在
     * 任何车厢甲板上放一根拉杆，那台车拆空之后都不会消散——永远，因为车上已经没有别的东西可拆。
     * 现在的口径是：只有天域车厢<b>指定插槽</b>里的拉杆才算结构。</p>
     */
    @Test
    void aLeverAnywhereElseIsThePlayersAndKeepsTheWagonAlive() {
        Offset offset = RewardWagonLeverRules.offsetFromBogey();
        // (a) the same lever cell, but the wagon is not a motor wagon: no socket at all.
        putDeck();
        put(offset.dx(), offset.dy(), offset.dz(), Fill.LEVER);
        assertFalse(RewardWagonDissolve.isEmpty(scanPlot().occupants()),
                "without a socket, a lever is content");

        // (b) a motor wagon whose player parked a second lever on the deck: that one is content.
        cells.clear();
        putDeck();
        put(offset.dx(), offset.dy(), offset.dz(), Fill.LEVER);
        put(-2, 1, 0, Fill.LEVER);
        assertFalse(RewardWagonDissolve.isEmpty(scanPlot(offset).occupants()),
                "a lever the player put elsewhere must keep the wagon in the world");
    }

    @Test
    void aStrippedOrdinaryWagonWithNoLeverDissolves() {
        putDeck();
        assertTrue(RewardWagonDissolve.isEmpty(scanPlot().occupants()));
    }

    @Test
    void theIdTableKeepsTheOtherThreeBricksWhereTheyWere() {
        assertEquals(Fill.COUPLER, RewardWagonPlotScan.fillOfId("simurail:automatic_coupler"));
        assertEquals(Fill.BOGEY, RewardWagonPlotScan.fillOfId("simurail:physics_bogey"));
        assertEquals(Fill.SLAB,
                RewardWagonPlotScan.fillOfId("dimblend_blocks:creative_clean_copycat_slab"));
        assertEquals(Fill.CONTENT, RewardWagonPlotScan.fillOfId("create:creative_motor"));
        assertEquals(Fill.CONTENT, RewardWagonPlotScan.fillOfId("create_connected:inverted_clutch"));
        assertEquals(Fill.CONTENT, RewardWagonPlotScan.fillOfId("minecraft:stone"));
        assertEquals(Fill.CONTENT, RewardWagonPlotScan.fillOfId(null));
    }

    @Test
    void aMotorWagonThatStillHasItsMotorIsNotEmpty() {
        putDeck();
        put(-2, 0, 0, Fill.CONTENT);
        put(-1, 0, 0, Fill.CONTENT);
        assertFalse(RewardWagonDissolve.isEmpty(scanPlot().occupants()));
    }

    @Test
    void theLeverCellIsInsideTheBoxTheScanWalks() {
        // The offset has to land inside the box the ticker walks (the wagon's own 9 x 3 x 4), or
        // the lever would be written where the next scan cannot see it — and a lever the scan
        // never reads is a lever the dissolve cannot reason about.
        putDeck();
        Offset offset = RewardWagonLeverRules.offsetFromBogey();
        put(offset.dx(), offset.dy(), offset.dz(), Fill.LEVER);
        Result result = scanPlot(offset);
        // 2 couplers + 21 deck cells (the bogey replaces one slab) + the lever.
        assertEquals(24, result.occupants().size(), "the lever cell is inside the scanned box");
        int contentTop = RewardWagonLayout.ORE_TOP_DY - RewardWagonLayout.STRUCTURE_DY;
        assertTrue(offset.dy() <= contentTop, "the lever sits on the content layer, inside the box");
    }
}
