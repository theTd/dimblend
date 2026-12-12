package dimblend.experience.compat.voidscape;

import dimblend.experience.DimBlend;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;

/**
 * 把 Voidscape 的虚空桶（{@code voidscape:voidic_bucket}）挂进原版「工具与实用物品」页签。
 *
 * <p><b>为什么加创造栏就能让 JEI 双向显示。</b>Create 的 JEI 液体分类是按
 * {@code IIngredientManager.getAllIngredients(VanillaTypes.ITEM_STACK)} 现算的
 * （{@code ItemDrainCategory#consumeRecipes} / {@code SpoutCategory#consumeRecipes} 字节码核实）：
 * <ul>
 *   <li>{@code ItemDrainCategory} 对每个带 {@code IFluidHandlerItem} 的物品栈
 *       {@code drain(1000)} → {@code voidic_bucket}（基础栈就是「装满虚空」的桶，与
 *       {@code water_bucket} 同理）得到 {@code bucket + 1000 mB voidic}；</li>
 *   <li>{@code SpoutCategory} 对每个 <b>单槽且当前为空</b> 的流体容器栈 × JEI 的流体栈
 *       {@code fill(1000)} → 空桶 + {@code voidic} 得到 {@code voidic_bucket}；</li>
 *   <li>两个方向各自只会生成一条（物品集合里只有 {@code minecraft:bucket} 与
 *       {@code voidic_bucket} 两个栈），不存在重复。</li>
 * </ul>
 * 本类只负责保证「虚空桶这个物品栈在 JEI 的物品集合里」——而 JEI 的物品集合来自创造栏。
 * 不手动注册 Create 配方，避免与 Create 自己的 {@code consumeRecipes} 撞车。</p>
 *
 * <p>Voidscape 缺席时整类空转；物品按注册 id 查，不引用对方任何类。</p>
 */
public final class VoidscapeBucketCreativeTab {

    private static final ResourceLocation VOIDIC_BUCKET =
            ResourceLocation.fromNamespaceAndPath("voidscape", "voidic_bucket");

    public static void onBuildContents(BuildCreativeModeTabContentsEvent event) {
        if (!ModList.get().isLoaded("voidscape")) {
            return;
        }
        if (!CreativeModeTabs.TOOLS_AND_UTILITIES.equals(event.getTabKey())) {
            return;
        }
        Item bucket = BuiltInRegistries.ITEM.getOptional(VOIDIC_BUCKET).orElse(null);
        if (bucket == null) {
            return;
        }
        // 重复登记会命中 BuildCreativeModeTabContentsEvent 的 assertNewEntryDoesNotAlreadyExists
        // 直接崩：先确认页签里没有同一个物品（别的 mod 也可能把它塞进来）。
        boolean present = event.getParentEntries().stream()
                .anyMatch(stack -> stack.is(bucket));
        if (!present) {
            event.accept(new ItemStack(bucket));
        }
    }

    private VoidscapeBucketCreativeTab() {
    }
}
