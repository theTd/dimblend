package dimblend.experience.compat.aether;

import dimblend.experience.DimBlend;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;

/**
 * 把天境隐身斗篷从所有创造模式标签页里摘掉（R6）。
 *
 * <p>挂在 mod 总线（{@link BuildCreativeModeTabContentsEvent} 实现了 {@code IModBusEvent}）。
 * 关键时序：该事件在标签页的 {@code displayItemsGenerator} <b>填完之后</b>才派发
 * （{@code CreativeModeTab#buildContents} 先跑完 generator 再 post），所以此刻
 * {@code remove} 拿得到已经进表的那一条；反过来，Aether 自己在这个事件里做
 * {@code insertAfter(LEATHER_BOOTS, ...)} 也依赖同一时序，写早了会抛
 * {@code "does not exist in tab's list"}。</p>
 *
 * <p>对<b>每一个</b>标签页都调一次 {@code remove}（不存在则静默返回 {@code false}），
 * 因为斗篷可能同时出现在天境自己的多个分类与搜索页里，逐页点名比猜它挂在哪个分类稳妥。</p>
 *
 * <p>注册表不动：{@code aether:invisibility_cloak} 仍然是合法物品，
 * 老存档里的那一件能正常显示与使用，只是不再自然产出、也不再出现在创造标签页。</p>
 */
@EventBusSubscriber(modid = DimBlend.MODID, bus = EventBusSubscriber.Bus.MOD)
public final class AetherCloakCreativeTabGate {

    @SubscribeEvent
    public static void onBuildCreativeModeTabContents(BuildCreativeModeTabContentsEvent event) {
        Item cloak = resolveCloakItem();
        if (cloak == null) {
            return;
        }
        // 计数必须是 1，且与标签页里的那一条逐组件相等——两者都是无组件的普通栈。
        event.remove(new ItemStack(cloak), CreativeModeTab.TabVisibility.PARENT_AND_SEARCH_TABS);
    }

    /** 斗篷物品；天境缺席（注册表里没有这个 id）时返回 {@code null}。 */
    private static Item resolveCloakItem() {
        ResourceLocation id = ResourceLocation.parse(AetherInvisibilityRules.CLOAK_ID);
        if (!BuiltInRegistries.ITEM.containsKey(id)) {
            return null;
        }
        Item item = BuiltInRegistries.ITEM.get(id);
        return item == Items.AIR ? null : item;
    }

    private AetherCloakCreativeTabGate() {
    }
}
