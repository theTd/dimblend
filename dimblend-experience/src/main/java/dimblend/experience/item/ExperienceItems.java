package dimblend.experience.item;

import dimblend.experience.DimBlend;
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
 * 经验模块的物品注册入口（本轮只有万用表）。
 *
 * <p>万用表本身是纯 vanilla {@link Item}：计时/温度读数全部由
 * {@code compat.multimeter} 与 {@code client.MultimeterHud} 在运行时按模组在场情况
 * 分支处理，<b>本类零 Curios / ColdSweat / SereneSeasons 类型引用</b>——三者都是
 * {@code compileOnly}，这里的注册在缺少任意一个时也必须能正常完成（服务端/无
 * ColdSweat 的实例不会因为物品注册而炸）。</p>
 *
 * <p>创造栏只在 ColdSweat + Curios 都在场时投放：万用表只有装进 Curios
 * {@code charm} 槽才有效（见 {@code MultimeterCharm}），缺任一前置时它只是一块
 * 无功能的贴图，不往工具栏塞垃圾。注册表条目本身无条件存在，避免存档里已有物品
 * 因条件注册变成空气。</p>
 */
@EventBusSubscriber(modid = DimBlend.MODID, bus = EventBusSubscriber.Bus.MOD)
public final class ExperienceItems {

    public static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(DimBlend.MODID);

    /** 万用表：Curios {@code charm} 槽饰品，叠加时钟 + 日历读数。 */
    public static final DeferredItem<Item> MECHANICS_MULTIMETER = ITEMS.register("mechanics_multimeter",
            () -> new Item(new Item.Properties().stacksTo(1).rarity(Rarity.UNCOMMON)));

    /** 工具栏投放（仅当万用表真的能被装备时）。 */
    @SubscribeEvent
    public static void addCreativeTabContents(BuildCreativeModeTabContentsEvent event) {
        if (event.getTabKey() != CreativeModeTabs.TOOLS_AND_UTILITIES) {
            return;
        }
        if (!ModList.get().isLoaded("cold_sweat") || !ModList.get().isLoaded("curios")) {
            return;
        }
        event.accept(MECHANICS_MULTIMETER);
    }

    private ExperienceItems() {
    }
}
