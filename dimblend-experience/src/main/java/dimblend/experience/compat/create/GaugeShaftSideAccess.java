package dimblend.experience.compat.create;

/**
 * 挂在 Create {@code GaugeBlockEntity} 上的单端半轴访问接口（放在普通包，避免 mixin 包跨包引用违纪）。
 */
public interface GaugeShaftSideAccess {

    boolean dimblend$isShaftNegative();

    void dimblend$setShaftNegative(boolean negative);

    boolean dimblend$isShaftSideResolved();

    void dimblend$setShaftSideResolved(boolean resolved);
}
