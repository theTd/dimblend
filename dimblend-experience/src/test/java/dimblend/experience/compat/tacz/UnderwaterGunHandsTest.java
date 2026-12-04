package dimblend.experience.compat.tacz;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/**
 * 作用域核心的纯单测：不初始化物品注册表，投影对象用哨兵代替 {@link net.minecraft.world.item.ItemStack}。
 *
 * <p>覆盖按玩家的手位隔离、同玩家嵌套、不同玩家互不影响、异常路径 finally 清理。</p>
 */
class UnderwaterGunHandsTest {

    private static final Object EMPTY = new Object();

    @AfterEach
    void clearScopes() {
        // 防御性：任何断言失败后也不能把作用域链留给下一个用例。
        UnderwaterGunHands.Scope scope = current();
        while (scope != null) {
            UnderwaterGunHands.exitScope(scope);
            scope = current();
        }
    }

    @Test
    void mainHandProjectionDoesNotHideOffHand() {
        Object owner = new Object();
        Object stack = new Object();

        UnderwaterGunHands.Scope scope = UnderwaterGunHands.enterScope(owner, UnderwaterGunHands.MAIN_HAND);
        try {
            assertSame(EMPTY, UnderwaterGunHands.projectRaw(
                    owner, UnderwaterGunHands.MAIN_HAND, stack, EMPTY));
            assertSame(stack, UnderwaterGunHands.projectRaw(
                    owner, UnderwaterGunHands.OFF_HAND, stack, EMPTY));
        } finally {
            UnderwaterGunHands.exitScope(scope);
        }
    }

    @Test
    void nestedScopesOrTheirMasksAndRestoreOuterOnExit() {
        Object owner = new Object();
        Object stack = new Object();

        UnderwaterGunHands.Scope outer = UnderwaterGunHands.enterScope(owner, UnderwaterGunHands.MAIN_HAND);
        UnderwaterGunHands.Scope inner = UnderwaterGunHands.enterScope(owner, UnderwaterGunHands.OFF_HAND);
        try {
            assertSame(EMPTY, UnderwaterGunHands.projectRaw(
                    owner, UnderwaterGunHands.MAIN_HAND, stack, EMPTY));
            assertSame(EMPTY, UnderwaterGunHands.projectRaw(
                    owner, UnderwaterGunHands.OFF_HAND, stack, EMPTY));

            UnderwaterGunHands.exitScope(inner);
            inner = null;
            assertSame(EMPTY, UnderwaterGunHands.projectRaw(
                    owner, UnderwaterGunHands.MAIN_HAND, stack, EMPTY));
            assertSame(stack, UnderwaterGunHands.projectRaw(
                    owner, UnderwaterGunHands.OFF_HAND, stack, EMPTY));
        } finally {
            if (inner != null) {
                UnderwaterGunHands.exitScope(inner);
            }
            UnderwaterGunHands.exitScope(outer);
        }
    }

    @Test
    void unrelatedOwnerSeesTheRealStack() {
        Object owner = new Object();
        Object other = new Object();
        Object stack = new Object();

        UnderwaterGunHands.Scope scope = UnderwaterGunHands.enterScope(owner, UnderwaterGunHands.MAIN_HAND);
        try {
            assertSame(stack, UnderwaterGunHands.projectRaw(
                    other, UnderwaterGunHands.MAIN_HAND, stack, EMPTY));
        } finally {
            UnderwaterGunHands.exitScope(scope);
        }
    }

    @Test
    void zeroMaskIsANoOpView() {
        Object owner = new Object();
        Object stack = new Object();

        UnderwaterGunHands.Scope scope = UnderwaterGunHands.enterScope(owner, 0);
        try {
            assertSame(stack, UnderwaterGunHands.projectRaw(
                    owner, UnderwaterGunHands.MAIN_HAND, stack, EMPTY));
            assertSame(stack, UnderwaterGunHands.projectRaw(
                    owner, UnderwaterGunHands.OFF_HAND, stack, EMPTY));
        } finally {
            UnderwaterGunHands.exitScope(scope);
        }
    }

    @Test
    void exceptionPathRestoresScopeWhenFinallyRuns() {
        Object owner = new Object();
        Object stack = new Object();
        UnderwaterGunHands.Scope scope = null;
        try {
            scope = UnderwaterGunHands.enterScope(owner, UnderwaterGunHands.MAIN_HAND);
            throw new IllegalStateException("simulated failure inside an action scope");
        } catch (IllegalStateException expected) {
            assertEquals("simulated failure inside an action scope", expected.getMessage());
        } finally {
            UnderwaterGunHands.exitScope(scope);
        }

        assertSame(stack, UnderwaterGunHands.projectRaw(
                owner, UnderwaterGunHands.MAIN_HAND, stack, EMPTY));
    }

    @Test
    void outOfOrderExitKeepsTheRemainingScopeChain() {
        Object owner = new Object();
        Object stack = new Object();

        UnderwaterGunHands.Scope outer = UnderwaterGunHands.enterScope(owner, UnderwaterGunHands.MAIN_HAND);
        UnderwaterGunHands.Scope inner = UnderwaterGunHands.enterScope(owner, UnderwaterGunHands.OFF_HAND);
        try {
            // 模拟异常清理时先摘外层：只摘目标那一层，内层作用域仍然有效。
            UnderwaterGunHands.exitScope(outer);
            assertSame(EMPTY, UnderwaterGunHands.projectRaw(
                    owner, UnderwaterGunHands.OFF_HAND, stack, EMPTY));
            assertSame(stack, UnderwaterGunHands.projectRaw(
                    owner, UnderwaterGunHands.MAIN_HAND, stack, EMPTY));
        } finally {
            UnderwaterGunHands.exitScope(inner);
        }
    }

    private static UnderwaterGunHands.Scope current() {
        return UnderwaterGunHands.currentScope();
    }
}
