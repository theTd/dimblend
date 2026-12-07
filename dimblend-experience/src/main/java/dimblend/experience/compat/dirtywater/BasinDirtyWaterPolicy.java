package dimblend.experience.compat.dirtywater;

import com.simibubi.create.content.processing.basin.BasinBlockEntity;
import com.simibubi.create.content.processing.basin.BasinRecipe;
import com.simibubi.create.foundation.blockEntity.behaviour.filtering.FilteringBehaviour;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;

/**
 * Create 工作盆（{@code create:basin}）的脏水策略：读方块实体 → 交给
 * {@link BasinDirtyWaterIntent} 判定。
 *
 * <p>纯判定在 {@link BasinDirtyWaterIntent}（单测入口）；本类只做 Create/注册表接触与
 * "输入罐里是否已有脏水"的检查，供 {@code BasinFluidGuard}（fill 闸门）、
 * {@code FluidHelperBasinHandDirtyWaterMixin}（手灌）与 {@code BasinRecipeDirtyWaterMixin}
 * （配方级保底 + 药水混合流体闸门）共用。</p>
 */
public final class BasinDirtyWaterPolicy {

    /** Create 药水混合的产出流体注册名（{@code AllFluids.POTION} 的稳定 id）。 */
    private static final ResourceLocation CREATE_POTION_FLUID =
            ResourceLocation.fromNamespaceAndPath("create", "potion");

    /** 物品三分法：药水优先，其次食物/饮品/面团/酿造原料。 */
    public static BasinDirtyWaterIntent.ItemKind classify(ItemStack stack) {
        if (stack.isEmpty()) {
            return BasinDirtyWaterIntent.ItemKind.OTHER;
        }
        if (DirtyWaterRules.isPotion(stack) || stack.has(DataComponents.POTION_CONTENTS)) {
            return BasinDirtyWaterIntent.ItemKind.POTION;
        }
        return DirtyWaterRules.isFoodLike(stack)
                ? BasinDirtyWaterIntent.ItemKind.FOOD
                : BasinDirtyWaterIntent.ItemKind.OTHER;
    }

    /** 读方块实体的过滤槽与输入库存，得到当前意图。 */
    public static BasinDirtyWaterIntent.Intent intentOf(BasinBlockEntity basin) {
        FilteringBehaviour filtering = basin.getFilter();
        ItemStack filterStack = filtering == null ? ItemStack.EMPTY : filtering.getFilter();

        boolean basinEmpty = true;
        boolean anyPotion = false;
        boolean anyFoodLike = false;
        for (int slot = 0; slot < basin.inputInventory.getSlots(); slot++) {
            ItemStack stack = basin.inputInventory.getStackInSlot(slot);
            if (stack.isEmpty()) {
                continue;
            }
            basinEmpty = false;
            BasinDirtyWaterIntent.ItemKind kind = classify(stack);
            if (kind == BasinDirtyWaterIntent.ItemKind.POTION) {
                anyPotion = true;
            } else if (kind == BasinDirtyWaterIntent.ItemKind.FOOD) {
                anyFoodLike = true;
            }
        }

        return BasinDirtyWaterIntent.resolve(
                filterStack.isEmpty(), classify(filterStack), basinEmpty, anyPotion, anyFoodLike);
    }

    /** 该工作盆是否允许脏水进入（显式 0 只许工业链；供旧调用点与单测口径对齐）。 */
    public static boolean allowsDirtyWater(BasinBlockEntity basin) {
        return BasinDirtyWaterIntent.allowsDirtyWater(intentOf(basin));
    }

    /**
     * 管路/储罐 {@code fill} 与 {@code isFluidValid} 的共用判定：按水质三态 × 当前意图。
     *
     * <p>显式 0 与非法值只在工业意图放行；untagged-after-boundary 可进空待用盆或已识别药水盆；
     * 食物意图维持原策略（未标记水同样拒）。</p>
     */
    public static boolean allowsFluid(BasinBlockEntity basin, FluidStack stack) {
        if (!DirtyWaterCompat.purityAvailable()) {
            return true;
        }
        return BasinDirtyWaterIntent.allowsWater(BrewingWaterPurity.waterFluidState(stack), intentOf(basin));
    }

    /**
     * 玩家手持水容器右键手灌的判定。
     *
     * <p>物品侧沿用 YAT {@code defaultPurity}：无标签物品本来就不是"脏水"，保持原放行口径；
     * 只有显式 0 与非法纯度按意图拒（显式 0 进药水/食物/空盆拒，工业链放行）。</p>
     */
    public static boolean allowsWaterItem(BasinBlockEntity basin, ItemStack stack) {
        if (!DirtyWaterCompat.purityAvailable()) {
            return true;
        }
        BrewingWaterPurity.State state = waterItemState(stack);
        if (state == BrewingWaterPurity.State.DIRTY || state == BrewingWaterPurity.State.INVALID) {
            return BasinDirtyWaterIntent.allowsDirtyWater(intentOf(basin));
        }
        return true;
    }

    /**
     * 输入罐里是否已有"不该参与食物/饮品"的水（配方级保底用；水进罐后过滤槽可能已改变）。
     *
     * <p>保留旧口径：无标签水同样算脏（食物链不认 untagged-after-boundary 的兼容分支），
     * 并把非法纯度也算进来——非法值不能被"≥1 就是干净"混过去。</p>
     */
    public static boolean hasDirtyWater(BasinBlockEntity basin) {
        if (!DirtyWaterCompat.purityAvailable()) {
            return false;
        }
        IFluidHandler input = basin.inputTank.getCapability();
        for (int tank = 0; tank < input.getTanks(); tank++) {
            BrewingWaterPurity.State state = BrewingWaterPurity.waterFluidState(input.getFluidInTank(tank));
            if (state != BrewingWaterPurity.State.NOT_WATER && state != BrewingWaterPurity.State.VALID) {
                return true;
            }
        }
        return false;
    }

    /**
     * 配方级保底：盆里已是脏水时，食物/饮品配方一律不启动。
     *
     * <p>覆盖"脏水先进了罐、面粉后扔进来"的路径。注意 Create 6.0.10 的药水混合
     * （{@code PotionMixingRecipes}）返回的是真正的 {@code create:mixing} 配方（id 形如
     * {@code create:potion_mixing_vanilla_*}），<b>会</b>走 {@link BasinRecipe#apply}——它由
     * {@link #blocksPotionMixingFluid(Recipe, FluidStack)} 单独守；本方法只按"食物/饮品输出"拦，
     * 药水输出（{@code create:potion} 不属 {@code c:tea}/{@code c:drinks}）天然不在这里。</p>
     */
    public static boolean blocksRecipe(BasinBlockEntity basin, Recipe<?> recipe) {
        Level level = basin.getLevel();
        if (level == null || recipe == null) {
            return false;
        }
        if (blocksPureWaterCycle(basin, recipe)) {
            return true;
        }
        if (!hasDirtyWater(basin)) {
            return false;
        }
        if (DirtyWaterRules.isFoodOrDrink(recipe.getResultItem(level.registryAccess()))) {
            return true;
        }
        if (recipe instanceof BasinRecipe basinRecipe) {
            for (var fluidResult : basinRecipe.getFluidResults()) {
                if (DirtyWaterRules.isDrinkFluid(fluidResult)) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * 纯搬水的"净化梯级"配方（无物品原料、产物仍然只是水）不得抢走盆里已经放了原料的配方位。
     *
     * <p>实测症状：{@code dimblend_craft:purified_water_from_heated_mixing}（1000mB Purity 2 水 →
     * 500mB Purity 3 水，无物品原料）在 {@code BasinRecipe.match} 里比
     * {@code create:potion_mixing_vanilla_*} 先命中，于是"Purity 2 水 + 下界疣"的盆去净水：
     * 水被抽干、下界疣留在盆里、只产出 500mB 净水，酿酒永远起不来。Purity 1/3 没有对应的
     * 无原料净水配方，所以只有 Purity 2 这一档露出来。</p>
     *
     * <p>判据刻意收窄：只看"零物品原料 + 产物全是水"，因此 Create 自己的物品配方、工业配方、
     * 食物链一概不受影响；盆里没物品时净化照旧可用。</p>
     */
    public static boolean blocksPureWaterCycle(BasinBlockEntity basin, Recipe<?> recipe) {
        if (!(recipe instanceof BasinRecipe basinRecipe) || !basinRecipe.getIngredients().isEmpty()) {
            return false;
        }
        boolean hasItem = false;
        for (int slot = 0; slot < basin.inputInventory.getSlots(); slot++) {
            if (!basin.inputInventory.getStackInSlot(slot).isEmpty()) {
                hasItem = true;
                break;
            }
        }
        if (!hasItem) {
            return false;
        }
        var fluidResults = basinRecipe.getFluidResults();
        if (fluidResults.isEmpty()) {
            return false;
        }
        for (FluidStack result : fluidResults) {
            if (result.isEmpty() || !result.is(Fluids.WATER)) {
                return false;
            }
        }
        return true;
    }

    /**
     * 药水混合（{@code create:mixing} 且产出 {@code create:potion}）的流体候选闸门。
     *
     * <p>Create 6.0.10 的 {@code PotionMixingRecipes} 用水做流体输入时构造的是<b>裸</b>
     * {@code FluidStack(WATER, 1000)}，{@code DataComponentFluidIngredient.of(false, …)} 的空谓词
     * 对任何组件都成立——不去拦，显式 Purity 0 的水一样能炼。这里按候选逐个判：显式 0 与非法纯度
     * 拒绝，1/2/3 与 untagged-after-boundary（无 Purity 键）放行；额外 {@code custom_data} 键不影响。</p>
     *
     * <p>只在"配方的流体产出里有 {@code create:potion}"时生效，净化梯级（水→水）与工业配方不受影响；
     * 每个候选独立判定，盆里另有一罐脏水不会连坐干净罐。</p>
     */
    public static boolean blocksPotionMixingFluid(Recipe<?> recipe, FluidStack candidate) {
        if (!DirtyWaterCompat.purityAvailable() || !(recipe instanceof BasinRecipe basinRecipe)) {
            return false;
        }
        if (!hasCreatePotionFluidResult(basinRecipe) || candidate == null || candidate.isEmpty()) {
            return false;
        }
        return BrewingWaterPurity.rejectsBrewing(BrewingWaterPurity.waterFluidState(candidate));
    }

    private static boolean hasCreatePotionFluidResult(BasinRecipe recipe) {
        for (FluidStack result : recipe.getFluidResults()) {
            if (result.isEmpty()) {
                continue;
            }
            if (CREATE_POTION_FLUID.equals(BuiltInRegistries.FLUID.getKey(result.getFluid()))) {
                return true;
            }
        }
        return false;
    }

    /**
     * 装水物品容器的三态。物品侧沿用 YAT {@code defaultPurity}（无标签 = 未标记，不折算成 0），
     * 只把显式 0 与非法值区分出来；容器身份仍由 {@link DirtyWaterPurity#isWaterContainer} 决定。
     */
    private static BrewingWaterPurity.State waterItemState(ItemStack stack) {
        if (!DirtyWaterPurity.isWaterContainer(stack)) {
            return BrewingWaterPurity.State.NOT_WATER;
        }
        return BrewingWaterPurity.classifyTag(BrewingWaterPurity.customDataOf(stack));
    }

    private BasinDirtyWaterPolicy() {
    }
}
