package dimblend.experience.compat.coldsweat;

import org.jetbrains.annotations.Nullable;

/**
 * 挂接在 Cold Sweat {@code HearthBlockEntity} 上的泵驱集中温控状态接口（供锅炉/冷冻盒使用）。
 *
 * <p>位于正常包下而非 mixin 包，遵守仓库 Mixin 结构纪律。</p>
 */
public interface PumpDrivenHvacAccess {

    /** 当前是否处于「强加载 Sable + 背对高压水泵」驱动的虚拟烟囱模式（服务端权威计算，同步到客户端）。 */
    boolean dimblend$isPumpAttached();

    void dimblend$setPumpAttached(boolean attached);

    /** 本机当前在所有关联管道分量上实际驱动的出风口份额（仅服务端维护，供 Q5 耗燃策略判定）。 */
    int dimblend$getServedVentCount();

    void dimblend$setServedVentCount(int vents);

    /** 服务端刷新本机是否处于泵驱模式，必要时同步状态并更新邻接红石连接。 */
    void dimblend$refreshPumpAttachment();

    static boolean isPumpAttached(@Nullable Object blockEntity) {
        return blockEntity instanceof PumpDrivenHvacAccess access && access.dimblend$isPumpAttached();
    }
}
