package dimblend.experience.compat.simurail;

import dimblend.dragonchase.api.DragonChaseNestCars;
import java.util.UUID;
import net.minecraft.server.level.ServerLevel;
import net.neoforged.fml.ModList;

/**
 * 龙巢车厢查询的唯一接触点，只在 {@code dimblend_dragonchase} 存在时加载。
 *
 * <p>与本模块既有的 {@code DragonChaseTuningBridge}、{@code ChassisDragonSpawner} 同一惯例：
 * 只引用 {@code dimblend.dragonchase.api}，真正触达该 mod 类型的 {@link Holder} 只在
 * {@link #isNest} 通过 {@link ModList} 在场检查之后才解析，缺席时不会 {@code NoClassDefFoundError}。</p>
 *
 * <p>服务端专用：龙巢登记表是服务端 SavedData，客户端预测走 BE 同步来的免限速位。</p>
 */
final class DragonNestCouplerBridge {

    static final String MOD_ID = "dimblend_dragonchase";

    static boolean isNest(ServerLevel level, UUID subLevelId) {
        if (level == null || subLevelId == null || !ModList.get().isLoaded(MOD_ID)) {
            return false;
        }
        return Holder.isNest(level, subLevelId);
    }

    private DragonNestCouplerBridge() {
    }

    private static final class Holder {
        static boolean isNest(ServerLevel level, UUID subLevelId) {
            return DragonChaseNestCars.isNest(level, subLevelId);
        }

        private Holder() {
        }
    }
}