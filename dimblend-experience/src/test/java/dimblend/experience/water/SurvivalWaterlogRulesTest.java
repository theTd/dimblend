package dimblend.experience.water;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dimblend.experience.compat.dirtywater.DirtyWaterRules;
import dimblend.experience.water.SurvivalWaterlogRules.Actor;
import org.junit.jupiter.api.Test;

/**
 * 生存禁含水的纯判定层（不碰注册表、不起服务端、不构造任何 {@code BucketItem}）。
 *
 * <p>锁死四件事：</p>
 * <ol>
 *   <li>{@code shouldBlockWaterlog(boolean, boolean, boolean)} 的签名与语义不能再动
 *       （{@code Batch1115FluidAndPumpRulesTest} 直接调它）；</li>
 *   <li>豁免只有创造一种：没有玩家（发射器 / 机械手这类自动化）、旁观、生存、冒险全部照拦；</li>
 *   <li>非水桶（岩浆桶 / 空桶 / 细雪桶）在任何主人手里都原样放行；</li>
 *   <li>2026-12-14 新口径的「压水标记」与脏水水位：标记是线程内的、可清、默认 false；
 *       脏水桶打的水位必须被 {@link DirtyWaterRules#isDirtyPurity(int)} 认成脏。</li>
 * </ol>
 */
class SurvivalWaterlogRulesTest {

    @Test
    void legacyTripleFlagFormKeepsItsSpec() {
        assertTrue(SurvivalWaterlogRules.shouldBlockWaterlog(false, true, true));
        assertFalse(SurvivalWaterlogRules.shouldBlockWaterlog(true, true, true), "创造模式允许正常含水");
        assertFalse(SurvivalWaterlogRules.shouldBlockWaterlog(false, false, true), "岩浆桶/空桶不受含水拦截");
        assertFalse(SurvivalWaterlogRules.shouldBlockWaterlog(false, true, false), "普通不可含水方块不受拦截");
    }

    @Test
    void onlyCreativeIsExempt() {
        assertTrue(Actor.CREATIVE.exemptFromWaterlogBan(), "创造是唯一豁免");
        assertFalse(Actor.SURVIVAL.exemptFromWaterlogBan());
        assertFalse(Actor.SPECTATOR.exemptFromWaterlogBan(), "旁观同样不许含水，也不吃创造豁免");
        assertFalse(Actor.AUTOMATION.exemptFromWaterlogBan(), "没有玩家不等于创造");
    }

    @Test
    void dispenserWithoutPlayerIsBlocked() {
        assertTrue(SurvivalWaterlogRules.shouldBlockWaterlog(Actor.AUTOMATION, true, true),
                "发射器朝干燥台阶泼水必须被拦");
        assertFalse(SurvivalWaterlogRules.shouldBlockWaterlog(Actor.AUTOMATION, true, false),
                "发射器朝空气泼水不受影响");
        assertFalse(SurvivalWaterlogRules.shouldBlockWaterlog(Actor.AUTOMATION, false, true),
                "发射器里的岩浆桶不受影响");
    }

    @Test
    void spectatorCanNeverWaterlog() {
        assertTrue(SurvivalWaterlogRules.shouldBlockWaterlog(Actor.SPECTATOR, true, true));
        assertFalse(SurvivalWaterlogRules.shouldBlockWaterlog(Actor.SPECTATOR, true, false));
    }

    @Test
    void actorFormAgreesWithLegacyFlagsForEveryCombination() {
        boolean[] flags = {true, false};
        for (Actor actor : Actor.values()) {
            for (boolean isWaterBucket : flags) {
                for (boolean isWaterloggableTarget : flags) {
                    assertEquals(
                            SurvivalWaterlogRules.shouldBlockWaterlog(actor.exemptFromWaterlogBan(), isWaterBucket,
                                    isWaterloggableTarget),
                            SurvivalWaterlogRules.shouldBlockWaterlog(actor, isWaterBucket, isWaterloggableTarget),
                            actor + " water=" + isWaterBucket + " target=" + isWaterloggableTarget
                                    + " must match the legacy triple-flag form");
                }
            }
        }
    }

    @Test
    void nonWaterBucketsAlwaysPassThrough() {
        for (Actor actor : Actor.values()) {
            assertFalse(SurvivalWaterlogRules.shouldBlockWaterlog(actor, false, true),
                    actor + ": 岩浆桶/空桶/细雪桶一律放行");
        }
    }

    /**
     * 「这一次压掉了写水」的标记是线程内单值：开始时必为 false，置位后读到 true，
     * 清掉后回到 false——{@code nope_water} 的跳过完全依赖这套状态机。
     */
    @Test
    void suppressionFlagIsScopedToOneBucketUse() {
        SurvivalWaterlogRules.beginBucketUse();
        assertFalse(SurvivalWaterlogRules.wasSuppressed(), "一次新的 use 开始时必须是干净的");

        SurvivalWaterlogRules.markSuppressed();
        assertTrue(SurvivalWaterlogRules.wasSuppressed(), "压掉 placeLiquid 之后必须读得到");

        SurvivalWaterlogRules.endBucketUse();
        assertFalse(SurvivalWaterlogRules.wasSuppressed(), "use 成功返回前必须清掉，不能留给下一次交互");

        SurvivalWaterlogRules.beginBucketUse();
        SurvivalWaterlogRules.markSuppressed();
        SurvivalWaterlogRules.beginBucketUse();
        assertFalse(SurvivalWaterlogRules.wasSuppressed(), "use HEAD 的清零足以覆盖上一次遗留的标记");
        SurvivalWaterlogRules.endBucketUse();
    }

    /** 标记不能跨线程串：另一个线程看到的永远是它自己的初始值。 */
    @Test
    void suppressionFlagDoesNotLeakAcrossThreads() throws InterruptedException {
        SurvivalWaterlogRules.beginBucketUse();
        SurvivalWaterlogRules.markSuppressed();
        boolean[] other = {true};
        Thread thread = new Thread(() -> other[0] = SurvivalWaterlogRules.wasSuppressed(),
                "swb-flag-probe");
        thread.start();
        thread.join();
        assertFalse(other[0], "另一个线程不该看到主线程压水的标记");
        SurvivalWaterlogRules.endBucketUse();
    }

    @Test
    void dirtyPurityMatchesDirtyWaterRules() {
        assertEquals(0, SurvivalWaterlogRules.DIRTY_PURITY, "脏水桶打的水位按 DirtyWaterRules 的口径就是 0");
        assertTrue(DirtyWaterRules.isDirtyPurity(SurvivalWaterlogRules.DIRTY_PURITY),
                "打上去的水位必须被脏水判定认成脏，否则倒鱼拿回来的桶会被当成干净水");
        assertFalse(DirtyWaterRules.isDirtyPurity(SurvivalWaterlogRules.DIRTY_PURITY + 1),
                "干净水位不能被误判成脏");
    }
}
