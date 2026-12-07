package dimblend.experience.compat.cdg;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

import net.minecraft.core.BlockPos;

/**
 * {@link HugeEngineShaftOwnership} 的判定口径（2026-12-07「一格曲轴最多 1 台巨型机」需求）。
 *
 * <p>覆盖六类场景：单台正常、第 2 台被拒、旧存档 4 台读入裁剪到 1 台、原 owner 拆除后
 * 第 2 台接管、两台都空闲时的确定性单主、相邻不同格曲轴互不干扰；另补 remove() 时
 * 「方块已拆、自己还在登记表首位」与陈旧条目/空条目两类边界。</p>
 */
class HugeEngineShaftOwnershipTest {

    /** 四台围着同一格曲轴（逻辑上的）巨型机；坐标只用于区分身份。 */
    private static final BlockPos E1 = new BlockPos(10, 64, 8);
    private static final BlockPos E2 = new BlockPos(10, 64, 12);
    private static final BlockPos E3 = new BlockPos(10, 66, 10);
    private static final BlockPos E4 = new BlockPos(10, 62, 10);

    private static HugeEngineShaftOwnership.OwnerProbe valid(Set<BlockPos> validPositions) {
        return pos -> pos != null && validPositions.contains(pos);
    }

    @Test
    void singleEngineOwnsAndRegisters() {
        List<BlockPos> owners = List.of();
        assertTrue(HugeEngineShaftOwnership.mayOwn(owners, valid(Set.of()), E1, true),
                "空表 + 自己是连杆主方向 → 接入");
        assertFalse(HugeEngineShaftOwnership.mayOwn(owners, valid(Set.of()), E2, false),
                "空表 + 不是主方向 → 不接入（确定性单主）");
        assertTrue(HugeEngineShaftOwnership.mayRegister(owners, valid(Set.of()), E1),
                "空表任何一台都可以登记（先到先得）");
    }

    @Test
    void secondEngineIsRejectedWhileOwnerExists() {
        List<BlockPos> owners = List.of(E1);
        assertTrue(HugeEngineShaftOwnership.mayOwn(owners, valid(Set.of(E1)), E1, false),
                "owner 本人即便不是主方向也继续认领");
        assertFalse(HugeEngineShaftOwnership.mayOwn(owners, valid(Set.of(E1)), E2, true),
                "第 2 台即便是主方向也必须被拒");
        assertTrue(HugeEngineShaftOwnership.mayRegister(owners, valid(Set.of(E1)), E1),
                "同一台机的例行刷新放行");
        assertFalse(HugeEngineShaftOwnership.mayRegister(owners, valid(Set.of(E1)), E2),
                "曲轴侧硬不变量：第二台写不进登记表");
    }

    @Test
    void oldSaveWithFourEnginesKeepsExactlyFirstValid() {
        List<BlockPos> owners = List.of(E1, E2, E3, E4);
        Set<BlockPos> validAll = Set.of(E1, E2, E3, E4);
        assertEquals(0, HugeEngineShaftOwnership.firstValidOwnerIndex(owners, valid(validAll)),
                "旧存档 4 台共轴：保留第一条");

        // 裁剪结果 = [engines.get(keep)]
        List<BlockPos> trimmed = trim(owners, valid(validAll));
        assertEquals(1, trimmed.size(), "裁剪后只剩 1 台");
        assertEquals(E1, trimmed.get(0));

        assertFalse(HugeEngineShaftOwnership.mayOwn(owners, valid(validAll), E2, true),
                "第 2/3/4 台全部被拒（主方向也不行）");
        assertFalse(HugeEngineShaftOwnership.mayOwn(owners, valid(validAll), E4, false));
        assertTrue(HugeEngineShaftOwnership.mayRegister(owners, valid(validAll), E1));
        assertFalse(HugeEngineShaftOwnership.mayRegister(owners, valid(validAll), E3));
    }

    @Test
    void staleHeadIsSkippedSoSecondEngineTakesOverAfterOwnerRemoval() {
        // A 拆掉后登记表还留着陈旧条目，B 才是有效 owner
        List<BlockPos> owners = List.of(E1, E2);
        assertEquals(1, HugeEngineShaftOwnership.firstValidOwnerIndex(owners, valid(Set.of(E2))));
        assertTrue(HugeEngineShaftOwnership.mayOwn(owners, valid(Set.of(E2)), E2, false),
                "原 owner 拆除后第 2 台自动接管（不看主方向）");
        assertFalse(HugeEngineShaftOwnership.mayOwn(owners, valid(Set.of(E2)), E3, true),
                "接管之后第 3 台仍被拒");
        assertTrue(HugeEngineShaftOwnership.mayRegister(owners, valid(Set.of(E2)), E2));
        assertFalse(HugeEngineShaftOwnership.mayRegister(owners, valid(Set.of(E2)), E3));

        // 本机就是陈旧条目本人（remove() 路径）仍须认领，好让自己清掉登记
        assertTrue(HugeEngineShaftOwnership.mayOwn(List.of(E1), valid(Set.of()), E1, false),
                "方块已拆的 owner 调 remove() 时不得被自己的有效性判定挡住");
    }

    @Test
    void bothEnginesIdleGetsDeterministicSinglePrimary() {
        // 两台都没加油 / 还没开机：登记表为空，只能靠 isEngineForConnectorDisplay 的固定方向顺序
        List<BlockPos> owners = List.of();
        assertTrue(HugeEngineShaftOwnership.mayOwn(owners, valid(Set.of()), E1, true));
        assertFalse(HugeEngineShaftOwnership.mayOwn(owners, valid(Set.of()), E3, false));
        assertTrue(HugeEngineShaftOwnership.mayOwn(owners, valid(Set.of()), E3, true),
                "主方向由上游方法裁决：它说是谁就是谁（这里换个方向验证同一条路径）");
    }

    @Test
    void staleOnlyRegistryBehavesLikeFree() {
        List<BlockPos> owners = List.of(E1);
        assertTrue(HugeEngineShaftOwnership.mayOwn(owners, valid(Set.of()), E2, true),
                "表里只剩陈旧条目 → 等效空表，主方向可接管");
        assertFalse(HugeEngineShaftOwnership.mayOwn(owners, valid(Set.of()), E2, false));
        assertTrue(HugeEngineShaftOwnership.mayRegister(owners, valid(Set.of()), E2));
    }

    @Test
    void adjacentShaftsAreIndependent() {
        // 两格不同的曲轴各有各的登记表：外面的 owner 不影响本格
        assertTrue(HugeEngineShaftOwnership.mayOwn(List.of(E1), valid(Set.of(E1)), E1, false));
        assertTrue(HugeEngineShaftOwnership.mayOwn(List.of(E2), valid(Set.of(E2)), E2, false),
                "相邻不同格曲轴各自接 1 台，互不查询对方的表");
        assertFalse(HugeEngineShaftOwnership.mayOwn(List.of(E1), valid(Set.of(E1)), E2, false),
                "别格曲轴的 owner 不能拿来认领本格");
    }

    @Test
    void nullAndEmptyListsAreSafe() {
        assertEquals(-1, HugeEngineShaftOwnership.firstValidOwnerIndex(List.of(), valid(Set.of())));
        List<BlockPos> withNull = new ArrayList<>();
        withNull.add(null);
        withNull.add(E1);
        assertEquals(1, HugeEngineShaftOwnership.firstValidOwnerIndex(withNull, valid(Set.of(E1))),
                "null 占位跳过但不改下标对齐");
        assertTrue(HugeEngineShaftOwnership.mayOwn(withNull, valid(Set.of(E1)), E1, false));

        // 全 null / 全陈旧 → 无有效 owner
        List<BlockPos> allNull = new ArrayList<>();
        allNull.add(null);
        allNull.add(null);
        assertEquals(-1, HugeEngineShaftOwnership.firstValidOwnerIndex(allNull, valid(Set.of())));
    }

    @Test
    void maxOwnersIsOne() {
        assertEquals(1, HugeEngineShaftOwnership.MAX_OWNERS);
    }

    /** 模拟曲轴侧裁剪：保留第一条有效，其余全丢；无有效则清空。 */
    private static List<BlockPos> trim(List<BlockPos> owners, HugeEngineShaftOwnership.OwnerProbe probe) {
        int keep = HugeEngineShaftOwnership.firstValidOwnerIndex(owners, probe);
        if (keep < 0) {
            return List.of();
        }
        return List.of(owners.get(keep));
    }
}
