package dimblend.experience.compat.cca;

/**
 * 交流发电机再生制动运行态访问口（2026-12-28，Item 8）。位于普通 compat 包（不在 mixin 包）。
 */
public interface AlternatorRegenAccess {

    boolean dimblend$isBogeyMounted();

    boolean dimblend$isRegenActive();

    float dimblend$getRegenRpm();

    double dimblend$getBogeySpeedMs();

    /** 客户端包回写（只更新展示态字段，不驱动服务端逻辑）。 */
    void dimblend$applyRegenClientSync(boolean mounted, boolean active, float rpm, double bogeySpeedMs);
}