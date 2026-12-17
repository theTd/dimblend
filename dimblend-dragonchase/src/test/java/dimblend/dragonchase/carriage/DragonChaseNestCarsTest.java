package dimblend.dragonchase.carriage;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dimblend.dragonchase.api.DragonChaseNestCars;
import dimblend.dragonchase.structure.CarKind;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;

/**
 * {@link DragonChaseNestCars} 的判定口径：只有未移除的 {@link CarKind#NEST} 记录算龙巢车厢。
 * 放在 carriage 包内是为了复用包私有的 {@link CarRegistry} 构造/存档读取，不引入关卡。
 */
class DragonChaseNestCarsTest {

    @Test
    void recognizesOnlyLiveNestRecords() {
        CarRegistry registry = new CarRegistry();
        UUID nest = UUID.randomUUID();
        UUID removedNest = UUID.randomUUID();
        UUID brake = UUID.randomUUID();
        UUID crystal = UUID.randomUUID();
        registry.register(nest, CarKind.NEST);
        registry.register(removedNest, CarKind.NEST).removed = true;
        registry.register(brake, CarKind.BRAKE);
        registry.register(crystal, CarKind.CRYSTAL);

        assertTrue(DragonChaseNestCars.isNest(registry, nest));
        assertFalse(DragonChaseNestCars.isNest(registry, removedNest), "已移除的龙巢不再豁免");
        assertFalse(DragonChaseNestCars.isNest(registry, brake));
        assertFalse(DragonChaseNestCars.isNest(registry, crystal));
        assertFalse(DragonChaseNestCars.isNest(registry, UUID.randomUUID()), "未登记的子层级是玩家列车");
        assertFalse(DragonChaseNestCars.isNest(registry, null));
        assertFalse(DragonChaseNestCars.isNest((CarRegistry) null, nest));
    }

    @Test
    void removedNestSurvivesReloadSoAPurgedCarStopsExempting() {
        CarRegistry registry = new CarRegistry();
        UUID purged = UUID.randomUUID();
        UUID live = UUID.randomUUID();
        registry.register(purged, CarKind.NEST);
        registry.register(live, CarKind.NEST);
        registry.markPurged(java.util.Set.of(purged));

        CarRegistry loaded = CarRegistry.load(registry.save(new CompoundTag(), null));

        assertFalse(DragonChaseNestCars.isNest(loaded, purged));
        assertTrue(DragonChaseNestCars.isNest(loaded, live));
    }
}