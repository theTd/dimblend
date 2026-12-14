package dimblend.experience.compat.jei;

import java.util.ArrayList;
import java.util.List;

import dimblend.experience.DimBlend;
import mezz.jei.api.IModPlugin;
import mezz.jei.api.JeiPlugin;
import mezz.jei.api.constants.VanillaTypes;
import mezz.jei.api.runtime.IJeiRuntime;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * JEI 里隐藏 {@code dimblend_experience:hidden_from_jei} 标签内的物品（R6 用：天境隐身斗篷）。
 *
 * <p>数据驱动而不是硬编码：要藏的物品写在
 * {@code data/dimblend_experience/tags/item/hidden_from_jei.json}，本插件只在运行时读标签、
 * 调 {@code IIngredientManager#removeIngredientsAtRuntime} 把它们从 JEI 的物品列表里摘掉。
 * 注册表（{@code BuiltInRegistries.ITEM}）不动，所以老存档里的斗篷仍然正常显示、正常使用，
 * 只是 JEI 不再提示它存在、也不再能从 JEI 里点出来。</p>
 *
 * <p>时机：{@code onRuntimeAvailable} 在 JEI 完成配料表装载、且<b>每次资源重载</b>后都会回调，
 * 标签此时已经就位。天境缺席时标签为空集，本插件空转。</p>
 *
 * <p>JEI 是 {@code compileOnly}：JEI 没装时没有任何东西会加载这个类
 * （{@code @JeiPlugin} 由 JEI 自己的类扫描发现），专用服务端不会被 {@code mezz.jei} 类拖累。</p>
 */
@JeiPlugin
public final class HiddenIngredientsJeiPlugin implements IModPlugin {

    private static final ResourceLocation PLUGIN_UID =
            ResourceLocation.fromNamespaceAndPath(DimBlend.MODID, "hidden_ingredients");

    private static final TagKey<Item> HIDDEN_FROM_JEI =
            TagKey.create(Registries.ITEM, ResourceLocation.fromNamespaceAndPath(DimBlend.MODID, "hidden_from_jei"));

    @Override
    public ResourceLocation getPluginUid() {
        return PLUGIN_UID;
    }

    @Override
    public void onRuntimeAvailable(IJeiRuntime runtime) {
        List<ItemStack> hidden = new ArrayList<>();
        for (Holder<Item> holder : BuiltInRegistries.ITEM.getTagOrEmpty(HIDDEN_FROM_JEI)) {
            Item item = holder.value();
            if (item != Items.AIR) {
                hidden.add(new ItemStack(item));
            }
        }
        if (hidden.isEmpty()) {
            return;
        }
        runtime.getIngredientManager().removeIngredientsAtRuntime(VanillaTypes.ITEM_STACK, hidden);
    }
}
