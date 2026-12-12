package dimblend.blocks.compat.create.filter;

import java.util.LinkedHashSet;
import java.util.Set;

import com.simibubi.create.content.logistics.filter.FilterItemStack;

import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.fluids.FluidStack;

/**
 * 配方过滤器的匹配口径：<b>只认物品</b>（忽略 NBT / 数据组件），命中条件是该物品出现在任意一条
 * 素材 Ingredient 里。
 *
 * <p>白名单语义、不支持黑名单、不支持流体——一个"该站点能用哪些材料"的清单没有
 * "除了这些以外都行"的用法，也没办法从配方表里稳定推出流体的全集。</p>
 *
 * <p>展开成 {@code Set<Item>} 而不是逐条 {@code Ingredient#test}：19 个槽位的过滤行为每次判定都
 * 会把整张表过一遍，一次展开成集合后判定是 O(1)；标签在运行时可能才同步完，所以空集合不缓存
 * （下次判定重新展开）。</p>
 */
public class RecipeFilterItemStack extends FilterItemStack {

    /** 展开结果；空集不落缓存（标签/注册表可能还没就位）。 */
    private Set<Item> cachedItems;

    public RecipeFilterItemStack(ItemStack filter) {
        super(filter);
    }

    @Override
    public boolean test(Level world, ItemStack stack, boolean matchNbt) {
        if (stack.isEmpty()) {
            return false;
        }
        return items().contains(stack.getItem());
    }

    @Override
    public boolean test(Level world, FluidStack stack, boolean matchNbt) {
        return false;
    }

    private Set<Item> items() {
        Set<Item> cached = this.cachedItems;
        if (cached != null && !cached.isEmpty()) {
            return cached;
        }
        Set<Item> expanded = new LinkedHashSet<>();
        RecipeFilterData data = data();
        if (data != null) {
            for (Ingredient ingredient : data.ingredients()) {
                for (ItemStack candidate : ingredient.getItems()) {
                    if (!candidate.isEmpty()) {
                        expanded.add(candidate.getItem());
                    }
                }
            }
        }
        Set<Item> immutable = Set.copyOf(expanded);
        if (!immutable.isEmpty()) {
            this.cachedItems = immutable;
        }
        return immutable;
    }

    private RecipeFilterData data() {
        return item().get(RecipeFilterItems.dataComponent());
    }
}
