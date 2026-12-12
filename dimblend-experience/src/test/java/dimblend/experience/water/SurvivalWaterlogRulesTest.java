package dimblend.experience.water;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dimblend.experience.water.SurvivalWaterlogRules.Actor;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import org.junit.jupiter.api.Test;

/**
 * 生存禁含水的纯判定层（不碰注册表、不起服务端）。
 *
 * <p>锁死三件事：</p>
 * <ol>
 *   <li>{@code shouldBlockWaterlog(boolean, boolean, boolean)} 的签名与语义不能再动
 *       （{@code Batch1115FluidAndPumpRulesTest} 直接调它）；</li>
 *   <li>豁免只有创造一种：没有玩家（发射器 / 机械手这类自动化）、旁观、生存、冒险全部照拦；</li>
 *   <li>非水桶（岩浆桶 / 空桶 / 细雪桶）在任何主人手里都原样放行。</li>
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

    @Test
    void landingPositionMirrorsVanillaBucketUse() {
        BlockPos clicked = new BlockPos(4, 70, -7);
        BlockPos above = clicked.relative(Direction.UP);
        BlockPos north = clicked.relative(Direction.NORTH);
        assertEquals(clicked, SurvivalWaterlogRules.landingPos(true, clicked, above),
                "命中的方块自己装得下液体时，水落在它身上（原版 blockpos2 = blockpos）");
        assertEquals(above, SurvivalWaterlogRules.landingPos(false, clicked, above),
                "装不下时落到相邻那一格（双台阶/实心石头：原版 blockpos2 = blockpos1）");
        assertEquals(north, SurvivalWaterlogRules.landingPos(false, clicked, north));
    }

    @Test
    void messageKeyIsStable() {
        assertEquals("message.dimblend_experience.cannot_waterlog", SurvivalWaterlogRules.MESSAGE_KEY);
    }

    @Test
    void sameTickNoticeIsSuppressedAndNextTickIsAllowed() {
        long tick = 1_000L;
        assertTrue(SurvivalWaterlogRules.shouldSendNotice(null, tick), "第一次拦下必须发提示");
        assertFalse(SurvivalWaterlogRules.shouldSendNotice(tick, tick),
                "同一个 tick 里的第二次拦截必须被吞掉");
        assertTrue(SurvivalWaterlogRules.shouldSendNotice(tick, tick + 1), "下一个 tick 必须重新放行");
        assertTrue(SurvivalWaterlogRules.shouldSendNotice(tick, tick - 1),
                "gameTime 被读档/指令往回拨时值不相等，照常放行（宁可多发一条，不要整段哑掉）");
    }

    @Test
    void dualWieldSameTickKeepsOnlyOneNotice() {
        // 复刻 notifyBlocked 的去重口径：MAIN_HAND 与 OFF_HAND 在同一 tick 各拦一次
        long gameTime = 42L;
        Long lastSentTick = null;
        int notices = 0;
        for (InteractionHand hand : InteractionHand.values()) {
            if (SurvivalWaterlogRules.shouldSendNotice(lastSentTick, gameTime)) {
                lastSentTick = gameTime;
                notices++;
            }
        }
        assertEquals(1, notices, "双手各一桶水、同 tick 两次拦截只该发一条 actionbar");
    }
}
