package dimblend.blocks.compat.create.filter;

import dimblend.blocks.DimBlendBlocks;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Rarity;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.extensions.IMenuTypeExtension;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

/**
 * 配方过滤器（物品 + 数据组件 + 只读清单的菜单类型）的注册。
 *
 * <p>类内硬引用 Create 的 {@code ListFilterItem} 与 {@code FilterItemStack}，因此<b>只能</b>经
 * {@code DimBlendBlocks} 的 {@code ModList.isLoaded("create")} 守卫触达；无 Create 的环境下
 * 本类不会被加载，也就不会在类链接期炸 {@code NoClassDefFoundError}。</p>
 */
public final class RecipeFilterItems {

    public static final DeferredRegister.DataComponents DATA_COMPONENTS =
            DeferredRegister.createDataComponents(Registries.DATA_COMPONENT_TYPE, DimBlendBlocks.MODID);

    /** 采集结果挂在物品上；持久化 + 网络同步（槽位里也要能带着数据走）。 */
    public static final DeferredHolder<DataComponentType<?>, DataComponentType<RecipeFilterData>> RECIPE_FILTER_DATA =
            DATA_COMPONENTS.registerComponentType("recipe_filter",
                    builder -> builder.persistent(RecipeFilterData.CODEC)
                            .networkSynchronized(RecipeFilterData.STREAM_CODEC)
                            .cacheEncoding());

    /**
     * 物品本体。堆叠上限<b>不设</b>（= 64，与 {@code create:filter} 一致）：
     * {@code create:item_copying} 的产物件数是"网格里的空白副本 + 1"，把上限压到 1 会让产物
     * 超过最大堆叠；空白过滤器之间数据组件相同，合并堆叠没有副作用。
     */
    public static final DeferredItem<RecipeFilterItem> RECIPE_FILTER = DimBlendBlocks.ITEMS.registerItem(
            "recipe_filter",
            RecipeFilterItem::new,
            new Item.Properties().rarity(Rarity.UNCOMMON));

    public static final DeferredRegister<MenuType<?>> MENU_TYPES =
            DeferredRegister.create(Registries.MENU, DimBlendBlocks.MODID);

    public static final DeferredHolder<MenuType<?>, MenuType<RecipeFilterMenu>> RECIPE_FILTER_MENU =
            MENU_TYPES.register("recipe_filter", () -> IMenuTypeExtension.create(RecipeFilterMenu::new));

    public static void register(IEventBus modEventBus) {
        DATA_COMPONENTS.register(modEventBus);
        MENU_TYPES.register(modEventBus);
    }

    public static DataComponentType<RecipeFilterData> dataComponent() {
        return RECIPE_FILTER_DATA.get();
    }

    public static MenuType<RecipeFilterMenu> menuType() {
        return RECIPE_FILTER_MENU.get();
    }

    private RecipeFilterItems() {
    }
}
