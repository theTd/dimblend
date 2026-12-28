package dimblend.experience.compat.create;

/**
 * 离合器 BE（{@code ClutchBlockEntity} 及其子类 {@code InvertedClutchBlockEntity}）的
 * 转速不匹配拒绝耦合状态访问口。由 {@code ClutchBlockEntityMixin} 实现（接口在普通包，
 * 不在 mixin 包内，符合 Mixin 纪律）。
 */
public interface ClutchCouplingAccessor {

    boolean dimblend$isCouplingRejected();

    void dimblend$setCouplingRejected(boolean rejected);

    int dimblend$getRejectTicks();

    void dimblend$setRejectTicks(int ticks);
}