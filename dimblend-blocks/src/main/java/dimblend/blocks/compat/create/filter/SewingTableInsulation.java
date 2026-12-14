package dimblend.blocks.compat.create.filter;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import javax.annotation.Nullable;

import com.google.common.collect.Multimap;

import net.minecraft.core.RegistryAccess;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.Ingredient;
import net.neoforged.fml.ModList;

/**
 * ColdSweat 缝纫台（方块 {@code cold_sweat:sewing_table}）的素材采集。
 *
 * <p>缝纫台<b>没有配方表</b>：{@code RecipeManager} 里 0 条 {@code cold_sweat} 配方，既不注册
 * {@code RecipeType} 也不注册 {@code RecipeSerializer}；"什么能缝"完全由配置决定——
 * {@code ConfigSettings.INSULATION_ITEMS}（{@code DynamicHolder<Multimap<Item, InsulatorData>>}）。
 * 所以这里直接读那张表，<b>只采集隔热材料本身</b>（用户锁定 {@code insulators_only}：
 * 不外扩到盔甲本体、不猜"能被缝的衣服"）。</p>
 *
 * <p>字段与访问方式在 {@code ColdSweat-2.4.2.jar} 上核对过（javap）：</p>
 * <ul>
 *   <li>{@code com.momosoftworks.coldsweat.config.ConfigSettings#INSULATION_ITEMS}：
 *       {@code public static final DynamicHolder<Multimap<Item, InsulatorData>>}；</li>
 *   <li>它由 {@code ConfigSettings.addSyncedSetting(...)} → {@code DynamicHolder.createSynced(...)}
 *       建出来，{@code requireRegistries = false}，因此无参 {@code get()} 在专用服务端也安全
 *       （ColdSweat 自己的 {@code ItemInsulationManager} 在 common 包里就是这么读的）；
 *       真遇到将来改成 {@code ...WithRegistries} 的版本时，这里再退到 {@code get(RegistryAccess)}；</li>
 *   <li>{@code get()} 是懒加载：值为 null 时先跑 valueCreator（读默认配置）再 load 一遍，
 *       返回的 Multimap 不会为 null，但配置被配空时可以是空表。</li>
 * </ul>
 *
 * <p><b>可选模组隔离</b>：本类的方法签名里<b>没有任何 ColdSweat 类型</b>（全是 JDK / MC 类型），
 * 全程反射 + 先问 {@link ModList}；没装 ColdSweat 时 {@link #collect} 直接返回空表，
 * 既不会 {@code NoClassDefFoundError}，也不会因为加载本类而牵连 ColdSweat 的类。</p>
 */
final class SewingTableInsulation {

    /** ColdSweat 的 modId（{@code META-INF/neoforge.mods.toml} 里的 {@code modId="cold_sweat"}）。 */
    static final String MOD_ID = "cold_sweat";

    private static final String CONFIG_SETTINGS = "com.momosoftworks.coldsweat.config.ConfigSettings";
    private static final String INSULATION_ITEMS = "INSULATION_ITEMS";

    /**
     * 采集缝纫台能用的隔热材料。
     *
     * @param registries 采集时的注册表视图（{@code level.registryAccess()}）；只作为
     *                   {@code DynamicHolder#get(RegistryAccess)} 的退路，可以为 {@code null}
     * @return 单物品 {@link Ingredient} 清单；模组不在场 / 读不到 / 空表一律返回空表（调用方判空后提示）
     */
    static List<Ingredient> collect(@Nullable RegistryAccess registries) {
        if (!available()) {
            return List.of();
        }
        try {
            Field field = Class.forName(CONFIG_SETTINGS).getField(INSULATION_ITEMS);
            return fromHolder(field.get(null), registries);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
            // 模组不在场 / 版本对不上 / 配置读失败：这条站点当"没有可采集的配方"，不崩
            return List.of();
        }
    }

    /**
     * 把 {@code DynamicHolder<Multimap<Item, InsulatorData>>} 解析成素材清单。
     *
     * <p>拆出来是为了能在没有 ColdSweat 的单测里钉住这条协议：键集合必须来自
     * {@code Multimap#keySet()}，只有 {@code Item} 键算素材，同一物品多套
     * {@code InsulatorData} 只留一条。</p>
     */
    static List<Ingredient> fromHolder(@Nullable Object holder, @Nullable RegistryAccess registries) {
        if (holder == null) {
            return List.of();
        }
        List<Item> items = new ArrayList<>();
        for (Object key : keys(read(holder, registries))) {
            if (key instanceof Item item) {
                items.add(item);
            }
        }
        return toIngredients(items);
    }

    /**
     * {@code Item} 集合 → 去空、去空气、去重的单物品 {@link Ingredient} 清单（保序）。
     *
     * <p>纯逻辑，单测直接喂物品。去重必须在这里做：同一物品在 {@code Multimap} 里可能因为
     * 多套 {@code InsulatorData}（不同槽位/不同绝缘值）出现多次，而过滤器只需要"这个物品"。</p>
     */
    static List<Ingredient> toIngredients(Collection<Item> items) {
        Set<Item> unique = new LinkedHashSet<>();
        for (Item item : items) {
            if (item == null || item == Items.AIR) {
                continue;
            }
            unique.add(item);
        }
        List<Ingredient> out = new ArrayList<>(unique.size());
        for (Item item : unique) {
            out.add(Ingredient.of(item));
        }
        return out;
    }

    /** ColdSweat 是否在场；单测进程里 {@code ModList.get()} 为 null，按"不在场"处理。 */
    static boolean available() {
        ModList mods = ModList.get();
        return mods != null && mods.isLoaded(MOD_ID);
    }

    /** {@code DynamicHolder#get()}；它抛"需要 RegistryAccess"时退回 {@code get(RegistryAccess)}。 */
    @Nullable
    private static Object read(Object holder, @Nullable RegistryAccess registries) {
        try {
            return holder.getClass().getMethod("get").invoke(holder);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError withoutRegistry) {
            if (registries == null) {
                return null;
            }
            try {
                return holder.getClass().getMethod("get", RegistryAccess.class).invoke(holder, registries);
            } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
                return null;
            }
        }
    }

    /** 配置值的"物品键"集合：{@code Multimap#keySet()} / {@code Map#keySet()}，其余按反射试。 */
    private static Collection<?> keys(@Nullable Object value) {
        if (value == null) {
            return List.of();
        }
        if (value instanceof Multimap<?, ?> multimap) {
            return multimap.keySet();
        }
        if (value instanceof Map<?, ?> map) {
            return map.keySet();
        }
        try {
            Object keys = value.getClass().getMethod("keySet").invoke(value);
            return keys instanceof Collection<?> collection ? collection : List.of();
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
            return List.of();
        }
    }

    private SewingTableInsulation() {
    }
}
