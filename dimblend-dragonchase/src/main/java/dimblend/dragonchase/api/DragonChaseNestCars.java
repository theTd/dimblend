package dimblend.dragonchase.api;

import dimblend.dragonchase.carriage.CarRegistry;
import dimblend.dragonchase.structure.CarKind;
import java.util.UUID;
import net.minecraft.server.level.ServerLevel;
import org.jetbrains.annotations.Nullable;

/**
 * 龙巢车厢查询：跨模块（如 {@code dimblend-experience} 的自动车钩免限速）判断一个 Sable
 * sub-level 是否仍是存活的龙巢车厢。
 *
 * <p>只把收口放在 {@code .api} 包内，外部模块不引用 {@link CarRegistry}/{@link CarKind} 等内部类型。
 * 判定口径：{@code record != null && !record.removed && record.kind == CarKind.NEST}；
 * {@code dissolving} 中的龙巢仍是龙巢（{@code dissolvePhase} 不参与判定）。
 *
 * <p>仅服务端可调用（{@link CarRegistry#get(ServerLevel)} 是服务端 SavedData）；
 * 不读取区块、不加载区块。
 */
public final class DragonChaseNestCars {

    /** {@code level} 的车辆登记表里 {@code subLevelId} 是否是未移除的龙巢车厢。 */
    public static boolean isNest(ServerLevel level, @Nullable UUID subLevelId) {
        if (level == null || subLevelId == null) {
            return false;
        }
        return isNest(CarRegistry.get(level), subLevelId);
    }

    /** 登记表层重载：无关卡单测与已持有 {@link CarRegistry} 的调用方使用。 */
    public static boolean isNest(@Nullable CarRegistry registry, @Nullable UUID subLevelId) {
        if (registry == null || subLevelId == null) {
            return false;
        }
        CarRegistry.Car record = registry.find(subLevelId);
        return record != null && !record.removed && record.kind == CarKind.NEST;
    }

    private DragonChaseNestCars() {
    }
}