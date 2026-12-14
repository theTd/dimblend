package dimblend.blocks.compat.create.filter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import com.google.common.collect.HashMultimap;
import com.google.common.collect.Multimap;

import net.minecraft.SharedConstants;
import net.minecraft.core.RegistryAccess;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.Ingredient;
import net.neoforged.fml.loading.LoadingModList;

/**
 * 缝纫台（{@code cold_sweat:sewing_table}）的隔热材料采集。
 *
 * <p>两条硬口径：① 只认 {@code ConfigSettings.INSULATION_ITEMS} 里的物品本身（用户锁定
 * {@code insulators_only}），去重、去空气；② 没装 ColdSweat 时整条路径必须安静地返回空表——
 * 类里不许出现任何 ColdSweat 类型，否则专用服务端一碰就 {@code NoClassDefFoundError}。</p>
 */
class SewingTableInsulationTest {

    @BeforeAll
    static void bootstrapRegistries() {
        if (LoadingModList.get() == null) {
            LoadingModList.of(List.of(), List.of(), List.of(), List.of(), Map.of());
        }
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    /** 同一物品因为多套 InsulatorData 重复出现时只留一条；空气直接丢；顺序按首次出现。 */
    @Test
    void toIngredientsDropsAirAndDuplicatesKeepingOrder() {
        List<Ingredient> out = SewingTableInsulation.toIngredients(
                List.of(Items.STRING, Items.AIR, Items.STRING, Items.LEATHER));

        assertEquals(2, out.size());
        assertEquals(Items.STRING, out.get(0).getItems()[0].getItem());
        assertEquals(Items.LEATHER, out.get(1).getItems()[0].getItem());
    }

    /** 空集合 / 全空气都要折叠成空表（调用方靠空表提示"没有可采集的配方"）。 */
    @Test
    void toIngredientsOfEmptyOrAirOnlyIsEmpty() {
        assertTrue(SewingTableInsulation.toIngredients(List.<Item>of()).isEmpty());
        assertTrue(SewingTableInsulation.toIngredients(List.of(Items.AIR)).isEmpty());
    }

    /** 单测 JVM 里没有 ColdSweat：必须在 {@code ModList} 这层就挡住，一个反射都不做。 */
    @Test
    void collectIsEmptyWhenColdSweatIsAbsent() {
        assertFalse(SewingTableInsulation.available(), "单测进程不加载整合包模组");
        assertTrue(SewingTableInsulation.collect(null).isEmpty());
        assertTrue(SewingTableInsulation.collect(null).isEmpty(), "重复调用同样安静，不缓存脏状态");
    }

    /**
     * {@code DynamicHolder} 协议（用同形状的桩复刻，ColdSweat 不在场也能钉）：
     * 无参 {@code get()} → {@code Multimap#keySet()} → 只留 {@code Item} 键 → 去重。
     */
    @Test
    void holderIsReadThroughNoArgGetAndMultimapKeySet() {
        Multimap<Item, Integer> insulation = HashMultimap.create();
        insulation.put(Items.STRING, 1);
        insulation.put(Items.STRING, 2);
        insulation.put(Items.LEATHER, 1);

        List<Ingredient> out = SewingTableInsulation.fromHolder(new NoArgHolder(insulation), null);

        assertEquals(2, out.size(), "同一物品的两套 InsulatorData 只算一条");
        // HashMultimap 的 keySet 不保序，只能按集合比
        Set<Item> items = new HashSet<>();
        for (Ingredient ingredient : out) {
            items.add(ingredient.getItems()[0].getItem());
        }
        assertEquals(Set.of(Items.STRING, Items.LEATHER), items);
    }

    /** 无参 {@code get()} 抛"需要注册表"时，要能用 {@code get(RegistryAccess)} 再读一次。 */
    @Test
    void holderIsReadThroughRegistryAccessWhenNoArgGetRefuses() {
        Multimap<Item, Integer> insulation = HashMultimap.create();
        insulation.put(Items.PHANTOM_MEMBRANE, 1);

        List<Ingredient> out = SewingTableInsulation.fromHolder(
                new RegistryOnlyHolder(insulation), RegistryAccess.EMPTY);

        assertEquals(1, out.size());
        assertEquals(Items.PHANTOM_MEMBRANE, out.get(0).getItems()[0].getItem());
    }

    /** 两条路都读不到（没有 RegistryAccess 可退）时必须返回空表，不把异常抛给右键流程。 */
    @Test
    void holderThatOnlyWorksWithRegistryIsEmptyWithoutOne() {
        Multimap<Item, Integer> insulation = HashMultimap.create();
        insulation.put(Items.PHANTOM_MEMBRANE, 1);

        assertTrue(SewingTableInsulation.fromHolder(new RegistryOnlyHolder(insulation), null).isEmpty());
        assertTrue(SewingTableInsulation.fromHolder(null, null).isEmpty());
    }

    // ------------------------------------------------------------------ 同形状桩

    /** 对应 {@code DynamicHolder} 的常规形态：公开无参 {@code get()}。 */
    static final class NoArgHolder {

        private final Multimap<Item, Integer> value;

        NoArgHolder(Multimap<Item, Integer> value) {
            this.value = value;
        }

        public Multimap<Item, Integer> get() {
            return this.value;
        }
    }

    /** 对应"必须带 RegistryAccess 才能取值"的形态：无参 {@code get()} 直接抛。 */
    static final class RegistryOnlyHolder {

        private final Multimap<Item, Integer> value;

        RegistryOnlyHolder(Multimap<Item, Integer> value) {
            this.value = value;
        }

        public Multimap<Item, Integer> get() {
            throw new IllegalStateException("needs registry access");
        }

        public Multimap<Item, Integer> get(RegistryAccess registries) {
            return this.value;
        }
    }
}
