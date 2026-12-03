package dimblend.blocks.compat.createpropulsion;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import net.minecraft.core.Direction;

/**
 * cable 支架"状态转换掉不掉"的钉死测试。
 *
 * <p>旧口径是"任意状态变化就掉"，它会把两件不该掉的事误判成失效：等轴 {@code *_disabled}
 * 翻转（连接布尔不变、轴不变，只是某个未连接面的禁用位取反）与 Sable 搬运
 * （{@code chunk.setBlockState(pos, air, true)} 的源格清理）。本测试就是把这条新口径
 * （只保留"同一 cable + 仍直通 + 轴没变"，{@code moving} 一律保留）连同
 * 失直/换轴/替换三种该掉的情形一起锁住。</p>
 *
 * <p>本类刻意只吃 {@code Direction.Axis}（不构造 {@code BlockState}）：纯 JUnit 里没有游戏注册表，
 * 碰 {@code FeCableBlock} 的状态会在类初始化阶段炸。cable 的 6 个连接布尔 → 轴的映射
 * 由 {@link CableBracketRules#straightAxis(net.minecraft.world.level.block.state.BlockState)}
 * 委派给 {@code TrainTubeBracketRules#straightAxis(boolean, boolean, boolean, boolean, boolean, boolean)}
 * （后者已有完整单测），状态层的实测留给 {@code CableBracketGameTest}。</p>
 */
class CableBracketRulesTest {

    @Test
    void keepsBracketWhenDisabledFlipLeavesAxisUntouched() {
        // 等轴 *_disabled 翻转：同一 cable、旧轴 == 新轴、非搬运 -> 保留
        for (Direction.Axis axis : Direction.Axis.values()) {
            assertFalse(CableBracketRules.shouldDropForTransition(axis, axis, true, false), "同轴: " + axis);
        }
    }

    @Test
    void dropsBracketWhenAxisChanges() {
        // 换轴：X->Y、Y->Z 等任意不同轴都要掉（旧的"只要变了就掉"也要掉，新的仍要掉）
        for (Direction.Axis oldAxis : Direction.Axis.values()) {
            for (Direction.Axis newAxis : Direction.Axis.values()) {
                if (oldAxis == newAxis) {
                    continue;
                }
                assertTrue(CableBracketRules.shouldDropForTransition(oldAxis, newAxis, true, false),
                        "换轴应掉: " + oldAxis + " -> " + newAxis);
            }
        }
    }

    @Test
    void dropsBracketWhenShapeIsNoLongerStraight() {
        // 端点（1 连）、折角（2 连不同轴）、三通、十字、全断：直通轴都变 null
        for (Direction.Axis oldAxis : Direction.Axis.values()) {
            assertTrue(CableBracketRules.shouldDropForTransition(oldAxis, null, true, false),
                    "失直应掉: " + oldAxis + " -> null");
        }
        // 原本就没有轴（脏状态）继续没有轴也不能留
        assertTrue(CableBracketRules.shouldDropForTransition(null, null, true, false), "空轴 -> 空轴");
    }

    @Test
    void dropsBracketWhenBlockIsReplaced() {
        // 换成别的方块：无论新状态有没有轴、轴是否碰巧相同，都不是同一个 cable
        assertTrue(CableBracketRules.shouldDropForTransition(Direction.Axis.X, Direction.Axis.X, false, false),
                "替换成同轴的另一方块");
        assertTrue(CableBracketRules.shouldDropForTransition(Direction.Axis.X, null, false, false), "替换成非管方块");
        assertTrue(CableBracketRules.shouldDropForTransition(null, Direction.Axis.X, false, false),
                "脏支架 + 换成直通方块");
    }

    @Test
    void keepsBracketForAnyTransitionWhenMoving() {
        // Sable / 活塞搬运：源格清理必须保留，支架已随 BE NBT 复制到目标 plot
        for (Direction.Axis oldAxis : Direction.Axis.values()) {
            for (Direction.Axis newAxis : Direction.Axis.values()) {
                assertFalse(CableBracketRules.shouldDropForTransition(oldAxis, newAxis, true, true),
                        "搬运保留: " + oldAxis + " -> " + newAxis);
                assertFalse(CableBracketRules.shouldDropForTransition(oldAxis, newAxis, false, true),
                        "搬运中即使换方块也保留: " + oldAxis + " -> " + newAxis);
            }
            assertFalse(CableBracketRules.shouldDropForTransition(oldAxis, null, true, true), "搬运成失直也保留");
            assertFalse(CableBracketRules.shouldDropForTransition(null, oldAxis, true, true), "搬运补轴也保留");
        }
    }

    @Test
    void dropsDirtyBracketThatFinallyGetsAnAxis() {
        // 旧轴 null（历史脏支架），新状态恰好直通：重检时清掉，避免"支架挂在弯头上"
        assertTrue(CableBracketRules.shouldDropForTransition(null, Direction.Axis.Y, true, false));
    }
}
