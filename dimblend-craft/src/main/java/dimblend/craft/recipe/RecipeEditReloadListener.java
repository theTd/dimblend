package dimblend.craft.recipe;

import net.minecraft.core.HolderLookup;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimplePreparableReloadListener;
import net.minecraft.util.profiling.ProfilerFiller;
import net.minecraft.world.item.crafting.RecipeManager;
import net.neoforged.neoforge.event.AddReloadListenerEvent;

/**
 * 数据包重载监听器：在 vanilla 配方加载完成后执行本 mod 的配方编辑规则。
 *
 * <p>{@link AddReloadListenerEvent#addListener} 添加的监听器排在 vanilla 监听器之后，
 * 因此 apply 时 {@link RecipeManager} 已完成本次重载的配方解析，这里改写的结果
 * 就是本轮重载的最终状态（初始世界加载与 /reload 均走此路径）。</p>
 */
public final class RecipeEditReloadListener extends SimplePreparableReloadListener<Void> {

    private final RecipeManager recipeManager;
    private final HolderLookup.Provider registries;

    public RecipeEditReloadListener(AddReloadListenerEvent event) {
        this.recipeManager = event.getServerResources().getRecipeManager();
        this.registries = event.getRegistryAccess();
    }

    @Override
    protected Void prepare(ResourceManager resourceManager, ProfilerFiller profiler) {
        return null;
    }

    @Override
    protected void apply(Void prepared, ResourceManager resourceManager, ProfilerFiller profiler) {
        // 枪械工作台配方只能在本阶段改写：产物初始化要等 tacz 的 TagsUpdatedEvent，
        // 而重复追加会把材料数量加成 2（见 TaczGunRecipeEditor 类注释）。
        RecipeEditApplicator.apply(this.recipeManager, this.registries, RecipeEditRules.edits(), true);
        // 伪装方块切石机互转（需求 8）：必须在规则编辑之后，分组才反映本轮规则结果；
        // 又必须在原料过滤 defer 之前，让本轮最终配方集合一次性生效（初始加载与 /reload 都走这里）。
        StonecutterInterchange.inject(this.recipeManager, this.registries);
        // 需求 7b：规则表跑完之后对「存活配方」做一次脆冰全量替换（已删除的配方不在表里，
        // 不会被复活）；放在切石机互转之后，互转新生成的配方也一并覆盖。
        FragileIceRecipeSwap.apply(this.recipeManager, this.registries, true);
        RecipeIngredientReloadFilter.defer(this.recipeManager, this.registries);
    }
}
