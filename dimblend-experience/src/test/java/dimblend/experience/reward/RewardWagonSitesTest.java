package dimblend.experience.reward;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;

/**
 * The site record: repairing the entries the broken sub-level lookup closed by mistake, and the
 * flags that have to survive a restart.
 *
 * <p>A dissolve always plays its effects, so a record that says "dissolved" but never played them
 * was closed by the old lookup rather than by an actual dissolve.
 *
 * <p><b>Why the round-trip is tested here and not through a level.</b> The persisted flags are the
 * contract that outlives a restart — {@code leverPlaced} (2026-12-14) is what stops the ticker
 * from handing out a second lever to a player who broke the first — and a test that needed a
 * {@code ServerLevel} would not run. {@link RewardWagonSites#writeSite} /
 * {@link RewardWagonSites#readSite} are package-private for exactly this.
 */
class RewardWagonSitesTest {

    @Test
    void aRecordClosedWithoutDissolvingIsReopened() {
        assertTrue(RewardWagonSites.wasRetiredWithoutDissolving(true, false));
    }

    @Test
    void aWagonThatReallyDissolvedStaysClosed() {
        assertFalse(RewardWagonSites.wasRetiredWithoutDissolving(true, true),
                "a dissolve sets effectsPlayed, so this record is honest");
    }

    @Test
    void aWagonThatIsStillTrackedIsNotTouched() {
        assertFalse(RewardWagonSites.wasRetiredWithoutDissolving(false, false));
    }

    // ---- persistence ----------------------------------------------------------

    @Test
    void aSaveWrittenBeforeTheLeverReadsAsNoLever() {
        // Backward compatibility: every existing save has no "lever_placed" key at all.
        CompoundTag entry = new CompoundTag();
        entry.putInt("center_x", 1234);
        entry.putBoolean("built", true);
        RewardWagonSites.Site site = RewardWagonSites.readSite(entry);
        assertEquals(1234, site.centerX);
        assertTrue(site.built);
        assertFalse(site.leverPlaced, "a wagon that never had a lever placed must not claim one");
    }

    @Test
    void aPlacedLeverSurvivesTheRoundTrip() {
        RewardWagonSites.Site site = new RewardWagonSites.Site(77);
        site.built = true;
        site.leverPlaced = true;
        RewardWagonSites.Site back = RewardWagonSites.readSite(RewardWagonSites.writeSite(site));
        assertTrue(back.leverPlaced, "the flag has to outlive the restart it is persisted for");
        assertEquals(77, back.centerX);
    }

    /**
     * 2026-12-14 审计：{@code motor_wagon} 必须持久化，否则读档后拉杆的"插槽"就丢了，
     * 玩家拆空的天域车厢会永远等不到拉杆。
     */
    @Test
    void theMotorWagonFlagSurvivesTheRoundTrip() {
        RewardWagonSites.Site site = new RewardWagonSites.Site(-2048);
        site.built = true;
        site.motorWagon = true;
        RewardWagonSites.Site back = RewardWagonSites.readSite(RewardWagonSites.writeSite(site));
        assertTrue(back.motorWagon, "the motor flag decides the lever socket; it must persist");
        assertFalse(back.motorWagonUnknown, "a record that carries the key needs no derivation");
    }

    /**
     * 老存档没有 {@code motor_wagon} 键：读出来必须是"未知"，由 ticker 用规划器推一次并回写。
     *
     * <p>如果这里读成 {@code false} 而不置未知位，升级上来的世界里所有天域车厢都会被当成
     * 普通货车，挂钩后不再出现拉杆——比"没修"更糟，因为它是静默的。</p>
     */
    @Test
    void aSaveWrittenBeforeTheMotorFlagAsksForOneDerivation() {
        CompoundTag entry = new CompoundTag();
        entry.putInt("center_x", -2048);
        entry.putBoolean("built", true);
        RewardWagonSites.Site site = RewardWagonSites.readSite(entry);
        assertTrue(site.motorWagonUnknown, "a missing key is 'unknown', not 'false'");
        assertFalse(site.motorWagon);
        // The transient flag must never be persisted: a reload re-derives from the plan anyway.
        assertFalse(RewardWagonSites.writeSite(site).contains("motor_wagon_unknown"));
    }

    /**
     * R2 P2-1：读到一个没有 {@code motor_wagon} 键的老条目后<b>立刻存盘</b>，键必须仍然缺席。
     *
     * <p>{@code motorWagonUnknown} 是"等 ticker 用规划器推一次"的临时位。若 {@code writeSite}
     * 无条件写 {@code motor_wagon=false}，那么任何一次"读了又存"（区块卸载、自动保存、
     * 服务器正常关服）都会把待推导状态洗成硬 {@code false}：下次 {@code readSite} 看到键存在，
     * 不再置未知位，天域车厢就永远等不到拉杆——而且是静默的，比不修更糟。</p>
     */
    @Test
    void aLegacyEntryStillAsksForItsDerivationAfterBeingSavedAgain() {
        CompoundTag legacy = new CompoundTag();
        legacy.putInt("center_x", -2048);
        legacy.putBoolean("built", true);

        RewardWagonSites.Site loaded = RewardWagonSites.readSite(legacy);
        assertTrue(loaded.motorWagonUnknown, "precondition: a missing key reads as 'unknown'");

        CompoundTag rewritten = RewardWagonSites.writeSite(loaded);
        assertFalse(rewritten.contains("motor_wagon"),
                "saving an underived site must not invent the key it is still waiting for");

        RewardWagonSites.Site reloaded = RewardWagonSites.readSite(rewritten);
        assertTrue(reloaded.motorWagonUnknown, "the pending derivation has to survive a save/load cycle");
        assertFalse(reloaded.motorWagon);
    }

    @Test
    void theOtherFlagsRoundTripToo() {
        // The lever key was added next to six existing ones; a hand-written save must not lose
        // any of them, or a reloaded wagon would be rebuilt on top of itself.
        UUID id = UUID.fromString("6d2a0f7e-2a51-4a01-9d4a-3a2f0f0b9c11");
        RewardWagonSites.Site site = new RewardWagonSites.Site(-4096);
        site.built = true;
        site.subLevelId = id;
        site.attempts = 3;
        site.dissolveDeadline = 987_654_321L;
        site.effectsPlayed = true;
        site.leverPlaced = true;
        site.motorWagon = true;

        RewardWagonSites.Site back = RewardWagonSites.readSite(RewardWagonSites.writeSite(site));

        assertEquals(-4096, back.centerX);
        assertTrue(back.built);
        assertEquals(id, back.subLevelId);
        assertEquals(3, back.attempts);
        assertEquals(987_654_321L, back.dissolveDeadline);
        assertTrue(back.effectsPlayed);
        assertTrue(back.leverPlaced);
        assertTrue(back.motorWagon);
        assertFalse(back.dissolved);
    }

    @Test
    void aRecordWithoutASubLevelKeepsItsIdentityEmpty() {
        RewardWagonSites.Site site = new RewardWagonSites.Site(5);
        RewardWagonSites.Site back = RewardWagonSites.readSite(RewardWagonSites.writeSite(site));
        assertNull(back.subLevelId, "an unbuilt site has no sub-level to name");
    }

    @Test
    void aRetiredRecordIsRepairedWhileReading() {
        // The repair has to run on the read path, not only on the save path, or a reloaded save
        // would stay stuck with wagons the old lookup closed.
        CompoundTag entry = new CompoundTag();
        entry.putInt("center_x", 2048);
        entry.putBoolean("built", true);
        entry.putBoolean("dissolved", true);
        entry.putBoolean("effects_played", false);
        assertFalse(RewardWagonSites.readSite(entry).dissolved);
    }
}
