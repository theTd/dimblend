package dimblend.blocks.compat.rail;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import java.util.ConcurrentModificationException;
import java.util.Iterator;
import java.util.List;
import java.util.UUID;
import java.util.function.Function;

import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;

/**
 * {@link TrainTubeSable} 跨车厢挂接判定的回归测试。
 *
 * <p>用户缺陷：加压管道用扳手跨车厢连接时，<b>正确</b>的端点没有任何反馈、也连不上，错误端点反而有提示。
 * 根因是 {@code BlockEntitySubLevelActor#sable$getConnectionDependencies()} 的默认实现返回 {@code null}
 * （车厢上大量方块实体——消防水枪/水带、simurail 的 {@code GangwayJoint}、各类 Create 兼容 actor——
 * 都没覆写它；Sable 自己的 {@code SubLevelHelper} 明确写了 {@code if (dependencies == null) continue;}），
 * 旧实现直接 for-each 这个 null 值抛 NPE，异常逃出 {@code onWrenched}，于是"建链成功"和红色拒绝提示
 * 两条分支都没跑到，玩家看到的就是毫无反馈。</p>
 *
 * <p>本测试不构造 {@code SubLevel} / {@code ServerLevel}：判定内核 {@code dependenciesContainTarget} 的
 * actor 类型与依赖元素类型都是类型参数，直接喂 stub actor + UUID 即可（{@code SubLevel} 是抽象类且构造要
 * 带 plot 容器的 {@code Level}，单测里造不出来；硬造还会触发 MC 静态初始化）。</p>
 */
class TrainTubeSableCouplingTest {

    /**
     * 测试用 actor：{@code ids} 可以为 {@code null}（= 接口默认实现"我没有依赖"），
     * 也可以让取依赖那一步直接抛 {@code failure}（{@code null} = 不抛；模拟上游
     * {@code AutomaticCouplerBlockEntity} 的 {@code List.of(null)} 及其它第三方实现抛出的
     * {@code IllegalStateException} / {@code IllegalArgumentException}）。
     */
    private record Actor(List<UUID> ids, RuntimeException failure) {

        static Actor none() {
            return new Actor(null, null);
        }

        static Actor empty() {
            return new Actor(List.of(), null);
        }

        static Actor broken() {
            return new Actor(null, new NullPointerException("List.of(null)"));
        }

        static Actor brokenWith(RuntimeException failure) {
            return new Actor(null, failure);
        }

        /** 允许混入 {@code null} 元素（有的上游用可变集合登记依赖）。 */
        static Actor dependsOn(UUID... targets) {
            return new Actor(Arrays.asList(targets), null);
        }

        List<UUID> deps() {
            if (this.failure != null) {
                throw this.failure;
            }
            return this.ids;
        }
    }

    private static boolean anyDependsOn(@Nullable Iterable<Actor> actors, @Nullable UUID targetId) {
        return TrainTubeSable.<Actor, UUID>dependenciesContainTarget(actors, targetId, Actor::deps,
                Function.identity());
    }

    private static UUID uuid() {
        return UUID.randomUUID();
    }

    // ------------------------------------------------------------------ 精确回归用例

    @Test
    void actorReturningNullDependenciesBeforeCoupledActorStillMatches() {
        // 缺陷现场：车厢上先枚举到一个没覆写 sable$getConnectionDependencies() 的方块实体（返回 null），
        // 后面才是登记了依赖的自动车钩。旧实现第一下就 NPE，判定永远走不到第二项。
        UUID target = uuid();
        assertTrue(anyDependsOn(List.of(Actor.none(), Actor.dependsOn(target)), target),
                "返回 null 的 actor 必须被跳过，且后面的直接挂接 actor 仍要判定为 true");
    }

    @Test
    void actorThrowingOnAccessBeforeCoupledActorIsSkipped() {
        // 上游 AutomaticCouplerBlockEntity 对"对端子层级已卸载/已删除"的伙伴写 List.of(subLevel==null)，
        // 取依赖这一步就抛 NPE（dimblend-dev §8.42）。
        UUID target = uuid();
        assertTrue(anyDependsOn(List.of(Actor.broken(), Actor.dependsOn(target)), target),
                "抛 NPE 的坏 actor 必须就地兜住，不能中断整个挂接判定");
        // 只有坏 actor 时也不能炸，只能是"没判定到"
        assertFalse(anyDependsOn(List.of(Actor.broken()), target));
    }

    /**
     * B2 的加固：任何 {@code RuntimeException}（不只 NPE）都必须就地兜住。
     *
     * <p>旧实现只 catch {@code NullPointerException}：一个抛 {@code IllegalStateException} 的第三方 actor
     * 会让异常逃出 {@code onWrenched}，被 {@code ServerPacketListener#onPacketError} 静默吞掉，
     * 玩家看到的就是"正确位置右键毫无反应"；同一段代码还在每 tick 复核路径上，会真的打崩服务器 tick。</p>
     */
    @Test
    void anyRuntimeExceptionFromAActorIsContainedAndTheRestStillCounts() {
        UUID target = uuid();
        assertTrue(anyDependsOn(List.of(
                Actor.brokenWith(new IllegalStateException("third-party actor went bad")),
                Actor.brokenWith(new IllegalArgumentException("bad dependency table")),
                Actor.brokenWith(new UnsupportedOperationException("immutable?")),
                Actor.dependsOn(target)), target),
                "非 NPE 的 RuntimeException 也必须只跳过该 actor，后面的直接挂接仍要判定为 true");
        assertFalse(anyDependsOn(List.of(
                Actor.brokenWith(new IllegalStateException("only broken actors"))), target));
    }

    // ------------------------------------------------------------------ 退化输入

    @Test
    void allActorsWithoutDependenciesReturnsFalse() {
        UUID target = uuid();
        assertFalse(anyDependsOn(List.of(Actor.none(), Actor.none(), Actor.empty()), target));
        assertFalse(anyDependsOn(List.of(Actor.empty()), target));
        assertFalse(anyDependsOn(List.of(), target));
    }

    @Test
    void nullElementsInsideDependencyIterableAreSkipped() {
        UUID target = uuid();
        assertTrue(anyDependsOn(List.of(Actor.dependsOn(null, uuid(), target)), target),
                "依赖集合里的 null 元素要跳过，后面的命中项仍要生效");
        assertFalse(anyDependsOn(List.of(Actor.dependsOn(null, null)), target));
    }

    @Test
    void brokenActorListIsContained() {
        // 枚举器本身坏了（Iterable#iterator 就抛 / 迭代期间集合被并发修改）：只能判"没挂接"
        Iterable<Actor> exploding = () -> new Iterator<>() {
            @Override
            public boolean hasNext() {
                throw new ConcurrentModificationException("actor list mutated during iteration");
            }

            @Override
            public Actor next() {
                throw new IllegalStateException("unreachable");
            }
        };
        assertFalse(anyDependsOn(exploding, uuid()));
    }

    @Test
    void actorIteratingCollectivelyIsStillReadable() {
        // 正向对照：同形状的"作者自己实现的 Iterable"（非 List）也必须能正常命中
        UUID target = uuid();
        Iterable<Actor> custom = () -> List.of(Actor.none(), Actor.dependsOn(target)).iterator();
        assertTrue(anyDependsOn(custom, target));
    }

    @Test
    void nullActorsIterableReturnsFalse() {
        assertFalse(anyDependsOn(null, uuid()));
    }

    @Test
    void nullActorEntriesAreSkipped() {
        UUID target = uuid();
        assertTrue(anyDependsOn(Arrays.asList(null, Actor.none(), Actor.dependsOn(target)), target),
                "列表里的 null actor 要跳过，不能当致命错误");
        assertFalse(anyDependsOn(Arrays.asList(null, (Actor) null), target));
    }

    @Test
    void nullTargetIdReturnsFalse() {
        // 目标子层级还没 setUniqueId（SubLevel#uniqueId 字段初值就是 null）时按"没有目标"处理
        assertFalse(anyDependsOn(List.of(Actor.dependsOn(uuid())), null));
    }

    // ------------------------------------------------------------------ 判定语义

    @Test
    void matchIsByUuidValueNotByInstanceIdentity() {
        // 依赖登记的是同一个子层级 id 的另一个 UUID 实例：必须按 equals 命中
        UUID registered = UUID.fromString("6f1c8c1e-0d9a-4b4e-8f5e-2b0c9d7a1e33");
        UUID target = UUID.fromString("6f1c8c1e-0d9a-4b4e-8f5e-2b0c9d7a1e33");
        assertTrue(anyDependsOn(List.of(Actor.dependsOn(registered)), target));
    }

    @Test
    void unrelatedDependencyDoesNotMatch() {
        assertFalse(anyDependsOn(List.of(Actor.dependsOn(uuid(), uuid())), uuid()));
    }
}
