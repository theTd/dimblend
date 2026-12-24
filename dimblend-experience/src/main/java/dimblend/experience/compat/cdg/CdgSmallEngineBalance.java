package dimblend.experience.compat.cdg;

import com.jesz.createdieselgenerators.fuel_type.FuelType.PerEngineProperties;
import javax.annotation.Nullable;

/**
 * 最小柴油引擎（{@code diesel_engine}）的出力口径：任何燃料下，最大应力 / 最高转速 / 燃烧速率
 * 都是单台模块柴油引擎（{@code large_diesel_engine}）的一半。
 *
 * <p>总是从 {@code modular} 推导，不从 {@code normal} 折算：FuelType 的 CODEC / NCODEC 用
 * {@code normal()} 取值下发给客户端，客户端再读一次仍得到同一个结果，不会被折半两次。</p>
 *
 * <p>涡轮增压器在引擎侧（{@code EngineUpgrades}）另乘倍率，与这里互不影响。</p>
 */
public final class CdgSmallEngineBalance {

    /** 相对单台模块柴油引擎的比例。 */
    public static final float RATIO = 0.5F;

    private CdgSmallEngineBalance() {
    }

    public static float halfSpeed(float modularSpeed) {
        return modularSpeed * RATIO;
    }

    public static float halfStrength(float modularStrength) {
        return modularStrength * RATIO;
    }

    /** burn 是消耗量（mB/t），减半即更省油。 */
    public static float halfBurnRate(float modularBurnRate) {
        return modularBurnRate * RATIO;
    }

    /** 最小柴油引擎的额定值；{@code modular} 缺失时保留 CDG 原值。 */
    @Nullable
    public static PerEngineProperties smallEngine(@Nullable PerEngineProperties original,
            @Nullable PerEngineProperties modular) {
        if (modular == null) {
            return original;
        }
        return new PerEngineProperties(halfSpeed(modular.speed()), halfStrength(modular.strength()),
                halfBurnRate(modular.burn()));
    }
}
