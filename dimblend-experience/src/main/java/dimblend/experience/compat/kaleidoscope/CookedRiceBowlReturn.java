package dimblend.experience.compat.kaleidoscope;

import java.util.Optional;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.event.ModifyDefaultComponentsEvent;

/**
 * 森罗厨房「米饭」（{@code kaleidoscope_cookery:cooked_rice}）吃过之后把碗还回来。
 *
 * <p>实装 1.4.1 里只有 {@code cooked_rice} 走 {@code new BowlFoodOnlyItem(food, Items.BOWL)}
 * 这个双参构造：它只给 {@code Item.Properties#craftRemainder} 添了碗（合成用），
 * 没有写 {@code FOOD.usingConvertsTo}。吃的时候原版只看 {@code FOOD} 组件
 * （{@code Player#eat} 读 {@code p_347562_.usingConvertsTo()}），于是碗被一起吃掉了。
 * 蛋炒饭等单参构造的同族食物已经自带 {@code usingConvertsTo}，不需要补。</p>
 *
 * <p>修法是最小面：给默认 {@code FOOD} 组件补上"用完变成一只碗"，其余字段（营养、饱和度、
 * 可随时吃、食用时长、概率效果）原样保留，{@code craftRemainder} 不动。改的是物品默认组件，
 * 因此老存档里没写过 {@code FOOD} override 的旧堆也立刻生效；管理员/datapack 显式覆盖过
 * {@code FOOD} 的堆仍以它自己的 {@code usingConvertsTo} 为准（这里不碰）。</p>
 */
public final class CookedRiceBowlReturn {

    private static final ResourceLocation COOKED_RICE_ID =
            ResourceLocation.fromNamespaceAndPath("kaleidoscope_cookery", "cooked_rice");

    /** 注册在 {@code EventPriority.LOWEST}：别的模组对 FOOD 的改动先落地，这里只补缺的那一格。 */
    public static void modifyDefaultComponents(ModifyDefaultComponentsEvent event) {
        Optional<Item> cookedRice = BuiltInRegistries.ITEM.getOptional(COOKED_RICE_ID);
        if (cookedRice.isEmpty()) {
            return;
        }
        FoodProperties food = cookedRice.get().getDefaultInstance().get(DataComponents.FOOD);
        boolean foodPresent = food != null;
        boolean alreadyConvertsTo = foodPresent && !food.usingConvertsTo().isEmpty();
        if (!needsBowlPatch(true, foodPresent, alreadyConvertsTo)) {
            return;
        }
        FoodProperties patched = rebuildWithConvertsTo(food, Optional.of(Items.BOWL.getDefaultInstance()));
        event.modify(cookedRice.get(), builder -> builder.set(DataComponents.FOOD, patched));
    }

    /**
     * 只有"物品在、{@code FOOD} 在、且还没写转换物"才补一只碗；其余情况一律原样不动。
     *
     * <p>拆成原始布尔入参是给 JUnit 用的：纯 JUnit 里 {@code FoodProperties.<clinit>}
     * 会顺带初始化 {@code ItemStack}，后者要 {@code Bootstrap} 注册表（见
     * {@code VillagerTradeSwapTest} 的说明），所以单测只钉判定，字段拷贝留给 GameTest。</p>
     */
    static boolean needsBowlPatch(boolean itemPresent, boolean foodPresent, boolean alreadyConvertsTo) {
        return itemPresent && foodPresent && !alreadyConvertsTo;
    }

    /**
     * 除 {@code usingConvertsTo} 外原样保留全部字段：营养、饱和度、能否随时吃、食用时长、概率效果。
     *
     * <p>真实结果由 {@code Batch1203CompatibilityGameTests.CookedRice} 在已注册表上断。</p>
     */
    static FoodProperties rebuildWithConvertsTo(FoodProperties food, Optional<ItemStack> usingConvertsTo) {
        return new FoodProperties(
                food.nutrition(),
                food.saturation(),
                food.canAlwaysEat(),
                food.eatSeconds(),
                usingConvertsTo,
                food.effects());
    }

    private CookedRiceBowlReturn() {
    }
}
