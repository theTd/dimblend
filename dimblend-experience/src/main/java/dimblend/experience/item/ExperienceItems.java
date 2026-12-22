package dimblend.experience.item;

import dimblend.experience.DimBlend;
import dimblend.experience.item.creative.CreativeNvgItems;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Rarity;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

/**
 * 经验模块的物品注册入口（万用表 + 创造模式白色夜视仪）。
 *
 * <p><b>万用表</b>是纯 vanilla {@link Item}：计时/温度读数全部由
 * {@code compat.multimeter} 与 {@code client.MultimeterHud} 在运行时按模组在场情况
 * 分支处理，<b>本类零 Curios / ColdSweat / SereneSeasons 类型引用</b>——三者都是
 * {@code compileOnly}，这里的注册在缺少任意一个时也必须能正常完成（服务端/无
 * ColdSweat 的实例不会因为物品注册而炸）。</p>
 *
 * <p><b>创造模式白色夜视仪是有意的例外</b>：{@code CreativeWhiteNvgItem implements ICurioItem}，
 * 且全部功能由 hardcore_nvg 的 tick / 快捷键 / 滤镜驱动，缺任一前置时连类都加载不了。
 * 因此它<b>不</b>在本类里无条件注册，而是走 {@link CreativeNvgItems#register(DeferredRegister.Items)}
 * 的条件注册（由 {@code DimBlend} 构造期调用）；未注册时字段为 {@code null}，
 * 本类与其余消费者一律判空。除这一件物品外，「注册表条目无条件存在、避免存档里已有物品
 * 因条件注册变成空气」的规矩不变。</p>
 *
 * <p>创造栏投放：万用表只在 ColdSweat + Curios 都在场时投；创造模式白色夜视仪注册了就投，
 * 且同时进原版「工具与实用物品」与 hardcore_nvg 自己的 {@code creative_tab}，
 * 让玩家在 {@code white_nvg} 隔壁就能找到它。</p>
 */
@EventBusSubscriber(modid = DimBlend.MODID, bus = EventBusSubscriber.Bus.MOD)
public final class ExperienceItems {

    public static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(DimBlend.MODID);

    /** hardcore_nvg 自建的那一页创造栏（key 见其 {@code HardcoreNvgModTabs}）。 */
    private static final ResourceLocation HARDCORE_NVG_CREATIVE_TAB =
            ResourceLocation.fromNamespaceAndPath("hardcore_nvg", "creative_tab");

    /** 万用表：Curios {@code charm} 槽饰品，叠加时钟 + 日历读数。 */
    public static final DeferredItem<Item> MECHANICS_MULTIMETER = ITEMS.register("mechanics_multimeter",
            () -> new Item(new Item.Properties().stacksTo(1).rarity(Rarity.UNCOMMON)));

    /** 工具栏投放（仅当物品真的能被装备时）。 */
    @SubscribeEvent
    public static void addCreativeTabContents(BuildCreativeModeTabContentsEvent event) {
        boolean vanillaUtilityTab = event.getTabKey() == CreativeModeTabs.TOOLS_AND_UTILITIES;
        if (vanillaUtilityTab && ModList.get().isLoaded("cold_sweat") && ModList.get().isLoaded("curios")) {
            event.accept(MECHANICS_MULTIMETER);
        }
        if (CreativeNvgItems.CREATIVE_WHITE_NVG != null
                && (vanillaUtilityTab
                        || HARDCORE_NVG_CREATIVE_TAB.equals(event.getTabKey().location()))) {
            event.accept(CreativeNvgItems.CREATIVE_WHITE_NVG);
        }
        // Batch 1217：热水壶 / 浑浊的热水壶挂进原版「功能方块」页签（同时进入搜索 / JEI 物品集合）。
        // 两者走 DeferredRegister.Items 注册，不自动进任何页签，这里只登记一次。
        if (event.getTabKey() == CreativeModeTabs.FUNCTIONAL_BLOCKS) {
            event.accept(dimblend.experience.compat.cookery.HotKettleBlocks.HOT_KETTLE_ITEM);
            event.accept(dimblend.experience.compat.cookery.HotKettleBlocks.MUDDY_HOT_KETTLE_ITEM);
            event.accept(dimblend.experience.compat.cookery.SteamerCampfireBlocks.STEAMER_CAMPFIRE_ITEM);
        }
    }

    private ExperienceItems() {
    }
}
