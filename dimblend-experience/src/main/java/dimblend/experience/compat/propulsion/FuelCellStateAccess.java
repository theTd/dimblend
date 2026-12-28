package dimblend.experience.compat.propulsion;

/**
 * 燃料电池（{@code createpropulsion:coral_generator}）运行态访问口（2026-12-28，Item 7）。
 * 位于普通 compat 包（不在 mixin 包），供 ColdSweat 热源门控、护目镜与测试引用。
 */
public interface FuelCellStateAccess {

    /** 本 tick 或最近 2 tick 内是否在烧燃料（同步到客户端，用于护目镜/热源/烟）。 */
    boolean dimblend$isFuelCellActive();

    /** 当前激活产电速率（FE/s，0 表示未激活）。 */
    double dimblend$getActiveFePerSec();

    /** 内部储电（FE）。 */
    int dimblend$getEnergyStoredFe();

    /** 当前油箱存量（mB，上限 1000）。 */
    int dimblend$getFuelAmountMb();

    /** 当前油箱流体是否是合法 CDG 燃料。 */
    boolean dimblend$hasValidFuel();
}