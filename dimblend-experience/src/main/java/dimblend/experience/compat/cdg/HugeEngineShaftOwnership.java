package dimblend.experience.compat.cdg;

import java.util.List;
import java.util.Objects;

import net.minecraft.core.BlockPos;

/**
 * 巨型柴油机「一格曲轴只允许一台出力」的纯逻辑归属规则（2026-12-07 需求）。
 *
 * <p><b>上游事实</b>（CDG 1.21.1-1.3.15 反编译逐条核对）：{@code PoweredEngineShaftBlockEntity}
 * 用 {@code engines} 登记表把同一格曲轴上的所有巨型机累加起来——
 * {@code update()} 取各机转速的 <b>最大值</b>，{@code calculateAddedStressCapacity()} 把各机容量
 * <b>求和</b>（应力凭空变多）、{@code tick()} 里每台机各扣各的油、渲染端每台机都画连杆，
 * 于是「同格曲轴叠 2–4 台」= 超线性产能 + 重复油耗。本规则把登记表收敛到最多一条。</p>
 *
 * <p><b>归属口径</b>（与用户确认的实现要点一一对应）：
 * <ol>
 * <li><b>已有 owner</b>：登记表里第一条仍然有效的引擎就是唯一 owner，其余一律不得接入。
 * 「有效」= 该格仍是 {@code HugeDieselEngineBlock} 且 {@code FACING} 仍指向这格曲轴；
 * 陈旧条目（机器已拆、被扳手转走）不算，也不阻塞新引擎。</li>
 * <li><b>无人占用</b>（例如两台机都还没加油、或先摆两台再放曲轴）：只有
 * {@code isEngineForConnectorDisplay} 判定为「连杆展示主方向」的那一台可以接入，其余 3 面返回 null。
 * 上游这个方法本身就是按 <b>固定方向顺序</b> 取第一个命中的引擎，所以判定确定、不会两台同时抢到。</li>
 * <li><b>拆除中的自己</b>：{@code BlockEntity#remove()} 也调 {@code getShaft()}，而那时方块可能
 * 已经是空气——只要自己还排在登记表第一位，就必须继续认领，否则这台机永远清不掉自己的登记。</li>
 * </ol></p>
 *
 * <p><b>为什么是「先到先得」而不是「永远认主方向」</b>：玩家先放 A（非主方向）并开机，A 就是 owner；
 * 之后放 B（主方向）只会在 A 停机/拆除、且 B 成为当时唯一引擎后才接管。这样既满足
 * 「最多 1 台出力」，也不会出现「停机的一台占着位置、另一台永远点不着」的死锁。</p>
 *
 * <p>本类只做判定，不碰任何方块实体状态：引擎侧只允许清 {@code target} 缓存，
 * 登记表的裁剪全部在曲轴侧完成（见 {@code PoweredEngineShaftSingleEngineMixin}）。</p>
 */
public final class HugeEngineShaftOwnership {

    /** 同格曲轴最多允许的出力引擎数。 */
    public static final int MAX_OWNERS = 1;

    /** 判断某个登记位是否仍是「朝向本格曲轴」的有效巨型机；实现侧按方块状态核对。 */
    @FunctionalInterface
    public interface OwnerProbe {
        boolean isValid(BlockPos ownerPos);
    }

    private HugeEngineShaftOwnership() {
    }

    /**
     * 登记表里第一条有效 owner 的下标；空表、全陈旧返回 {@code -1}。
     *
     * <p>曲轴侧用它决定「保留哪一条、丢掉其余」：{@code keep < 0} 清空，否则只留
     * {@code engines.get(keep)}。引擎侧用它判断自己是不是当前唯一 owner。</p>
     */
    public static int firstValidOwnerIndex(List<BlockPos> owners, OwnerProbe probe) {
        Objects.requireNonNull(owners, "owners");
        Objects.requireNonNull(probe, "probe");
        for (int i = 0; i < owners.size(); i++) {
            BlockPos owner = owners.get(i);
            if (owner != null && probe.isValid(owner)) {
                return i;
            }
        }
        return -1;
    }

    /**
     * 曲轴侧硬不变量：这次 {@code update} 能不能写进登记表。
     *
     * <p>空表、或全部条目都已陈旧 → 放行（谁先来谁登记）；已有有效 owner → 只认它自己
     * （同一台机的例行刷新仍然放行，保证转速变化能被写进去）。</p>
     */
    public static boolean mayRegister(List<BlockPos> owners, OwnerProbe probe, BlockPos arriving) {
        Objects.requireNonNull(arriving, "arriving");
        int ownerIndex = firstValidOwnerIndex(owners, probe);
        if (ownerIndex < 0) {
            return true;
        }
        return owners.get(ownerIndex).equals(arriving);
    }

    /**
     * 引擎侧归属：{@code getShaft()} 是否应该把这台机接到曲轴上。
     *
     * @param owners           曲轴当前登记表（可能是旧存档的多条，可能含 null）
     * @param probe            有效性探针
     * @param self             本机坐标
     * @param connectorPrimary 曲轴的 {@code isEngineForConnectorDisplay(self)} 结果，
     *                         即「四垂直方向里按固定顺序命中的那台」；只在无人占用时当裁判
     */
    public static boolean mayOwn(List<BlockPos> owners, OwnerProbe probe, BlockPos self, boolean connectorPrimary) {
        Objects.requireNonNull(self, "self");
        if (owners.isEmpty()) {
            return connectorPrimary;
        }
        BlockPos head = owners.get(0);
        if (head != null && head.equals(self)) {
            // 登记表第一位就是自己：即便方块已拆（remove() 路径）也继续认领，好让自己清登记。
            return true;
        }
        int ownerIndex = firstValidOwnerIndex(owners, probe);
        if (ownerIndex < 0) {
            // 表里只剩陈旧条目：等效于无人占用，按主方向裁判，等曲轴侧下一 tick 裁剪。
            return connectorPrimary;
        }
        return owners.get(ownerIndex).equals(self);
    }
}
